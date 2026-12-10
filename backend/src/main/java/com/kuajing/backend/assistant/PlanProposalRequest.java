package com.kuajing.backend.assistant;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 计划提案请求（add-case-grounded-plan-flow）：goalText 为目标文本，planText 为用户确认后的计划草案全文。
 * 只读不写库；任一字段 trim 后为空 → 400。
 */
public record PlanProposalRequest(

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        String goalText,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        String planText) {
}