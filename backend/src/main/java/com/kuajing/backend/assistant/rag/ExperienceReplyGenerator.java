package com.kuajing.backend.assistant.rag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * 经验回复生成器（add-assistant-experience-search design 第 5/6 节）：博查 Web Search 取摘要 → 对话模型浓缩。
 * 钥匙只从环境变量 BOCHA_API_KEY 经配置注入；空钥匙零出网。
 * 搜索 / 浓缩异常向上抛，由 AssistantService catch 后退内置书架（不在本层吞）。
 */
public class ExperienceReplyGenerator {

    private static final String SEARCH_URL = "https://api.bochaai.com/v1/web-search";
    /** 博查成功码；非 200（含配额耗尽）一律视为无结果。 */
    private static final int BOCHA_OK_CODE = 200;
    private static final int PAGE_COUNT = 5;
    private static final int SUMMARY_MAX_CHARS = 300;

    /**
     * 浓缩 system 指令（design 第 6 节定死）：只依据摘要不编造、中文 3–4 句 ≤200 字（T14 由 120 放宽）、
     * 可说「翻了几篇大家的经验帖」、禁词与连续天数禁令（与 ForbiddenOutputGuard 禁词表同口径）。
     */
    private static final String SYSTEM_INSTRUCTION =
            "你是「归队」打卡助手。只依据给出的网友经验帖摘要回答，不编造来源与数据；中文；3–4 句、"
                    + "不超过 200 字；开头可以说「翻了几篇大家的经验帖」；"
                    + "不得出现「漏」「连续」「坚持」「加油」「失败」「streak」与任何连续天数；"
                    + "语气为事实陈述，不催促不鸡汤。";

    private final RestClient restClient;
    private final String apiKey;
    private final ChatModel chatModel;

    public ExperienceReplyGenerator(RestClient.Builder restClientBuilder, String apiKey, ChatModel chatModel) {
        this.restClient = restClientBuilder.build();
        this.apiKey = apiKey;
        this.chatModel = chatModel;
    }

    /** 对外：博查取摘要 → 模型浓缩；无结果返回 null（调用方退书架），护栏由调用方把关。 */
    public String generate(String message) {
        List<ExperiencePost> posts = search(message);
        if (posts == null) {
            return null;
        }
        List<Message> messages = List.of(
                new SystemMessage(SYSTEM_INSTRUCTION),
                new UserMessage(userContent(message, posts)));
        ChatResponse response = chatModel.call(new Prompt(messages));
        return response.getResult().getOutput().getText();
    }

    /** user 内容：【网友经验帖摘要】逐条「标题 — 摘要」+【用户提问】（design 第 6 节）。 */
    private static String userContent(String message, List<ExperiencePost> posts) {
        String digest = posts.stream()
                .map(post -> post.title() + " — " + post.summary())
                .collect(Collectors.joining("\n"));
        return "【网友经验帖摘要】\n" + digest + "\n【用户提问】\n" + message;
    }

    /** 包内可见供单测断言解析口径：钥匙空 / 非成功码 / 缺字段 / 空列表 → null；上游异常向上抛。 */
    List<ExperiencePost> search(String query) {
        if (apiKey == null || apiKey.isBlank()) {
            return null;
        }
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("query", query);
        requestBody.put("count", PAGE_COUNT);
        requestBody.put("summary", true);
        BochaResponse response = restClient.post()
                .uri(SEARCH_URL)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .body(requestBody)
                .retrieve()
                .body(BochaResponse.class);
        if (response == null || response.code() == null || response.code() != BOCHA_OK_CODE
                || response.data() == null || response.data().webPages() == null
                || response.data().webPages().value() == null
                || response.data().webPages().value().isEmpty()) {
            return null;
        }
        List<ExperiencePost> posts = new ArrayList<>();
        for (WebPage page : response.data().webPages().value()) {
            String summary = hasText(page.summary()) ? page.summary() : page.snippet();
            posts.add(new ExperiencePost(page.name(), truncate(summary)));
        }
        return posts;
    }

    /** 单条摘要截断 300 字符（design 第 5 节），避免长帖文撑爆 prompt。 */
    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= SUMMARY_MAX_CHARS ? value : value.substring(0, SUMMARY_MAX_CHARS);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** 单条网友经验帖（标题 + 摘要），仅包内流转，不进 OpenAPI。 */
    record ExperiencePost(String title, String summary) {
    }

    /** 博查响应（内部解析用，不进 OpenAPI schemas）。 */
    private record BochaResponse(Integer code, String msg, BochaData data) {
    }

    /** 博查 data 段。 */
    private record BochaData(BochaWebPages webPages) {
    }

    /** 博查网页结果集合（字段名为 value）。 */
    private record BochaWebPages(List<WebPage> value) {
    }

    /** 博查单条网页；summary 缺失时退 snippet。 */
    private record WebPage(String name, String summary, String snippet) {
    }
}
