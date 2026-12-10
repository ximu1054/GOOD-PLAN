package com.kuajing.backend.weather;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 对应 specs/home-weather：契约暴露、真实状态码与只读不写库（随机端口真实请求）。
 * 钥匙恒置空（properties 覆盖）：503 分支零出网；真实库只经 sql 初始化，用例前后比对行数证明零写入。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "amap.weather.key=")
class WeatherApiTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void apiDocsDeclaresWeatherPathAndRequiredSchema() throws Exception {
        ResponseEntity<String> res = rest.getForEntity("/v3/api-docs", String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        JsonNode root = mapper.readTree(res.getBody());

        assertThat(root.path("paths").has("/api/home/weather")).isTrue();
        JsonNode schema = root.path("components").path("schemas").path("WeatherResponse");
        assertThat(schema.isMissingNode()).isFalse();
        assertThat(schema.path("properties").has("city")).isTrue();
        assertThat(schema.path("properties").has("condition")).isTrue();
        assertThat(schema.path("properties").has("temperature")).isTrue();
        assertThat(schema.path("required").toString())
                .contains("city").contains("condition").contains("temperature");
    }

    @Test
    void blankCityReturns400OnRealEndpoint() {
        // URI 变量展开由模板编码，避免手写 %20 被二次编码
        ResponseEntity<String> res = rest.getForEntity("/api/home/weather?city={city}", String.class, "  ");
        assertThat(res.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void noKeyReturns503WithoutInternals() {
        ResponseEntity<String> res = rest.getForEntity("/api/home/weather?city=北京", String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(503);
        assertThat(res.getBody())
                .doesNotContain("Exception")
                .doesNotContain("at com.kuajing")
                .doesNotContain("SELECT");
    }

    @Test
    void weatherReadsWithoutWritingAnyRow() {
        long goalsBefore = countRows("goal");
        long checkInsBefore = countRows("check_in");

        rest.getForEntity("/api/home/weather?city=北京", String.class);
        rest.getForEntity("/api/home/weather?city={city}", String.class, "  ");

        assertThat(countRows("goal")).isEqualTo(goalsBefore);
        assertThat(countRows("check_in")).isEqualTo(checkInsBefore);
    }

    private long countRows(String table) {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0L : count;
    }
}