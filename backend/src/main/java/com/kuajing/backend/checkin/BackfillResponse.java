package com.kuajing.backend.checkin;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * POST /api/home/check-in/backfill 响应契约：只回补了哪天，不回整份统计。
 */
public record BackfillResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDate date,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean backfilled) {
}
