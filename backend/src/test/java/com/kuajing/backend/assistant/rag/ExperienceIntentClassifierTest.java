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
 * ExperienceIntentClassifier 单测（add-assistant-experience-search design 第 4 节）：mock ChatModel，离线零 token。
 * 口径镜像 PlanIntentClassifierTest：答「是」/「是。」→ true、答「否」/ 空白 / 其他 → false、
 * 异常向上抛（由 AssistantService 按「否」兜底走原管线）。
 */
class ExperienceIntentClassifierTest {

    private ChatModel chatModel;
    private ExperienceIntentClassifier classifier;

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        classifier = new ExperienceIntentClassifier(chatModel);
    }

    private void stubModel(String text) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void yesAnswerMeansExperienceIntent() {
        stubModel("是");
        assertThat(classifier.isExperienceIntent("别人复盘都怎么做")).isTrue();

        stubModel("是。");
        assertThat(classifier.isExperienceIntent("有没有自律的经验帖")).isTrue();
    }

    @Test
    void noAnswerMeansNotExperienceIntent() {
        stubModel("否");
        assertThat(classifier.isExperienceIntent("这周做得怎么样")).isFalse();
    }

    @Test
    void blankOrUnexpectedAnswerMeansNotExperienceIntent() {
        stubModel("");
        assertThat(classifier.isExperienceIntent("嗯嗯")).isFalse();

        stubModel("也许吧");
        assertThat(classifier.isExperienceIntent("嗯嗯")).isFalse();
    }

    @Test
    void promptCarriesBinaryInstructionAndMessage() {
        stubModel("否");

        classifier.isExperienceIntent("大家的打卡经验有没有");

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        List<Message> instructions = captor.getValue().getInstructions();
        assertThat(instructions).hasSize(2);
        String system = ((SystemMessage) instructions.get(0)).getText();
        String user = ((UserMessage) instructions.get(1)).getText();
        assertThat(system).contains("经验").contains("是 或 否");
        assertThat(user).contains("大家的打卡经验有没有");
    }

    @Test
    void modelExceptionPropagates() {
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("经验意图模型出网失败"));

        assertThatThrownBy(() -> classifier.isExperienceIntent("嗯嗯"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("经验意图模型出网失败");
    }
}
