package com.kuajing.backend.nudge;

/**
 * 干预开关请求体：{"enabled": boolean}。
 */
public record NudgeSettingsRequest(boolean enabled) {
}
