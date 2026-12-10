package com.kuajing.backend.assistant.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

/**
 * PlanDraftGenerator 单测（add-case-grounded-plan-flow design 第 2/3 节）：mock 两库与 ChatModel，离线零 token。
 * 覆盖：检索配额＝案例 top3 + 事实 top2（两库独立调用互不挤占）、prompt 组装（案例+近况+目标）、
 * system 约束（最小动作/锚点/断了不算输/禁词/≤120 字）、返回模型文本、
 * 案例检索为空短路（不交模型凭空写）、模型/检索异常向上抛（由 PlanService 兜底）。
 */
class PlanDraftGeneratorTest {

    private VectorStore caseVectorStore;
    private VectorStore factVectorStore;
    private ChatModel chatModel;
    private PlanDraftGenerator generator;

    @BeforeEach
    void setUp() {
        caseVectorStore = mock(VectorStore.class);
        factVectorStore = mock(VectorStore.class);
        chatModel = mock(ChatModel.class);
        generator = new PlanDraftGenerator(caseVectorStore, factVectorStore, chatModel);
    }

    private void stubCases() {
        when(caseVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("case-reading", "案例『把书读起来』：最小动作『翻开书只读一段』。",
                        java.util.Map.of("type", "case"))));
    }

    private void stubFacts() {
        when(factVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("goal-1", "目标『每天背单词』，最小动作『背 5 个单词』。",
                        java.util.Map.of("type", "goal"))));
    }

    private void stubModelReply(String text) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void searchesCasesTop3AndFactsTop2Independently() {
        stubCases();
        stubFacts();
        stubModelReply("先翻开书只读一段。");

        generator.generate("我想养成阅读习惯");

        ArgumentCaptor<SearchRequest> caseCaptor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(caseVectorStore).similaritySearch(caseCaptor.capture());
        assertThat(caseCaptor.getValue().getTopK()).isEqualTo(3);
        assertThat(caseCaptor.getValue().getQuery()).isEqualTo("我想养成阅读习惯");

        ArgumentCaptor<SearchRequest> factCaptor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(factVectorStore).similaritySearch(factCaptor.capture());
        assertThat(factCaptor.getValue().getTopK()).isEqualTo(2);
        assertThat(factCaptor.getValue().getQuery()).isEqualTo("我想养成阅读习惯");
    }

    @Test
    void buildsPromptWithCasesFactsAndGoal() {
        stubCases();
        stubFacts();
        stubModelReply("先翻开书只读一段。");

        generator.generate("我想养成阅读习惯");

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        List<Message> instructions = captor.getValue().getInstructions();
        assertThat(instructions).hasSize(2);
        String system = ((SystemMessage) instructions.get(0)).getText();
        String user = ((UserMessage) instructions.get(1)).getText();
        assertThat(system).contains("120 字").contains("最小动作").contains("锚点")
                .contains("断了不算输").contains("不编造")
                .contains("不鸡汤").contains("不催促").contains("不羞辱").contains("连续");
        assertThat(user).contains("【参考案例】").contains("把书读起来")
                .contains("【你的近况】").contains("每天背单词")
                .contains("【用户目标】").contains("我想养成阅读习惯");
    }

    @Test
    void emptyFactsStillGenerateWithPlaceholder() {
        stubCases();
        when(factVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        stubModelReply("先翻开书只读一段。");

        String plan = generator.generate("我想养成阅读习惯");

        assertThat(plan).isEqualTo("先翻开书只读一段。");
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        String user = ((UserMessage) captor.getValue().getInstructions().get(1)).getText();
        assertThat(user).contains("【你的近况】\n（无）");
    }

    @Test
    void returnsModelText() {
        stubCases();
        stubFacts();
        stubModelReply("先翻开书只读一段，钉在睡前坐到床上之后。");

        assertThat(generator.generate("我想养成阅读习惯"))
                .isEqualTo("先翻开书只读一段，钉在睡前坐到床上之后。");
    }

    @Test
    void emptyCaseRetrievalReturnsNullAndSkipsModel() {
        when(caseVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        assertThat(generator.generate("我想养成阅读习惯")).isNull();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void modelExceptionPropagates() {
        stubCases();
        stubFacts();
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("模型出网失败"));

        assertThatThrownBy(() -> generator.generate("我想养成阅读习惯"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("模型出网失败");
    }

    @Test
    void retrievalExceptionPropagates() {
        when(caseVectorStore.similaritySearch(any(SearchRequest.class)))
                .thenThrow(new IllegalStateException("向量检索失败"));

        assertThatThrownBy(() -> generator.generate("我想养成阅读习惯"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("向量检索失败");
    }
}