package com.kuajing.backend.rejoin;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 归队判定响应，对应 specs/homepage-rejoin-banner。
 */
public record RejoinResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean broken,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int missedDays,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String lastCheckInDate) {
}
