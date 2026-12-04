package com.kuajing.backend.nudge;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 对应 specs/homepage-nudge-card：GET /api/home/nudge 与两个 PUT 端点的响应契约。
 * @WebMvcTest 切片测试，不加载数据源，不依赖本地 MySQL。
 */
@WebMvcTest(NudgeController.class)
class NudgeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private NudgeService nudgeService;

    @Test
    void returnsNudgeWhenRuleHit() throws Exception {
        when(nudgeService.getNudge())
                .thenReturn(new NudgeResponse(true, new NudgeResponse.NudgeView("最近节奏有点低谷", "recent_low")));

        mockMvc.perform(get("/api/home/nudge"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.nudge.content").value("最近节奏有点低谷"))
                .andExpect(jsonPath("$.nudge.ruleHit").value("recent_low"));
    }

    @Test
    void returnsNullNudgeWhenNoHit() throws Exception {
        when(nudgeService.getNudge()).thenReturn(new NudgeResponse(true, null));

        mockMvc.perform(get("/api/home/nudge"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.nudge").doesNotExist());
    }

    @Test
    void dismissReturnsOk() throws Exception {
        mockMvc.perform(put("/api/home/nudge/dismiss")).andExpect(status().isOk());

        verify(nudgeService).dismiss();
    }

    @Test
    void settingsReturnsOk() throws Exception {
        mockMvc.perform(put("/api/home/nudge/settings")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"enabled\":false}"))
                .andExpect(status().isOk());

        verify(nudgeService).setEnabled(false);
    }
}
