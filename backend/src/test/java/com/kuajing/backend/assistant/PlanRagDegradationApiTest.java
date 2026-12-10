package com.kuajing.backend.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 计划流程降级矩阵集成测试（add-case-grounded-plan-flow T8，design 第 6 节全行）：
 * RAG 启用态（测试属性置假密钥，绝不出网）——两向量库与 ChatModel 用 @MockitoBean 替换，
 * 覆盖 异常 / 护栏拦截 / 案例检索空 / 无 active 目标 四行与只读不写库；无密钥行见 PlanDraftApiTest / PlanProposalApiTest。
 * 断言读取原始帧文本，解析口径与前端 assistantApi 一致。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "DASHSCOPE_API_KEY=test-key-not-real",
        "assistant.rag.vector-file=target/test-plan-rag/facts.json",
        "assistant.rag.case-vector-file=target/test-plan-rag/cases.json"
})
class PlanRagDegradationApiTest {

    private static final String DRAFT_URI = "/api/home/assistant/plan/draft";
    private static final String PROPOSAL_URI = "/api/home/assistant/plan/proposal";
    private static final String GOAL = "我想养成阅读习惯";
    private static final String PLAN = "先翻开书只读一段。把它钉在睡前坐到床上之后。";
    private static final String CLEAN_PLAN = "先翻开书只读一段。把它钉在睡前坐到床上之后。断了不算输，回来接着算。";
    private static final String VALID_JSON =
            "{\"title\":\"每天读一段书\",\"description\":\"睡前读一段\","
                    + "\"miniAction\":\"翻开书只读一段\",\"anchor\":\"睡前坐到床上之后\"}";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean(name = "caseVectorStore")
    private SimpleVectorStore caseVectorStore;

    @MockitoBean(name = "vectorStore")
    private SimpleVectorStore vectorStore;

    @MockitoBean
    private ChatModel chatModel;

    @MockitoBean
    private GoalRepository goalRepository;

    private final ObjectMapper mapper = new ObjectMapper();

    private void givenActiveGoal() {
        Goal goal = new Goal();
        goal.setId(1L);
        goal.setTitle("每天背单词");
        goal.setStatus("active");
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.of(goal));
    }

    private void givenNonEmptyRetrieval() {
        when(caseVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("case-reading", "案例『把书读起来』：最小动作『翻开书只读一段』。",
                        Map.of("type", "case"))));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("goal-1", "目标『每天背单词』。", Map.of("type", "goal"))));
    }

    private void stubModel(String text) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    private ResponseEntity<String> post(String uri, String jsonBody) {
        RequestEntity<String> request = RequestEntity
                .method(HttpMethod.POST, uri)
                .contentType(MediaType.APPLICATION_JSON)
                .body(jsonBody);
        return rest.exchange(request, String.class);
    }

    private String joinedChunks(String body) throws Exception {
        StringBuilder text = new StringBuilder();
        List<String> types = new ArrayList<>();
        for (String frame : body.split("\n\n")) {
            if (frame.isBlank()) {
                continue;
            }
            assertThat(frame).startsWith("data:");
            JsonNode node = mapper.readTree(frame.substring("data:".length()));
            types.add(node.path("type").asText());
            if ("chunk".equals(node.path("type").asText())) {
                text.append(node.path("text").asText());
            }
        }
        // 帧契约：0 至多个 chunk 后恰有一个 end
        assertThat(types.get(types.size() - 1)).isEqualTo("end");
        assertThat(types.subList(0, types.size() - 1)).containsOnly("chunk");
        return text.toString();
    }

    private JsonNode propose() throws Exception {
        ResponseEntity<String> res = post(PROPOSAL_URI,
                "{\"goalText\":\"" + GOAL + "\",\"planText\":\"" + PLAN + "\"}");
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        return mapper.readTree(res.getBody());
    }

    private void assertDeterministic(JsonNode body) {
        assertThat(body.path("title").asText()).isEqualTo(GOAL);
        assertThat(body.path("description").asText()).isEqualTo(PLAN);
        assertThat(body.path("miniAction").isNull()).isTrue();
        assertThat(body.path("anchor").isNull()).isTrue();
    }

    @Test
    void cleanModelPlanFlowsThroughSse() throws Exception {
        givenNonEmptyRetrieval();
        stubModel(CLEAN_PLAN);

        ResponseEntity<String> res = post(DRAFT_URI, "{\"goalText\":\"" + GOAL + "\"}");

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getHeaders().getContentType().toString()).contains("text/event-stream");
        assertThat(joinedChunks(res.getBody())).isEqualTo(CLEAN_PLAN);
    }

    @Test
    void cleanModelJsonFlowsThroughProposal() throws Exception {
        givenActiveGoal();
        givenNonEmptyRetrieval();
        stubModel(VALID_JSON);

        JsonNode body = propose();

        assertThat(body.path("title").asText()).isEqualTo("每天读一段书");
        assertThat(body.path("miniAction").asText()).isEqualTo("翻开书只读一段");
        assertThat(body.path("willArchive").path("id").asLong()).isEqualTo(1L);
    }

    @Test
    void modelExceptionDegradesBothEndpointsWithoutLeak() throws Exception {
        givenActiveGoal();
        givenNonEmptyRetrieval();
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new IllegalStateException("模型出网失败 Authorization=sk-fake12345"));

        ResponseEntity<String> draft = post(DRAFT_URI, "{\"goalText\":\"" + GOAL + "\"}");
        assertThat(draft.getStatusCode().value()).isEqualTo(200);
        assertThat(joinedChunks(draft.getBody())).isEqualTo(PlanTestFixtures.SIMPLE_PLAN);

        assertDeterministic(propose());

        for (String body : List.of(draft.getBody(), propose().toString())) {
            assertThat(body)
                    .doesNotContain("sk-fake12345")
                    .doesNotContain("at com.kuajing")
                    .doesNotContain("java.lang.")
                    .doesNotContain("PlanService")
                    .doesNotContain("SELECT");
        }
    }

    @Test
    void guardBlockedTextDegradesBothEndpoints() throws Exception {
        givenActiveGoal();
        givenNonEmptyRetrieval();

        stubModel("连续打卡 7 天，加油！");
        assertThat(joinedChunks(post(DRAFT_URI, "{\"goalText\":\"" + GOAL + "\"}").getBody()))
                .isEqualTo(PlanTestFixtures.SIMPLE_PLAN);

        stubModel("{\"title\":\"连续读书\",\"description\":\"睡前读一段\"}");
        assertDeterministic(propose());
    }

    @Test
    void emptyCaseRetrievalDegradesWithoutCallingModel() throws Exception {
        givenActiveGoal();
        when(caseVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        assertThat(joinedChunks(post(DRAFT_URI, "{\"goalText\":\"" + GOAL + "\"}").getBody()))
                .isEqualTo(PlanTestFixtures.SIMPLE_PLAN);
        assertDeterministic(propose());

        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void noActiveGoalDraftStillGeneratesAndWillArchiveIsNull() throws Exception {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.empty());
        givenNonEmptyRetrieval();
        stubModel(CLEAN_PLAN);

        assertThat(joinedChunks(post(DRAFT_URI, "{\"goalText\":\"" + GOAL + "\"}").getBody()))
                .isEqualTo(CLEAN_PLAN);

        stubModel(VALID_JSON);
        assertThat(propose().path("willArchive").isNull()).isTrue();
    }

    @Test
    void degradationReadsWithoutWritingAnyRow() {
        givenActiveGoal();
        givenNonEmptyRetrieval();
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("模型出网失败"));
        long goalsBefore = countRows("goal");
        long checkInsBefore = countRows("check_in");

        post(DRAFT_URI, "{\"goalText\":\"" + GOAL + "\"}");
        post(PROPOSAL_URI, "{\"goalText\":\"" + GOAL + "\",\"planText\":\"" + PLAN + "\"}");

        assertThat(countRows("goal")).isEqualTo(goalsBefore);
        assertThat(countRows("check_in")).isEqualTo(checkInsBefore);
        verify(goalRepository, never()).save(any(Goal.class));
        verify(goalRepository, never()).delete(any(Goal.class));
    }

    private long countRows(String table) {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0L : count;
    }
}