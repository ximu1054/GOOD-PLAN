package com.kuajing.backend.rejoin;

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
 * 对应 specs/homepage-rejoin-banner：GET /api/home/rejoin 响应契约。
 * @WebMvcTest 切片测试，不加载数据源，不依赖本地 MySQL。
 */
@WebMvcTest(RejoinController.class)
class RejoinControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RejoinService rejoinService;

    @Test
    void returnsBrokenWithMissedDays() throws Exception {
        when(rejoinService.getRejoin()).thenReturn(new RejoinResponse(true, 2, "2026-12-13"));

        mockMvc.perform(get("/api/home/rejoin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.broken").value(true))
                .andExpect(jsonPath("$.missedDays").value(2))
                .andExpect(jsonPath("$.lastCheckInDate").value("2026-12-13"));
    }

    @Test
    void returnsNotBrokenWithNullLastCheckInDate() throws Exception {
        when(rejoinService.getRejoin()).thenReturn(new RejoinResponse(false, 0, null));

        mockMvc.perform(get("/api/home/rejoin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.broken").value(false))
                .andExpect(jsonPath("$.missedDays").value(0))
                .andExpect(jsonPath("$.lastCheckInDate").doesNotExist());
    }
}
