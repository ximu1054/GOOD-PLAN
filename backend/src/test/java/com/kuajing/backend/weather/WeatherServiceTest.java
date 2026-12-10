package com.kuajing.backend.weather;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;

/**
 * 对应 specs/home-weather：城市校验、钥匙门控与行政区划解析（T2）。
 * MockRestServiceServer 桩掉高德上游，恒离线、零配额消耗。
 */
class WeatherServiceTest {

    private RestClient.Builder builder;
    private MockRestServiceServer server;
    private WeatherService service;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new WeatherService(builder, "test-key", Clock.systemUTC());
    }

    private void expectDistrict(String body) {
        server.expect(requestTo(startsWith("https://restapi.amap.com/v3/config/district")))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void assertStatus(int expected, String city) {
        assertThatThrownBy(() -> service.current(city))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(expected));
    }

    @Test
    void nullCityRejected400() {
        assertStatus(400, null);
        server.verify();
    }

    @Test
    void blankCityRejected400() {
        assertStatus(400, "   ");
        server.verify();
    }

    @Test
    void overlongCityRejected400() {
        assertStatus(400, "北".repeat(51));
        server.verify();
    }

    @Test
    void noKeyReturns503WithoutUpstreamCall() {
        RestClient.Builder noKeyBuilder = RestClient.builder();
        MockRestServiceServer noKeyServer = MockRestServiceServer.bindTo(noKeyBuilder).build();
        WeatherService noKeyService = new WeatherService(noKeyBuilder, "", Clock.systemUTC());

        assertThatThrownBy(() -> noKeyService.current("北京"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(503));
        noKeyServer.verify();
    }

    @Test
    void districtEmptyResultsReturns404() {
        expectDistrict("{\"status\":\"1\",\"info\":\"OK\",\"infocode\":\"10000\",\"districts\":[]}");
        assertStatus(404, "不存在的地方");
        server.verify();
    }

    @Test
    void districtMissingResultsReturns404() {
        expectDistrict("{\"status\":\"1\",\"info\":\"OK\",\"infocode\":\"10000\"}");
        assertStatus(404, "北京");
        server.verify();
    }

    @Test
    void districtBusinessFailureReturns503() {
        expectDistrict("{\"status\":\"0\",\"info\":\"INVALID_USER_KEY\",\"infocode\":\"10001\"}");
        assertStatus(503, "北京");
        server.verify();
    }

    // ---- T3：天气实况解析、禁词检查与脱敏日志 ----

    private static final String DISTRICT_OK = "{\"status\":\"1\",\"info\":\"OK\",\"infocode\":\"10000\","
            + "\"districts\":[{\"adcode\":\"110000\",\"name\":\"北京\",\"level\":\"city\"}]}";

    private void expectWeather(String body) {
        server.expect(requestTo(startsWith("https://restapi.amap.com/v3/weather/weatherInfo")))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private String lives(String weather, String temperature) {
        return "{\"status\":\"1\",\"info\":\"OK\",\"infocode\":\"10000\","
                + "\"lives\":[{\"weather\":\"" + weather + "\",\"temperature\":\"" + temperature + "\"}]}";
    }

    private ListAppender<ILoggingEvent> attachWarnAppender() {
        Logger logger = (Logger) LoggerFactory.getLogger(WeatherService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private void detachAppender(ListAppender<ILoggingEvent> appender) {
        ((Logger) LoggerFactory.getLogger(WeatherService.class)).detachAppender(appender);
    }

    @Test
    void twoHopSuccessTrimsCityAndParsesLives() {
        server.expect(requestTo(containsString("keywords=%E5%8C%97%E4%BA%AC")))
                .andRespond(withSuccess(DISTRICT_OK, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("city=110000")))
                .andRespond(withSuccess(lives("阴", "-4"), MediaType.APPLICATION_JSON));

        WeatherResponse response = service.current(" 北京 ");

        assertThat(response.city()).isEqualTo("北京");
        assertThat(response.condition()).isEqualTo("阴");
        assertThat(response.temperature()).isEqualTo(-4);
        server.verify();
    }

    @Test
    void livesEmptyReturns503() {
        expectDistrict(DISTRICT_OK);
        expectWeather("{\"status\":\"1\",\"lives\":[]}");
        assertStatus(503, "北京");
        server.verify();
    }

    @Test
    void livesMissingWeatherReturns503() {
        expectDistrict(DISTRICT_OK);
        expectWeather("{\"status\":\"1\",\"lives\":[{\"temperature\":\"-4\"}]}");
        assertStatus(503, "北京");
        server.verify();
    }

    @Test
    void temperatureNotIntegerReturns503() {
        expectDistrict(DISTRICT_OK);
        expectWeather(lives("阴", "abc"));
        assertStatus(503, "北京");
        server.verify();
    }

    @Test
    void forbiddenConditionReturns503() {
        expectDistrict(DISTRICT_OK);
        expectWeather(lives("坚持晴", "-4"));
        assertStatus(503, "北京");
        server.verify();
    }

    @Test
    void commonWeatherWordsPassGuard() {
        for (String word : new String[] { "晴", "多云", "阴", "阵雨", "雷阵雨", "小雨", "中雨", "大雨", "雪", "雾", "霾" }) {
            RestClient.Builder b = RestClient.builder();
            MockRestServiceServer s = MockRestServiceServer.bindTo(b).build();
            WeatherService svc = new WeatherService(b, "test-key", Clock.systemUTC());
            s.expect(requestTo(startsWith("https://restapi.amap.com/v3/config/district")))
                    .andRespond(withSuccess(DISTRICT_OK, MediaType.APPLICATION_JSON));
            s.expect(requestTo(startsWith("https://restapi.amap.com/v3/weather/weatherInfo")))
                    .andRespond(withSuccess(lives(word, "3"), MediaType.APPLICATION_JSON));

            assertThat(svc.current("北京").condition()).isEqualTo(word);
            s.verify();
        }
    }

    @Test
    void weatherBusinessFailureLogsInfocodeOnly() {
        expectDistrict(DISTRICT_OK);
        expectWeather("{\"status\":\"0\",\"info\":\"DAILY_QUERY_OVER_LIMIT\",\"infocode\":\"10003\"}");
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            assertStatus(503, "北京");
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("10003")
                    && e.getFormattedMessage().contains("DAILY_QUERY_OVER_LIMIT")
                    && !e.getFormattedMessage().contains("key=")
                    && e.getThrowableProxy() == null);
        } finally {
            detachAppender(appender);
        }
        server.verify();
    }

    @Test
    void upstreamExceptionRedactsKeyInWarn() {
        expectDistrict(DISTRICT_OK);
        server.expect(requestTo(startsWith("https://restapi.amap.com/v3/weather/weatherInfo")))
                .andRespond(withException(new java.io.IOException(
                        "I/O error on GET request for \"https://restapi.amap.com/v3/weather/weatherInfo"
                                + "?city=110000&extensions=base&key=fake-secret\": connection reset")));
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            assertStatus(503, "北京");
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("key=***")
                    && e.getThrowableProxy() == null);
            assertThat(appender.list).allMatch(e -> !e.getFormattedMessage().contains("fake-secret"));
        } finally {
            detachAppender(appender);
        }
        server.verify();
    }

    // ---- T4：10 分钟缓存 ----

    /** 可推进时钟：缓存过期场景用。 */
    private static final class MutableClock extends Clock {
        private long millis;

        MutableClock(long millis) {
            this.millis = millis;
        }

        void advance(long delta) {
            millis += delta;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }

    private void expectOneRound() {
        expectDistrict(DISTRICT_OK);
        expectWeather(lives("阴", "-4"));
    }

    @Test
    void cacheHitWithinTtlMakesOneUpstreamRound() {
        MutableClock clock = new MutableClock(1_000_000L);
        RestClient.Builder b = RestClient.builder();
        MockRestServiceServer s = MockRestServiceServer.bindTo(b).build();
        WeatherService svc = new WeatherService(b, "test-key", clock);
        s.expect(requestTo(startsWith("https://restapi.amap.com/v3/config/district")))
                .andRespond(withSuccess(DISTRICT_OK, MediaType.APPLICATION_JSON));
        s.expect(requestTo(startsWith("https://restapi.amap.com/v3/weather/weatherInfo")))
                .andRespond(withSuccess(lives("阴", "-4"), MediaType.APPLICATION_JSON));

        WeatherResponse first = svc.current("北京");
        clock.advance(60_000L);
        WeatherResponse second = svc.current("北京");

        assertThat(second).isEqualTo(first);
        s.verify();
    }

    @Test
    void cacheExpiryRefetchesAndHitAgainStaysCached() {
        MutableClock clock = new MutableClock(1_000_000L);
        RestClient.Builder b = RestClient.builder();
        MockRestServiceServer s = MockRestServiceServer.bindTo(b).build();
        WeatherService svc = new WeatherService(b, "test-key", clock);
        s.expect(requestTo(startsWith("https://restapi.amap.com/v3/config/district")))
                .andRespond(withSuccess(DISTRICT_OK, MediaType.APPLICATION_JSON));
        s.expect(requestTo(startsWith("https://restapi.amap.com/v3/weather/weatherInfo")))
                .andRespond(withSuccess(lives("阴", "-4"), MediaType.APPLICATION_JSON));
        s.expect(requestTo(startsWith("https://restapi.amap.com/v3/config/district")))
                .andRespond(withSuccess(DISTRICT_OK, MediaType.APPLICATION_JSON));
        s.expect(requestTo(startsWith("https://restapi.amap.com/v3/weather/weatherInfo")))
                .andRespond(withSuccess(lives("晴", "3"), MediaType.APPLICATION_JSON));

        svc.current("北京");
        clock.advance(11 * 60_000L);
        WeatherResponse refreshed = svc.current("北京");
        WeatherResponse cachedAgain = svc.current("北京");

        assertThat(refreshed.condition()).isEqualTo("晴");
        assertThat(cachedAgain).isEqualTo(refreshed);
        s.verify();
    }

    @Test
    void failuresAreNotCached() {
        // 期望须在任何请求前声明（MockRestServiceServer 有序管理器约束）
        expectDistrict("{\"status\":\"1\",\"districts\":[]}");
        expectOneRound();

        assertStatus(404, "北京");
        WeatherResponse response = service.current("北京");

        assertThat(response.city()).isEqualTo("北京");
        server.verify();
    }
}