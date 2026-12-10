package com.kuajing.backend.weather;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import com.kuajing.backend.assistant.rag.ForbiddenOutputGuard;

/**
 * 天气查询服务（home-weather）：校验、钥匙门控、高德两跳调用、禁词检查、缓存与脱敏日志。
 * 钥匙只从环境变量 AMAP_API_KEY 来（构造器注入配置值）；不写任何业务表。
 * 上游 URL 含 key 明文：日志绝不记完整 URL，异常消息先打码再入 warn。
 */
public class WeatherService {

    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);

    private static final String DISTRICT_URL = "https://restapi.amap.com/v3/config/district";
    private static final String WEATHER_URL = "https://restapi.amap.com/v3/weather/weatherInfo";
    private static final long CACHE_TTL_MILLIS = 10 * 60_000L;

    private final RestClient restClient;
    private final String apiKey;
    private final Clock clock;
    private final ForbiddenOutputGuard guard = new ForbiddenOutputGuard();
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public WeatherService(RestClient.Builder restClientBuilder, String apiKey, Clock clock) {
        this.restClient = restClientBuilder.build();
        this.apiKey = apiKey;
        this.clock = clock;
    }

    public WeatherResponse current(String city) {
        String name = city == null ? "" : city.trim();
        if (name.isEmpty() || name.length() > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "城市名不能为空且不超过 50 字符");
        }
        if (apiKey == null || apiKey.isBlank()) {
            // 预期部署态：不出网、不记 warn
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "天气服务暂不可用");
        }
        CacheEntry hit = cache.get(name);
        if (hit != null && clock.millis() - hit.fetchedAt() < CACHE_TTL_MILLIS) {
            return hit.response();
        }
        try {
            District district = resolveDistrict(name);
            WeatherResponse response = fetchWeather(district);
            cache.put(name, new CacheEntry(response, clock.millis()));
            return response;
        } catch (RestClientException e) {
            log.warn("amap call failed: {} {}", e.getClass().getSimpleName(), redact(String.valueOf(e.getMessage())));
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "天气服务暂不可用");
        }
    }

    private WeatherResponse fetchWeather(District district) {
        AmapWeather body = restClient.get()
                .uri(URI.create(WEATHER_URL + "?city=" + district.adcode() + "&extensions=base&key=" + apiKey))
                .retrieve()
                .body(AmapWeather.class);
        if (body == null || !"1".equals(body.status())) {
            log.warn("amap weather failed: infocode={} info={}",
                    body == null ? null : body.infocode(), body == null ? null : body.info());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "天气服务暂不可用");
        }
        if (body.lives() == null || body.lives().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "天气服务暂不可用");
        }
        Live live = body.lives().get(0);
        if (live.weather() == null || live.weather().isBlank() || !guard.isClean(live.weather())) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "天气服务暂不可用");
        }
        int temperature;
        try {
            temperature = Integer.parseInt(live.temperature());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "天气服务暂不可用");
        }
        return new WeatherResponse(district.name(), live.weather(), temperature);
    }

    /** 异常消息可能回声含 key 的 URL：入日志前打码，钥匙绝不入日志。 */
    private static String redact(String message) {
        return message.replaceAll("key=[^&\\s\"']+", "key=***");
    }

    private District resolveDistrict(String name) {
        AmapDistrict body = restClient.get()
                .uri(URI.create(DISTRICT_URL + "?keywords=" + URLEncoder.encode(name, StandardCharsets.UTF_8)
                        + "&subdistrict=0&key=" + apiKey))
                .retrieve()
                .body(AmapDistrict.class);
        if (body == null || !"1".equals(body.status())) {
            log.warn("amap district failed: infocode={} info={}",
                    body == null ? null : body.infocode(), body == null ? null : body.info());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "天气服务暂不可用");
        }
        if (body.districts() == null || body.districts().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到该城市");
        }
        return body.districts().get(0);
    }

    /** 高德行政区划响应（内部解析用，不进 OpenAPI schemas）。 */
    record AmapDistrict(String status, String info, String infocode, List<District> districts) {
    }

    /** 高德行政区条目（内部解析用）。 */
    record District(String adcode, String name) {
    }

    /** 高德天气实况响应（内部解析用，不进 OpenAPI schemas）。 */
    record AmapWeather(String status, String info, String infocode, List<Live> lives) {
    }

    /** 高德实况条目（内部解析用）。 */
    record Live(String weather, String temperature) {
    }

    /** 缓存条目：成功结果 + 取数时刻；失败不写缓存。 */
    private record CacheEntry(WeatherResponse response, long fetchedAt) {
    }
}