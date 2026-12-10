package com.kuajing.backend.assistant;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 计划草案请求（add-case-grounded-plan-flow）：goalText 为用户输入的目标文本。
 * 只读不写库；trim 后为空 → 400，超过 500 字符截断（与 reply 的 message 同口径）。
 */
public record PlanDraftRequest(

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        String goalText) {
}