package com.kuajing.backend.weather;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * 天气服务装配（home-weather）：钥匙只从环境变量 AMAP_API_KEY 来（配置占位空串），
 * 空串即未配置 → 端点 503 零出网。时钟用系统时钟；缓存过期测试经构造器注入可推进时钟。
 */
@Configuration
public class WeatherConfig {

    @Bean
    public WeatherService weatherService(RestClient.Builder restClientBuilder,
            @Value("${amap.weather.key:}") String apiKey) {
        return new WeatherService(restClientBuilder, apiKey, Clock.systemUTC());
    }
}