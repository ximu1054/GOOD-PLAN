package com.kuajing.backend.checkin;

/**
 * POST /api/home/check-in 请求体契约。
 */
public record CheckInRequest(boolean downgraded) {
}