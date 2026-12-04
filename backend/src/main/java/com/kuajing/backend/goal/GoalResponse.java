package com.kuajing.backend.goal;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 目标对外契约，不暴露实体与 userId。
 */
public record GoalResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String description,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String miniAction,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String anchor,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String status,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDateTime createdAt,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) LocalDateTime archivedAt) {
}
