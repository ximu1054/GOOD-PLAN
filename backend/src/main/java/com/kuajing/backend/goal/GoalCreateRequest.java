package com.kuajing.backend.goal;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 新建目标与体检共用请求体；四个字段必 present，可空字段由服务端 trim 后转 null。
 */
public record GoalCreateRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String description,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String miniAction,
        @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String anchor) {
}
