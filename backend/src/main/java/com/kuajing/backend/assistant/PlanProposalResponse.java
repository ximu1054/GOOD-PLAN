package com.kuajing.backend.assistant;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 计划提案响应（add-case-grounded-plan-flow design 第 4/7 节）：结构化目标四字段 + 归档提示。
 * miniAction / anchor 可空（确定性映射时为 null）；willArchive 可空（无 active 目标时为 null）。
 * 可空字段按 baseline 1.6 标注，由 OpenApiNullabilityConfig 规范化后前端得 T | null。
 */
public record PlanProposalResponse(

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        String title,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        String description,

        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
        String miniAction,

        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
        String anchor,

        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED)
        ArchiveRef willArchive) {

    /** 将被归档的当前 active 目标引用（执行时前端据此先 archive 再 create）。 */
    public record ArchiveRef(

            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            Long id,

            @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
            String title) {
    }
}