package com.kuajing.backend.assistant;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kuajing.backend.NoVendorKeysSpringBootTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 计划意图询问的无钥匙集成测试（add-plan-intent-offer T2）：说法命中→offer 帧流（收尾帧 planOffer=true）、
 * 未命中→原帧流、skipPlanIntent=true→跳过识别；只读不写库；api-docs 两新可空字段契约暴露。
 * 自动化测试恒无密钥（统一注解钉死，见 NoVendorKeysSpringBootTest）；有钥匙三行见 PlanIntentOfferRagApiTest。
 */
@NoVendorKeysSpringBootTest
class PlanIntentOfferApiTest {

    private static final String URI = "/api/home/assistant/reply";
    private static final String OFFER = "看起来你想定个计划，要我帮你做一份吗？";
    private static final String PLAN_PHRASE = "帮我制定一份每天阅读的计划";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper mapper = new ObjectMapper();

    private ResponseEntity<String> ask(String jsonBody) {
        RequestEntity<String> request = RequestEntity
                .method(HttpMethod.POST, URI)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .body(jsonBody);
        return rest.exchange(request, String.class);
    }

    private List<JsonNode> frames(String body) throws Exception {
        List<JsonNode> parsed = new ArrayList<>();
        for (String frame : body.split("\n\n")) {
            if (frame.isBlank()) {
                continue;
            }
            assertThat(frame).startsWith("data:");
            parsed.add(mapper.readTree(frame.substring("data:".length())));
        }
        return parsed;
    }

    @Test
    void planPhraseStreamsOfferWithPlanOfferEndFrame() throws Exception {
        ResponseEntity<String> res = ask("{\"message\":\"" + PLAN_PHRASE + "\"}");

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getHeaders().getContentType().toString()).contains("text/event-stream");
        List<JsonNode> frames = frames(res.getBody());
        assertThat(frames).hasSize(2);
        assertThat(frames.get(0).path("type").asText()).isEqualTo("chunk");
        assertThat(frames.get(0).path("text").asText()).isEqualTo(OFFER);
        assertThat(frames.get(1).path("type").asText()).isEqualTo("end");
        assertThat(frames.get(1).path("text").isNull()).isTrue();
        assertThat(frames.get(1).path("planOffer").asBoolean()).isTrue();
    }

    @Test
    void nonPlanPhraseKeepsOriginalFrameContract() throws Exception {
        ResponseEntity<String> res = ask("{\"message\":\"今天太累了\"}");

        List<JsonNode> frames = frames(res.getBody());
        JsonNode end = frames.get(frames.size() - 1);
        assertThat(end.path("type").asText()).isEqualTo("end");
        assertThat(end.path("planOffer").isNull()).isTrue();
        assertThat(frames.get(0).path("text").asText()).contains("今天状态不好就用最小动作顶着");
    }

    @Test
    void skipPlanIntentBypassesOfferAtEndpoint() throws Exception {
        ResponseEntity<String> res = ask("{\"message\":\"" + PLAN_PHRASE + "\",\"skipPlanIntent\":true}");

        List<JsonNode> frames = frames(res.getBody());
        assertThat(frames.get(frames.size() - 1).path("planOffer").isNull()).isTrue();
        StringBuilder joined = new StringBuilder();
        for (JsonNode frame : frames) {
            if ("chunk".equals(frame.path("type").asText())) {
                joined.append(frame.path("text").asText());
            }
        }
        assertThat(joined.toString()).doesNotContain(OFFER);
    }

    @Test
    void offerReadsWithoutWritingAnyRow() {
        long goalsBefore = countRows("goal");
        long checkInsBefore = countRows("check_in");

        ask("{\"message\":\"" + PLAN_PHRASE + "\"}");

        assertThat(countRows("goal")).isEqualTo(goalsBefore);
        assertThat(countRows("check_in")).isEqualTo(checkInsBefore);
    }

    @Test
    void apiDocsDeclaresNewNullableFields() throws Exception {
        JsonNode root = mapper.readTree(rest.getForEntity("/v3/api-docs", String.class).getBody());
        JsonNode schemas = root.path("components").path("schemas");

        JsonNode request = schemas.path("AssistantAskRequest");
        assertThat(expressesNull(request.path("properties").path("skipPlanIntent"))).isTrue();
        assertThat(request.path("required").toString()).contains("skipPlanIntent");

        JsonNode frame = schemas.path("AssistantFrame");
        assertThat(expressesNull(frame.path("properties").path("planOffer"))).isTrue();
        assertThat(frame.path("required").toString()).contains("planOffer");
    }

    private long countRows(String table) {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0L : count;
    }

    /** null 语义判定（同 AssistantApiTest 先例）。 */
    private boolean expressesNull(JsonNode node) {
        if (node.path("nullable").asBoolean(false)) {
            return true;
        }
        JsonNode type = node.path("type");
        if (type.isTextual() && "null".equals(type.asText())) {
            return true;
        }
        if (type.isArray()) {
            for (JsonNode item : type) {
                if ("null".equals(item.asText())) {
                    return true;
                }
            }
        }
        for (String combinator : new String[] {"allOf", "anyOf", "oneOf"}) {
            JsonNode members = node.path(combinator);
            if (members.isArray()) {
                for (JsonNode member : members) {
                    if (expressesNull(member)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}