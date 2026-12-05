package com.kuajing.backend.review;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 周度归因小结卡数据，对应 specs/weekly-review：GET /api/home/review。
 * 三行文案由后端固定规则模板生成；ruleHit 沿用 NudgeView.ruleHit 先例，供测试与排障，页面不展示。
 */
public record ReviewResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<ReviewWeekView> weeks) {

    public record ReviewWeekView(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String weekStart, // YYYY-MM-DD（周一）
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String weekEnd,   // YYYY-MM-DD（周日）
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String whatHappened, // 第一行
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String possibleWhy,   // 第二行
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String tryNext,       // 第三行
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String ruleHit) {     // 命中规则标识
    }
}
