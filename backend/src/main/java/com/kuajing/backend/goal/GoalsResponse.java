package com.kuajing.backend.goal;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 目标清单：当前进行中目标（至多一个）与已归档目标列表。
 */
public record GoalsResponse(
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) GoalResponse activeGoal,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<GoalResponse> archivedGoals) {
}
