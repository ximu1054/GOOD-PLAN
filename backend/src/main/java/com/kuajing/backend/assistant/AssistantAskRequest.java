package com.kuajing.backend.assistant;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 助手提问请求：message 为本次提问，history 为浏览器持有的对话历史（首轮可为 null）。
 * 后端只读取、不落库；history 可空故标 nullable，由 OpenApiNullabilityConfig 规范化后前端得 T | null。
 * skipPlanIntent（add-plan-intent-offer）：true＝跳过计划意图识别直接走原回复管线（"不用，就聊聊"重发用）。
 */
public record AssistantAskRequest(

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        String message,

        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
        List<AssistantTurn> history,

        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
        Boolean skipPlanIntent) {

    /** 一条历史消息；role 取值 user / assistant，其它值在后端被忽略。 */
    public record AssistantTurn(

            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            String role,

            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            String text) {
    }
}
