package com.kuajing.backend.weather;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 天气实况对外 DTO（home-weather）：city 为高德行政区名、condition 为高德实况中文天气、
 * temperature 为整数摄氏度。三字段均非空必填；普通 JSON，走既有 gen:api 链路。
 */
public record WeatherResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String city,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String condition,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Integer temperature) {
}