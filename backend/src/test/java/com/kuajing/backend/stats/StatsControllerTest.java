package com.kuajing.backend.stats;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 对应 specs/homepage-progress-summary：GET /api/home/stats 响应契约。
 * @WebMvcTest 切片测试，不加载数据源，不依赖本地 MySQL。
 */
@WebMvcTest(StatsController.class)
class StatsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private StatsService statsService;

    @Test
    void returnsStatsWithDayCells() throws Exception {
        when(statsService.getStats()).thenReturn(new StatsResponse(67, 4, 6, List.of(
                new StatsResponse.DayCell("2026-12-10", true, true),
                new StatsResponse.DayCell("2026-12-11", false, false))));

        mockMvc.perform(get("/api/home/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ratePercent").value(67))
                .andExpect(jsonPath("$.checkedDays").value(4))
                .andExpect(jsonPath("$.dueDays").value(6))
                .andExpect(jsonPath("$.days[0].date").value("2026-12-10"))
                .andExpect(jsonPath("$.days[0].checkedIn").value(true))
                .andExpect(jsonPath("$.days[0].backfilled").value(true))
                .andExpect(jsonPath("$.days[1].date").value("2026-12-11"))
                .andExpect(jsonPath("$.days[1].checkedIn").value(false))
                .andExpect(jsonPath("$.days[1].backfilled").value(false));
    }

    @Test
    void returnsEmptyStatsWhenNoActiveGoal() throws Exception {
        when(statsService.getStats()).thenReturn(new StatsResponse(0, 0, 0, List.of()));

        mockMvc.perform(get("/api/home/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ratePercent").value(0))
                .andExpect(jsonPath("$.dueDays").value(0))
                .andExpect(jsonPath("$.days").isEmpty());
    }
}
