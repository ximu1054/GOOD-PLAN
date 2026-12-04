package com.kuajing.backend.stats;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 进度摘要查询端点，对应 specs/homepage-progress-summary。
 */
@RestController
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping("/api/home/stats")
    public StatsResponse stats() {
        return statsService.getStats();
    }
}
