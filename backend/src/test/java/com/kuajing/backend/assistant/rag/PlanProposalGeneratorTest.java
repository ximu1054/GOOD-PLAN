package com.kuajing.backend.assistant.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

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
 * PlanProposalGenerator 单测（add-case-grounded-plan-flow design 第 4 节）：mock 案例库与 ChatModel，离线零 token。
 * 覆盖：案例 top3 检索、prompt 组装（案例+目标+已确认计划）、system 约束（JSON 四字段/≤255/禁词）、
 * 返回模型原文（解析在 PlanService）、案例检索为空短路、异常向上抛。
 */
class PlanProposalGeneratorTest {

    private VectorStore caseVectorStore;
    private ChatModel chatModel;
    private PlanProposalGenerator generator;

    @BeforeEach
    void setUp() {
        caseVectorStore = mock(VectorStore.class);
        chatModel = mock(ChatModel.class);
        generator = new PlanProposalGenerator(caseVectorStore, chatModel);
    }

    private void stubCases() {
        when(caseVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("case-reading", "案例『把书读起来』：最小动作『翻开书只读一段』。",
                        Map.of("type", "case"))));
    }

    private void stubModelReply(String text) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void searchesCasesTop3WithGoalQuery() {
        stubCases();
        stubModelReply("{}");

        generator.generate("我想养成阅读习惯", "先翻开书只读一段。");

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(caseVectorStore).similaritySearch(captor.capture());
        assertThat(captor.getValue().getTopK()).isEqualTo(3);
        assertThat(captor.getValue().getQuery()).isEqualTo("我想养成阅读习惯");
    }

    @Test
    void buildsPromptWithCasesGoalAndConfirmedPlan() {
        stubCases();
        stubModelReply("{}");

        generator.generate("我想养成阅读习惯", "先翻开书只读一段。");

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        List<Message> instructions = captor.getValue().getInstructions();
        assertThat(instructions).hasSize(2);
        String system = ((SystemMessage) instructions.get(0)).getText();
        String user = ((UserMessage) instructions.get(1)).getText();
        assertThat(system).contains("JSON").contains("title").contains("description")
                .contains("miniAction").contains("anchor").contains("255")
                .contains("不编造").contains("连续");
        assertThat(user).contains("【参考案例】").contains("把书读起来")
                .contains("【用户目标】").contains("我想养成阅读习惯")
                .contains("【已确认计划】").contains("先翻开书只读一段。");
    }

    @Test
    void returnsRawModelText() {
        stubCases();
        String json = "{\"title\":\"每天读一段书\",\"description\":\"睡前读一段\",\"miniAction\":\"翻开书只读一段\",\"anchor\":\"睡前坐到床上之后\"}";
        stubModelReply(json);

        assertThat(generator.generate("我想养成阅读习惯", "先翻开书只读一段。")).isEqualTo(json);
    }

    @Test
    void emptyCaseRetrievalReturnsNullAndSkipsModel() {
        when(caseVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        assertThat(generator.generate("我想养成阅读习惯", "先翻开书只读一段。")).isNull();
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void modelExceptionPropagates() {
        stubCases();
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("模型出网失败"));

        assertThatThrownBy(() -> generator.generate("我想养成阅读习惯", "先翻开书只读一段。"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("模型出网失败");
    }
}