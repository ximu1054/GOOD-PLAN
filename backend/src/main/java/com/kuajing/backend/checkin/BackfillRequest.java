package com.kuajing.backend.checkin;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * POST /api/home/check-in/backfill 请求体契约：要补的那一天。
 */
public record BackfillRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDate date) {
}
