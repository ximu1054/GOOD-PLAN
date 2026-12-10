package com.kuajing.backend.assistant;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 助手流式回复的单个推送帧（SSE `data:` 的负载）。
 * type=chunk 时 text 为本段文本；type=end 时 text 为 null，标记本轮结束。
 * planOffer（add-plan-intent-offer）：仅 offer 回复的收尾帧为 true，前端据此画［好，做计划］［不用，就聊聊］。
 * 本结构同时用于单测断言（Service 返回帧列表）与 OpenAPI 声明（Controller 显式挂到 text/event-stream）。
 */
public record AssistantFrame(

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        String type,

        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
        String text,

        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
        Boolean planOffer) {

    /** 帧类型枚举字典（并行契约 8.1）：chunk 带文本增量，end 标记本轮结束。 */
    static final String TYPE_CHUNK = "chunk";
    static final String TYPE_END = "end";

    static AssistantFrame chunk(String text) {
        return new AssistantFrame(TYPE_CHUNK, text, null);
    }

    static AssistantFrame end() {
        return new AssistantFrame(TYPE_END, null, null);
    }

    /** 计划意图询问的收尾帧：planOffer=true，帧顺序契约不变。 */
    static AssistantFrame offerEnd() {
        return new AssistantFrame(TYPE_END, null, true);
    }
}
