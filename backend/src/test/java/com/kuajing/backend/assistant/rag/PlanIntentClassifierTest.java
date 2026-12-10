package com.kuajing.backend.assistant.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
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

/**
 * PlanIntentClassifier 单测（add-plan-intent-offer design 第 1 节）：mock ChatModel，离线零 token。
 * 覆盖：答「是」→true、答「否」/空白/其他→false、prompt 含二选一指令与原话、异常向上抛（由 AssistantService 兜底）。
 */
class PlanIntentClassifierTest {

    private ChatModel chatModel;
    private PlanIntentClassifier classifier;

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        classifier = new PlanIntentClassifier(chatModel);
    }

    private void stubModel(String text) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void yesAnswerMeansPlanIntent() {
        stubModel("是");
        assertThat(classifier.isPlanIntent("帮我制定一份每天阅读的计划")).isTrue();

        stubModel("是。");
        assertThat(classifier.isPlanIntent("帮我制定一份每天阅读的计划")).isTrue();
    }

    @Test
    void noAnswerMeansNotPlanIntent() {
        stubModel("否");
        assertThat(classifier.isPlanIntent("这周做得怎么样")).isFalse();
    }

    @Test
    void blankOrUnexpectedAnswerMeansNotPlanIntent() {
        stubModel("");
        assertThat(classifier.isPlanIntent("嗯嗯")).isFalse();

        stubModel("也许吧");
        assertThat(classifier.isPlanIntent("嗯嗯")).isFalse();
    }

    @Test
    void promptCarriesBinaryInstructionAndMessage() {
        stubModel("否");

        classifier.isPlanIntent("帮我安排一下复习");

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        List<Message> instructions = captor.getValue().getInstructions();
        assertThat(instructions).hasSize(2);
        String system = ((SystemMessage) instructions.get(0)).getText();
        String user = ((UserMessage) instructions.get(1)).getText();
        assertThat(system).contains("意图").contains("是 或 否");
        assertThat(user).contains("帮我安排一下复习");
    }

    @Test
    void modelExceptionPropagates() {
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("意图模型出网失败"));

        assertThatThrownBy(() -> classifier.isPlanIntent("嗯嗯"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("意图模型出网失败");
    }
}