package com.kuajing.backend.weather;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 天气查询端点（home-weather）：仅路由与参数绑定，业务规则在 WeatherService。
 */
@RestController
@RequestMapping("/api/home/weather")
public class WeatherController {

    private final WeatherService weatherService;

    public WeatherController(WeatherService weatherService) {
        this.weatherService = weatherService;
    }

    @GetMapping
    public WeatherResponse current(@RequestParam(required = false) String city) {
        return weatherService.current(city);
    }
}