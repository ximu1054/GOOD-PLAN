package com.kuajing.backend.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.kuajing.backend.assistant.rag.ExperienceIntentClassifier;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 计划意图询问的有钥匙集成测试（add-plan-intent-offer T2 降级矩阵有钥匙三行 + skip）：
 * 测试属性置假密钥开启门控，ChatModel 与两向量库用 @MockitoBean 替换，离线零 token。
 * 分类器「是」→offer；「否」/异常→原回复管线（事实检索置空走模板，避免二次模型调用干扰计数）。
 * add-assistant-experience-search 后同门控下多了经验意图小调用；本类只考计划意图，
 * 故将 ExperienceIntentClassifier 置 mock（默认答否）以隔离，保留原有模型调用计数断言强度。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "DASHSCOPE_API_KEY=test-key-not-real",
        "assistant.rag.vector-file=target/test-intent-rag/facts.json",
        "assistant.rag.case-vector-file=target/test-intent-rag/cases.json"
})
class PlanIntentOfferRagApiTest {

    private static final String URI = "/api/home/assistant/reply";
    private static final String OFFER = "看起来你想定个计划，要我帮你做一份吗？";
    private static final String PLAN_PHRASE = "帮我制定一份每天阅读的计划";

    @Autowired
    private TestRestTemplate rest;

    @MockitoBean
    private ChatModel chatModel;

    @MockitoBean(name = "caseVectorStore")
    private SimpleVectorStore caseVectorStore;

    @MockitoBean(name = "vectorStore")
    private SimpleVectorStore vectorStore;

    @MockitoBean
    private GoalRepository goalRepository;

    /** 经验意图分类器（同一 DASHSCOPE 门控装配）：本类不考它，置 mock 默认答否以隔离模型调用计数。 */
    @MockitoBean
    private ExperienceIntentClassifier experienceIntentClassifier;

    private final ObjectMapper mapper = new ObjectMapper();

    private void givenGoalWithMiniAction() {
        Goal goal = new Goal();
        goal.setId(1L);
        goal.setTitle("每天背单词");
        goal.setMiniAction("背 5 个单词");
        goal.setStatus("active");
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.of(goal));
    }

    private void stubClassifier(String answer) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(answer)))));
    }

    private ResponseEntity<String> ask(String jsonBody) {
        RequestEntity<String> request = RequestEntity
                .method(HttpMethod.POST, URI)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .body(jsonBody);
        return rest.exchange(request, String.class);
    }

    private List<JsonNode> frames(String body) throws Exception {
        List<JsonNode> parsed = new ArrayList<>();
        for (String frame : body.split("\n\n")) {
            if (frame.isBlank()) {
                continue;
            }
            assertThat(frame).startsWith("data:");
            parsed.add(mapper.readTree(frame.substring("data:".length())));
        }
        return parsed;
    }

    private String joined(String body) throws Exception {
        StringBuilder text = new StringBuilder();
        for (JsonNode frame : frames(body)) {
            if ("chunk".equals(frame.path("type").asText())) {
                text.append(frame.path("text").asText());
            }
        }
        return text.toString();
    }

    @Test
    void classifierYesStreamsOffer() throws Exception {
        givenGoalWithMiniAction();
        stubClassifier("是");

        List<JsonNode> frames = frames(ask("{\"message\":\"" + PLAN_PHRASE + "\"}").getBody());

        assertThat(frames).hasSize(2);
        assertThat(frames.get(0).path("text").asText()).isEqualTo(OFFER);
        assertThat(frames.get(1).path("planOffer").asBoolean()).isTrue();
    }

    @Test
    void classifierNoKeepsOriginalPipeline() throws Exception {
        givenGoalWithMiniAction();
        stubClassifier("否");
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        ResponseEntity<String> res = ask("{\"message\":\"今天太累了\"}");

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(joined(res.getBody())).contains("今天状态不好就用最小动作顶着");
        List<JsonNode> frames = frames(res.getBody());
        assertThat(frames.get(frames.size() - 1).path("planOffer").isNull()).isTrue();
        // 只多一次意图调用；检索为空短路后不再调模型生成
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void classifierExceptionKeepsOriginalPipeline() throws Exception {
        givenGoalWithMiniAction();
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("意图模型出网失败"));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        ResponseEntity<String> res = ask("{\"message\":\"今天太累了\"}");

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(joined(res.getBody())).contains("今天状态不好就用最小动作顶着");
        String body = res.getBody();
        assertThat(body).doesNotContain("java.lang.").doesNotContain("at com.kuajing");
    }

    @Test
    void skipPlanIntentNeverCallsClassifier() throws Exception {
        givenGoalWithMiniAction();

        ResponseEntity<String> res = ask("{\"message\":\"" + PLAN_PHRASE + "\",\"skipPlanIntent\":true}");

        assertThat(joined(res.getBody())).doesNotContain(OFFER);
        verify(chatModel, never()).call(any(Prompt.class));
    }
}