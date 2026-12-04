package com.kuajing.backend.stats;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 进度 tab 完整页响应，对应 specs/homepage-progress-tab。
 * month 为整月月历数据（含 due 标记），trend 为按周完成率趋势。
 */
public record ProgressResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) MonthHeatmap month,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<WeekPoint> trend) {

    public record MonthHeatmap(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String month,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int ratePercent,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int checkedDays,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int dueDays,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<MonthDay> days) {
    }

    public record MonthDay(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String date,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean due,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean checkedIn,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean backfilled) {
    }

    public record WeekPoint(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String weekStart,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int ratePercent,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int checkedDays,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int dueDays) {
    }
}
