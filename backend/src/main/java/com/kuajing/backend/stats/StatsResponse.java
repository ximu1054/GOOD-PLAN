package com.kuajing.backend.stats;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

public record StatsResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int ratePercent,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int checkedDays,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int dueDays,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<DayCell> days) {

    public record DayCell(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String date,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean checkedIn,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean backfilled) {
    }
}
