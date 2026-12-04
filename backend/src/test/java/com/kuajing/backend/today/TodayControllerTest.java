package com.kuajing.backend.today;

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
 * 对应 specs/homepage-today-focus：GET /api/home/today 响应契约。
 * @WebMvcTest 切片测试，不加载数据源，不依赖本地 MySQL。
 */
@WebMvcTest(TodayController.class)
class TodayControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TodayService todayService;

    @Test
    void returnsGoalAndTodayStatus() throws Exception {
        when(todayService.getToday()).thenReturn(new TodayResponse(
                new TodayResponse.GoalView("每天背单词", "吃完早饭"),
                new TodayResponse.TodayView(false, false)));

        mockMvc.perform(get("/api/home/today"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goal.title").value("每天背单词"))
                .andExpect(jsonPath("$.goal.anchor").value("吃完早饭"))
                .andExpect(jsonPath("$.today.checkedIn").value(false))
                .andExpect(jsonPath("$.today.downgraded").value(false));
    }

    @Test
    void returnsNullGoalWhenNoActiveGoal() throws Exception {
        when(todayService.getToday()).thenReturn(new TodayResponse(
                null, new TodayResponse.TodayView(false, false)));

        mockMvc.perform(get("/api/home/today"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goal").doesNotExist())
                .andExpect(jsonPath("$.today.checkedIn").value(false));
    }
}