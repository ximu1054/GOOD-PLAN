package com.kuajing.backend.stats;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 对应 specs/homepage-progress-tab：GET /api/home/progress 参数与响应契约。
 * @WebMvcTest 切片测试，不加载数据源，不依赖本地 MySQL。
 */
@WebMvcTest(ProgressController.class)
class ProgressControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProgressService progressService;

    private ProgressResponse sample() {
        return new ProgressResponse(
                new ProgressResponse.MonthHeatmap("2026-12", 67, 4, 6, List.of(
                        new ProgressResponse.MonthDay("2026-12-01", false, false, false),
                        new ProgressResponse.MonthDay("2026-12-10", true, true, true))),
                List.of(new ProgressResponse.WeekPoint("2026-12-14", 50, 1, 2)));
    }

    @Test
    void defaultsToEightWeeks() throws Exception {
        when(progressService.getProgress(8)).thenReturn(sample());

        mockMvc.perform(get("/api/home/progress"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month.month").value("2026-12"))
                .andExpect(jsonPath("$.month.ratePercent").value(67))
                .andExpect(jsonPath("$.month.dueDays").value(6))
                .andExpect(jsonPath("$.month.days[0].date").value("2026-12-01"))
                .andExpect(jsonPath("$.month.days[0].due").value(false))
                .andExpect(jsonPath("$.month.days[1].due").value(true))
                .andExpect(jsonPath("$.month.days[1].checkedIn").value(true))
                .andExpect(jsonPath("$.month.days[1].backfilled").value(true))
                .andExpect(jsonPath("$.trend[0].weekStart").value("2026-12-14"))
                .andExpect(jsonPath("$.trend[0].dueDays").value(2));
    }

    @Test
    void passesWeeksQueryParam() throws Exception {
        when(progressService.getProgress(12)).thenReturn(sample());

        mockMvc.perform(get("/api/home/progress").param("weeks", "12"))
                .andExpect(status().isOk());

        verify(progressService).getProgress(12);
    }
}
