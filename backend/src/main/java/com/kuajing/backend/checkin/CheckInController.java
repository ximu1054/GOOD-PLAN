package com.kuajing.backend.checkin;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.kuajing.backend.today.TodayResponse;

/**
 * 一键打卡与补签写入端点，对应 specs/homepage-checkin-action。
 */
@RestController
public class CheckInController {

    private final CheckInService checkInService;

    public CheckInController(CheckInService checkInService) {
        this.checkInService = checkInService;
    }

    @PostMapping("/api/home/check-in")
    public TodayResponse.TodayView checkIn(@RequestBody CheckInRequest request) {
        return checkInService.checkIn(request.downgraded());
    }

    @PostMapping("/api/home/check-in/backfill")
    public BackfillResponse backfill(@RequestBody BackfillRequest request) {
        return checkInService.backfill(request.date());
    }
}