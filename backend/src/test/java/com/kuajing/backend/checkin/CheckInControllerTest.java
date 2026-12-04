package com.kuajing.backend.checkin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import com.kuajing.backend.today.TodayResponse;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 对应 specs/homepage-checkin-action：POST /api/home/check-in 响应契约。
 * @WebMvcTest 切片测试，不加载数据源，不依赖本地 MySQL。
 */
@WebMvcTest(CheckInController.class)
class CheckInControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CheckInService checkInService;

    @Test
    void normalCheckInReturnsCheckedInTodayStatus() throws Exception {
        when(checkInService.checkIn(false)).thenReturn(new TodayResponse.TodayView(true, false));

        mockMvc.perform(post("/api/home/check-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"downgraded\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkedIn").value(true))
                .andExpect(jsonPath("$.downgraded").value(false));
    }

    @Test
    void downgradedCheckInReturnsDowngradedTodayStatus() throws Exception {
        when(checkInService.checkIn(true)).thenReturn(new TodayResponse.TodayView(true, true));

        mockMvc.perform(post("/api/home/check-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"downgraded\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkedIn").value(true))
                .andExpect(jsonPath("$.downgraded").value(true));
    }

    @Test
    void noActiveGoalReturnsConflict() throws Exception {
        when(checkInService.checkIn(false))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "无进行中目标"));

        mockMvc.perform(post("/api/home/check-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"downgraded\":false}"))
                .andExpect(status().isConflict());
    }
}