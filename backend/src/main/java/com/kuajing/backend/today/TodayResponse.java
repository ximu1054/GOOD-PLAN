package com.kuajing.backend.today;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * GET /api/home/today 响应契约：只含本期 UI 消费的字段，不暴露实体。
 * nullable 声明进入 OpenAPI schema，供前端类型生成含 null 联合；
 * requiredMode 保证字段必 present（record 默认不生成 required 列表）。
 */
public record TodayResponse(
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) GoalView goal,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) TodayView today) {

    public record GoalView(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
            @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String anchor) {
    }

    public record TodayView(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean checkedIn,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean downgraded) {
    }
}