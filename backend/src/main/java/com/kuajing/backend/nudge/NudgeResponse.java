package com.kuajing.backend.nudge;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 干预卡片响应，对应 specs/homepage-nudge-card。
 */
public record NudgeResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean enabled,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) NudgeView nudge) {

    public record NudgeView(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String content,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String ruleHit) {
    }
}
