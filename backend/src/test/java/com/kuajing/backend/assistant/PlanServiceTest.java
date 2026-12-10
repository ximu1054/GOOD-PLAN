package com.kuajing.backend.assistant;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.kuajing.backend.assistant.rag.CaseLibraryService;
import com.kuajing.backend.assistant.rag.KnowledgeBaseService;
import com.kuajing.backend.assistant.rag.PlanDraftGenerator;
import com.kuajing.backend.assistant.rag.PlanProposalGenerator;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * PlanService.draft 单测（add-case-grounded-plan-flow design 第 3/6 节降级矩阵草案列）：
 * goalText 空→400、>500 截断；过护栏返回模型文本；护栏拦截/异常/无密钥/案例检索空→内置简版计划；
 * 帧契约 chunk+end、整句切段（复用 AssistantService.split）；只读不写库（构造器无任何业务仓储依赖即为证）。
 * 纯 Mockito 单测，离线零 token。
 */
class PlanServiceTest {

    /** 内置简版计划期望文案（共用夹具，DRY 第三次出现提炼）。 */
    private static final String SIMPLE_PLAN = PlanTestFixtures.SIMPLE_PLAN;

    private CaseLibraryService caseLibrary;
    private KnowledgeBaseService knowledgeBase;
    private PlanDraftGenerator generator;
    private PlanProposalGenerator proposalGenerator;
    private GoalRepository goalRepository;
    private PlanService service;

    @BeforeEach
    void setUp() {
        caseLibrary = mock(CaseLibraryService.class);
        knowledgeBase = mock(KnowledgeBaseService.class);
        generator = mock(PlanDraftGenerator.class);
        proposalGenerator = mock(PlanProposalGenerator.class);
        goalRepository = mock(GoalRepository.class);
        service = new PlanService(caseLibrary, knowledgeBase, generator, proposalGenerator, goalRepository);
    }

    private String joined(List<AssistantFrame> frames) {
        StringBuilder text = new StringBuilder();
        for (AssistantFrame frame : frames) {
            if (AssistantFrame.TYPE_CHUNK.equals(frame.type())) {
                text.append(frame.text());
            }
        }
        return text.toString();
    }

    private void assertFrameContract(List<AssistantFrame> frames) {
        assertThat(frames).isNotEmpty();
        assertThat(frames.get(frames.size() - 1).type()).isEqualTo(AssistantFrame.TYPE_END);
        assertThat(frames.get(frames.size() - 1).text()).isNull();
        for (AssistantFrame frame : frames.subList(0, frames.size() - 1)) {
            assertThat(frame.type()).isEqualTo(AssistantFrame.TYPE_CHUNK);
            assertThat(frame.text()).isNotBlank();
        }
    }

    @Test
    void blankGoalTextIsRejected() {
        for (String blank : new String[] {null, "", "   "}) {
            assertThatThrownBy(() -> service.draft(new PlanDraftRequest(blank)))
                    .isInstanceOfSatisfying(ResponseStatusException.class, e ->
                            assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        verifyNoInteractions(generator);
    }

    @Test
    void goalTextOver500CharsIsTruncated() {
        String longGoal = "读".repeat(600);
        when(generator.generate(anyString())).thenReturn("先读一段。");

        service.draft(new PlanDraftRequest(longGoal));

        verify(generator).generate("读".repeat(500));
    }

    @Test
    void cleanModelPlanIsReturnedInSentenceFrames() {
        when(generator.generate("我想养成阅读习惯"))
                .thenReturn("先翻开书只读一段。把它钉在睡前坐到床上之后。断了不算输，回来接着算。");

        List<AssistantFrame> frames = service.draft(new PlanDraftRequest("我想养成阅读习惯"));

        assertFrameContract(frames);
        assertThat(joined(frames))
                .isEqualTo("先翻开书只读一段。把它钉在睡前坐到床上之后。断了不算输，回来接着算。");
        // 整句切段：3 句 → 3 个 chunk + 1 个 end
        assertThat(frames).hasSize(4);
        assertThat(frames.get(0).text()).isEqualTo("先翻开书只读一段。");
        verify(caseLibrary).ensureCasesFresh();
        verify(knowledgeBase).ensureFresh();
    }

    @Test
    void guardedModelPlanFallsBackToSimplePlan() {
        when(generator.generate(anyString())).thenReturn("连续打卡 7 天，加油！");

        List<AssistantFrame> frames = service.draft(new PlanDraftRequest("我想养成阅读习惯"));

        assertFrameContract(frames);
        assertThat(joined(frames)).isEqualTo(SIMPLE_PLAN);
    }

    @Test
    void emptyCaseRetrievalFallsBackToSimplePlan() {
        when(generator.generate(anyString())).thenReturn(null);

        assertThat(joined(service.draft(new PlanDraftRequest("我想养成阅读习惯"))))
                .isEqualTo(SIMPLE_PLAN);
    }

    @Test
    void generatorExceptionFallsBackToSimplePlan() {
        when(generator.generate(anyString())).thenThrow(new IllegalStateException("模型出网失败"));

        List<AssistantFrame> frames = service.draft(new PlanDraftRequest("我想养成阅读习惯"));

        assertFrameContract(frames);
        assertThat(joined(frames)).isEqualTo(SIMPLE_PLAN);
    }

    @Test
    void ingestExceptionFallsBackToSimplePlan() {
        doThrow(new IllegalStateException("embedding 失败")).when(caseLibrary).ensureCasesFresh();

        assertThat(joined(service.draft(new PlanDraftRequest("我想养成阅读习惯"))))
                .isEqualTo(SIMPLE_PLAN);
    }

    @Test
    void noKeyMeansSimplePlanWithoutAnyRagInteraction() {
        PlanService offline = new PlanService(null, null, null, null, goalRepository);

        List<AssistantFrame> frames = offline.draft(new PlanDraftRequest("我想养成阅读习惯"));

        assertFrameContract(frames);
        assertThat(joined(frames)).isEqualTo(SIMPLE_PLAN);
        verifyNoInteractions(caseLibrary, knowledgeBase, generator);
    }

    @Test
    void simplePlanWordingPassesDisplayBan() {
        List<AssistantFrame> frames = new PlanService(null, null, null, null, goalRepository)
                .draft(new PlanDraftRequest("我想养成阅读习惯"));

        assertThat(joined(frames))
                .doesNotContain("漏").doesNotContain("连续").doesNotContain("坚持")
                .doesNotContain("加油").doesNotContain("失败").doesNotContain("streak");
    }

    // ---------- 计划提案（T4：design 第 4/6 节降级矩阵提案列） ----------

    private static final String GOAL = "我想养成阅读习惯";
    private static final String PLAN = "先翻开书只读一段。把它钉在睡前坐到床上之后。";
    private static final String VALID_JSON =
            "{\"title\":\"每天读一段书\",\"description\":\"睡前读一段\","
                    + "\"miniAction\":\"翻开书只读一段\",\"anchor\":\"睡前坐到床上之后\"}";

    private void givenActiveGoal() {
        Goal goal = new Goal();
        goal.setId(1L);
        goal.setTitle("每天背单词");
        goal.setStatus("active");
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.of(goal));
    }

    private PlanProposalResponse propose() {
        return service.proposal(new PlanProposalRequest(GOAL, PLAN));
    }

    private void assertDeterministicMapping(PlanProposalResponse response) {
        assertThat(response.title()).isEqualTo(GOAL);
        assertThat(response.description()).isEqualTo(PLAN);
        assertThat(response.miniAction()).isNull();
        assertThat(response.anchor()).isNull();
    }

    @Test
    void validModelJsonReturnsFourFieldsAndWillArchive() {
        givenActiveGoal();
        when(proposalGenerator.generate(GOAL, PLAN)).thenReturn(VALID_JSON);

        PlanProposalResponse response = propose();

        assertThat(response.title()).isEqualTo("每天读一段书");
        assertThat(response.description()).isEqualTo("睡前读一段");
        assertThat(response.miniAction()).isEqualTo("翻开书只读一段");
        assertThat(response.anchor()).isEqualTo("睡前坐到床上之后");
        assertThat(response.willArchive()).isNotNull();
        assertThat(response.willArchive().id()).isEqualTo(1L);
        assertThat(response.willArchive().title()).isEqualTo("每天背单词");
        verify(caseLibrary).ensureCasesFresh();
        // 只读：提案端点绝不写目标
        verify(goalRepository, never()).save(any(Goal.class));
        verify(goalRepository, never()).delete(any(Goal.class));
    }

    @Test
    void noActiveGoalMeansWillArchiveNull() {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.empty());
        when(proposalGenerator.generate(GOAL, PLAN)).thenReturn(VALID_JSON);

        assertThat(propose().willArchive()).isNull();
    }

    @Test
    void invalidJsonFallsBackToDeterministicMapping() {
        when(proposalGenerator.generate(GOAL, PLAN)).thenReturn("这不是 JSON");

        assertDeterministicMapping(propose());
    }

    @Test
    void blankTitleFallsBackToDeterministicMapping() {
        when(proposalGenerator.generate(GOAL, PLAN)).thenReturn(
                "{\"title\":\"  \",\"description\":\"睡前读一段\"}");

        assertDeterministicMapping(propose());
    }

    @Test
    void overlongFieldFallsBackToDeterministicMapping() {
        String longTitle = "读".repeat(256);
        when(proposalGenerator.generate(GOAL, PLAN)).thenReturn(
                "{\"title\":\"" + longTitle + "\",\"description\":\"睡前读一段\"}");

        assertDeterministicMapping(propose());
    }

    @Test
    void forbiddenWordInModelFieldsFallsBackToDeterministicMapping() {
        when(proposalGenerator.generate(GOAL, PLAN)).thenReturn(
                "{\"title\":\"连续读书\",\"description\":\"睡前读一段\"}");

        assertDeterministicMapping(propose());
    }

    @Test
    void missingOptionalFieldsAreAcceptedAsNull() {
        when(proposalGenerator.generate(GOAL, PLAN)).thenReturn(
                "{\"title\":\"每天读一段书\",\"description\":\"睡前读一段\"}");

        PlanProposalResponse response = propose();
        assertThat(response.title()).isEqualTo("每天读一段书");
        assertThat(response.miniAction()).isNull();
        assertThat(response.anchor()).isNull();
    }

    @Test
    void emptyCaseRetrievalFallsBackToDeterministicMapping() {
        when(proposalGenerator.generate(GOAL, PLAN)).thenReturn(null);

        assertDeterministicMapping(propose());
    }

    @Test
    void proposalGeneratorExceptionFallsBackToDeterministicMapping() {
        when(proposalGenerator.generate(GOAL, PLAN)).thenThrow(new IllegalStateException("模型出网失败"));

        assertDeterministicMapping(propose());
    }

    @Test
    void noKeyMeansDeterministicMappingWithoutAnyRagInteraction() {
        PlanService offline = new PlanService(null, null, null, null, goalRepository);

        PlanProposalResponse response = offline.proposal(new PlanProposalRequest(GOAL, PLAN));

        assertDeterministicMapping(response);
        verifyNoInteractions(caseLibrary, knowledgeBase, generator, proposalGenerator);
    }

    @Test
    void blankProposalInputsAreRejected() {
        assertThatThrownBy(() -> service.proposal(new PlanProposalRequest("  ", PLAN)))
                .isInstanceOfSatisfying(ResponseStatusException.class, e ->
                        assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> service.proposal(new PlanProposalRequest(GOAL, "  ")))
                .isInstanceOfSatisfying(ResponseStatusException.class, e ->
                        assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(proposalGenerator);
    }

    @Test
    void overlongGoalTextFallbackTitleIsTruncatedTo255() {
        // S1：确定性映射 title=goalText 若不截到 255，执行阶段 create 永久 400（旧目标已归档、新目标建不出）
        String longGoal = "读".repeat(300);
        when(proposalGenerator.generate(anyString(), anyString())).thenReturn(null);

        PlanProposalResponse response = service.proposal(new PlanProposalRequest(longGoal, PLAN));

        assertThat(response.title()).isEqualTo("读".repeat(255));
        assertThat(response.description()).isEqualTo(PLAN);
    }

    @Test
    void planTextOver500CharsIsTruncated() {
        String longPlan = "计".repeat(600);
        when(proposalGenerator.generate(anyString(), anyString())).thenReturn(VALID_JSON);

        service.proposal(new PlanProposalRequest(GOAL, longPlan));

        verify(proposalGenerator).generate(GOAL, "计".repeat(500));
    }
}