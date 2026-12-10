package com.kuajing.backend.weather;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 对应 specs/home-weather：GET /api/home/weather 的 HTTP 契约与状态码。
 * @WebMvcTest 切片测试，不加载数据源，不依赖本地 MySQL。
 */
@WebMvcTest(WeatherController.class)
class WeatherControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WeatherService weatherService;

    @Test
    void getWeatherReturnsThreeFieldContract() throws Exception {
        when(weatherService.current("北京")).thenReturn(new WeatherResponse("北京", "阴", -4));

        mockMvc.perform(get("/api/home/weather").param("city", "北京"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value("北京"))
                .andExpect(jsonPath("$.condition").value("阴"))
                .andExpect(jsonPath("$.temperature").value(-4));
    }

    @Test
    void blankCityMapsTo400() throws Exception {
        when(weatherService.current(any())).thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "城市名不能为空"));

        mockMvc.perform(get("/api/home/weather").param("city", "  "))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Exception"))))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void missingCityMapsTo400() throws Exception {
        when(weatherService.current(any())).thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "城市名不能为空"));

        mockMvc.perform(get("/api/home/weather"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownCityMapsTo404() throws Exception {
        when(weatherService.current("不存在的地方")).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到该城市"));

        mockMvc.perform(get("/api/home/weather").param("city", "不存在的地方"))
                .andExpect(status().isNotFound());
    }

    @Test
    void upstreamFailureMapsTo503WithoutInternals() throws Exception {
        when(weatherService.current("北京")).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "天气服务暂不可用"));

        mockMvc.perform(get("/api/home/weather").param("city", "北京"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Exception"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("at com.kuajing"))))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }
}