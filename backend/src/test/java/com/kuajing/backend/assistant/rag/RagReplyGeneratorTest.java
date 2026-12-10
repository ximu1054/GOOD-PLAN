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

import com.kuajing.backend.assistant.AssistantAskRequest;

/**
 * RagReplyGenerator 单测：mock VectorStore/ChatModel，离线零 token。
 * 覆盖：以配置 topK 检索、prompt 组装（事实+裁剪后历史+提问）、system 约束、返回模型文本、
 * 检索为空短路（不调模型）、模型/检索异常向上抛（由 compose 兜底）。
 */
class RagReplyGeneratorTest {

    private VectorStore vectorStore;
    private ChatModel chatModel;
    private RagReplyGenerator generator;

    @BeforeEach
    void setUp() {
        vectorStore = mock(VectorStore.class);
        chatModel = mock(ChatModel.class);
        generator = new RagReplyGenerator(vectorStore, chatModel, 4);
    }

    private List<AssistantAskRequest.AssistantTurn> sampleHistory() {
        return List.of(
                new AssistantAskRequest.AssistantTurn("user", "我该从哪开始"),
                new AssistantAskRequest.AssistantTurn("assistant", "先从最小动作开始。"));
    }

    private void stubModelReply(String text) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void searchesWithConfiguredTopKAndQuery() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        generator.generate("我这周做得怎么样", sampleHistory());

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        assertThat(captor.getValue().getTopK()).isEqualTo(4);
        assertThat(captor.getValue().getQuery()).isEqualTo("我这周做得怎么样");
    }

    @Test
    void buildsPromptWithFactsHistoryAndMessage() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("目标『每天背单词』，最小动作『背 5 个单词』。"),
                new Document("当月打卡 3 / 7 天。")));
        stubModelReply("这周你完成了 3 天。");

        generator.generate("我这周做得怎么样", sampleHistory());

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        List<Message> instructions = captor.getValue().getInstructions();
        assertThat(instructions).hasSize(2);
        String system = ((SystemMessage) instructions.get(0)).getText();
        String user = ((UserMessage) instructions.get(1)).getText();
        assertThat(system).contains("80 字").contains("2 到 3 句").contains("不编造")
                .contains("不鸡汤").contains("不催促").contains("不羞辱").contains("连续");
        assertThat(user).contains("目标『每天背单词』").contains("当月打卡 3 / 7 天")
                .contains("我该从哪开始").contains("先从最小动作开始")
                .contains("我这周做得怎么样");
    }

    @Test
    void returnsModelText() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("目标『每天背单词』。")));
        stubModelReply("先从背 5 个单词开始。");

        String reply = generator.generate("怎么开始", sampleHistory());

        assertThat(reply).isEqualTo("先从背 5 个单词开始。");
    }

    @Test
    void emptyRetrievalReturnsNullAndSkipsModel() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        String reply = generator.generate("怎么开始", sampleHistory());

        assertThat(reply).isNull();
        verify(vectorStore).similaritySearch(any(SearchRequest.class));
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void modelExceptionPropagates() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                new Document("目标『每天背单词』。")));
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("模型出网失败"));

        assertThatThrownBy(() -> generator.generate("怎么开始", sampleHistory()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("模型出网失败");
    }

    @Test
    void retrievalExceptionPropagates() {
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenThrow(new IllegalStateException("向量检索失败"));

        assertThatThrownBy(() -> generator.generate("怎么开始", sampleHistory()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("向量检索失败");
    }
}
