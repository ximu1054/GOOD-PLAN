package com.kuajing.backend.assistant.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * ExperienceReplyGenerator 单测（add-assistant-experience-search design 第 5 节）：博查调用与解析。
 * MockRestServiceServer 桩博查上游 + mock ChatModel，恒离线、零配额、零 token。
 * 覆盖：成功取 name+summary、缺 summary 退 snippet、单条摘要截断 300、空列表 / 非成功码 / 缺字段 → null、
 * 钥匙空串零请求、上游异常向上抛、请求体与鉴权头契约。
 */
class ExperienceReplyGeneratorTest {

    private static final String SEARCH_URL = "https://api.bochaai.com/v1/web-search";
    private static final String QUERY = "别人复盘都怎么做";

    private RestClient.Builder builder;
    private MockRestServiceServer server;
    private ChatModel chatModel;
    private ExperienceReplyGenerator generator;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        chatModel = mock(ChatModel.class);
        generator = new ExperienceReplyGenerator(builder, "test-bocha-key", chatModel);
    }

    private void respondWith(String body) {
        server.expect(requestTo(SEARCH_URL)).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    @Test
    void searchMapsWebPageNameAndSummary() {
        respondWith("""
                {"code":200,"msg":"success","data":{"webPages":{"value":[\
                {"name":"复盘帖","summary":"有人每周只写三行。"},\
                {"name":"打卡帖","summary":"有人把打卡绑在必做动作后面。"}]}}}
                """);

        List<ExperienceReplyGenerator.ExperiencePost> posts = generator.search(QUERY);

        assertThat(posts).extracting(ExperienceReplyGenerator.ExperiencePost::title)
                .containsExactly("复盘帖", "打卡帖");
        assertThat(posts).extracting(ExperienceReplyGenerator.ExperiencePost::summary)
                .containsExactly("有人每周只写三行。", "有人把打卡绑在必做动作后面。");
        server.verify();
    }

    @Test
    void missingSummaryFallsBackToSnippet() {
        respondWith("""
                {"code":200,"data":{"webPages":{"value":[\
                {"name":"复盘帖","snippet":"只有 snippet 的摘要。"}]}}}
                """);

        assertThat(generator.search(QUERY))
                .extracting(ExperienceReplyGenerator.ExperiencePost::summary)
                .containsExactly("只有 snippet 的摘要。");
        server.verify();
    }

    @Test
    void summaryLongerThanThreeHundredIsTruncated() {
        String oversized = "验".repeat(400);
        respondWith("{\"code\":200,\"data\":{\"webPages\":{\"value\":[{\"name\":\"长帖\",\"summary\":\""
                + oversized + "\"}]}}}");

        assertThat(generator.search(QUERY))
                .extracting(ExperienceReplyGenerator.ExperiencePost::summary)
                .allSatisfy(summary -> assertThat(summary).isEqualTo("验".repeat(300)));
        server.verify();
    }

    @Test
    void emptyWebPagesReturnsNull() {
        respondWith("{\"code\":200,\"data\":{\"webPages\":{\"value\":[]}}}");

        assertThat(generator.search(QUERY)).isNull();
        server.verify();
    }

    @Test
    void nonSuccessCodeReturnsNull() {
        // 配额耗尽 / 鉴权失败等按博查错误码返回，调用方据此退书架
        respondWith("{\"code\":403,\"msg\":\"quota exhausted\",\"data\":null}");

        assertThat(generator.search(QUERY)).isNull();
        server.verify();
    }

    @Test
    void missingFieldsReturnNull() {
        respondWith("{\"code\":200,\"msg\":\"success\"}");

        assertThat(generator.search(QUERY)).isNull();
        server.verify();
    }

    @Test
    void blankKeyReturnsNullWithoutAnyUpstreamRequest() {
        RestClient.Builder noKeyBuilder = RestClient.builder();
        MockRestServiceServer noKeyServer = MockRestServiceServer.bindTo(noKeyBuilder).build();
        ExperienceReplyGenerator noKeyGenerator =
                new ExperienceReplyGenerator(noKeyBuilder, "", chatModel);

        assertThat(noKeyGenerator.search(QUERY)).isNull();
        noKeyServer.verify();
    }

    @Test
    void upstreamExceptionPropagates() {
        server.expect(requestTo(SEARCH_URL)).andExpect(method(HttpMethod.POST))
                .andRespond(withException(new IOException(
                        "I/O error on POST request for \"" + SEARCH_URL
                                + "\": Authorization: Bearer fake-bocha-key")));

        assertThatThrownBy(() -> generator.search(QUERY)).isInstanceOf(RuntimeException.class);
        server.verify();
    }

    @Test
    void requestCarriesCountFiveSummaryTrueAndBearerHeader() {
        server.expect(requestTo(SEARCH_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-bocha-key"))
                .andExpect(header("Content-Type", "application/json"))
                .andExpect(content().string(allOf(
                        containsString("\"query\":\"" + QUERY + "\""),
                        containsString("\"count\":5"),
                        containsString("\"summary\":true"))))
                .andRespond(withSuccess("""
                        {"code":200,"data":{"webPages":{"value":[{"name":"复盘帖","summary":"三行法。"}]}}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(generator.search(QUERY)).hasSize(1);
        server.verify();
    }

    // ---------- 浓缩生成（T4：design 第 6 节） ----------

    private static final String SEARCH_OK = """
            {"code":200,"data":{"webPages":{"value":[\
            {"name":"复盘帖","summary":"有人每周只写三行。"}]}}}
            """;

    private void stubModel(String text) {
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void generateConcentratesSearchDigestIntoPromptAndPassesModelTextThrough() {
        respondWith(SEARCH_OK);
        stubModel("翻了几篇大家的经验帖，有人每周只写三行：做成了什么、卡在哪、下周试什么。");

        String reply = generator.generate(QUERY);

        // 护栏在调用方：本类只负责原样传出模型文本
        assertThat(reply).isEqualTo("翻了几篇大家的经验帖，有人每周只写三行：做成了什么、卡在哪、下周试什么。");
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        List<Message> instructions = captor.getValue().getInstructions();
        assertThat(instructions).hasSize(2);
        String system = ((SystemMessage) instructions.get(0)).getText();
        String user = ((UserMessage) instructions.get(1)).getText();
        // 字数上限 200（T14 用户拍板：由 120 放宽，真机实测模型会回 124 字）
        assertThat(system).contains("200 字").contains("连续").contains("加油");
        assertThat(user).contains("【网友经验帖摘要】").contains("【用户提问】")
                .contains("复盘帖 — 有人每周只写三行。")
                .contains(QUERY);
        server.verify();
    }

    @Test
    void generateDoesNotGuardModelTextItself() {
        respondWith(SEARCH_OK);
        stubModel("你已经连续打卡 3 天了，加油。");

        assertThat(generator.generate(QUERY)).contains("连续");
        server.verify();
    }

    @Test
    void generateReturnsNullWithoutCallingModelWhenSearchIsEmpty() {
        respondWith("{\"code\":200,\"data\":{\"webPages\":{\"value\":[]}}}");

        assertThat(generator.generate(QUERY)).isNull();
        verifyNoInteractions(chatModel);
        server.verify();
    }

    @Test
    void generateReturnsNullWithoutKeyAndMakesNoRequest() {
        RestClient.Builder blankKeyBuilder = RestClient.builder();
        MockRestServiceServer blankKeyServer = MockRestServiceServer.bindTo(blankKeyBuilder).build();
        ExperienceReplyGenerator blankKeyGenerator =
                new ExperienceReplyGenerator(blankKeyBuilder, "", chatModel);

        // 空钥匙：不走搜索也不调模型（零出网、零 token）
        assertThat(blankKeyGenerator.generate(QUERY)).isNull();
        verifyNoInteractions(chatModel);
        blankKeyServer.verify();
    }

    @Test
    void generatePropagatesModelException() {
        respondWith(SEARCH_OK);
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new IllegalStateException("浓缩模型出网失败 Authorization: Bearer fake-bocha-key"));

        assertThatThrownBy(() -> generator.generate(QUERY)).isInstanceOf(IllegalStateException.class);
        server.verify();
    }
}
