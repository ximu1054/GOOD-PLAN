package com.kuajing.backend.goal;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 目标体检结果：干跑规则预警列表，可为空数组。
 */
public record GoalCheckupResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<GoalWarning> warnings) {

    public record GoalWarning(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String code,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String message,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String suggestion) {
    }
}
