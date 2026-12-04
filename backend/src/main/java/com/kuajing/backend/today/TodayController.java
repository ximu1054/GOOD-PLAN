package com.kuajing.backend.today;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 今日焦点区查询端点，对应 specs/homepage-today-focus。
 */
@RestController
public class TodayController {

    private final TodayService todayService;

    public TodayController(TodayService todayService) {
        this.todayService = todayService;
    }

    @GetMapping("/api/home/today")
    public TodayResponse today() {
        return todayService.getToday();
    }
}