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
 * POST /api/home/assistant/plan/draft 集成测试（add-case-grounded-plan-flow T3，随机端口真实请求，同 AssistantApiTest 先例）。
 * 自动化测试恒无密钥 → RAG bean 不装配 → 草案走内置简版计划；帧契约与 reply 一致（chunk+end、整句切段）。
 * 真实库只经 sql 初始化，用例前后比对行数证明零写入。
 */
@NoVendorKeysSpringBootTest
class PlanDraftApiTest {

    private static final String URI = "/api/home/assistant/plan/draft";
    private static final String SIMPLE_PLAN = PlanTestFixtures.SIMPLE_PLAN;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper mapper = new ObjectMapper();

    private ResponseEntity<String> draft(String jsonBody) {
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

    private String joinedChunks(String body) throws Exception {
        StringBuilder text = new StringBuilder();
        for (JsonNode frame : frames(body)) {
            if ("chunk".equals(frame.path("type").asText())) {
                text.append(frame.path("text").asText());
            }
        }
        return text.toString();
    }

    @Test
    void draftStreamsWithSameFrameContractAsReply() throws Exception {
        ResponseEntity<String> res = draft("{\"goalText\":\"我想养成阅读习惯\"}");

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getHeaders().getContentType()).isNotNull();
        assertThat(res.getHeaders().getContentType().toString()).contains("text/event-stream");

        List<JsonNode> frames = frames(res.getBody());
        // 无密钥 → 内置简版计划（3 句 → 3 chunk + 1 end），末帧 end 且 text 为 null
        assertThat(frames).extracting(frame -> frame.path("type").asText())
                .containsExactly("chunk", "chunk", "chunk", "end");
        assertThat(frames.get(3).path("text").isNull()).isTrue();
        assertThat(frames.get(0).path("text").asText()).endsWith("。");
        assertThat(joinedChunks(res.getBody())).isEqualTo(SIMPLE_PLAN);
    }

    @Test
    void blankGoalTextIsRejectedBeforeStreamStarts() {
        ResponseEntity<String> blank = draft("{\"goalText\":\"   \"}");
        ResponseEntity<String> missing = draft("{}");

        assertThat(blank.getStatusCode().value()).isEqualTo(400);
        assertThat(missing.getStatusCode().value()).isEqualTo(400);
        for (ResponseEntity<String> res : List.of(blank, missing)) {
            assertThat(res.getHeaders().getContentType() == null
                    || !res.getHeaders().getContentType().toString().contains("text/event-stream")).isTrue();
            String body = res.getBody() == null ? "" : res.getBody();
            assertThat(body)
                    .doesNotContain("at com.kuajing")
                    .doesNotContain("java.lang.")
                    .doesNotContain("PlanService")
                    .doesNotContain("ResponseStatusException")
                    .doesNotContain("SELECT");
        }
    }

    @Test
    void draftReadsWithoutWritingAnyRow() {
        long goalsBefore = countRows("goal");
        long checkInsBefore = countRows("check_in");

        draft("{\"goalText\":\"我想养成阅读习惯\"}");

        assertThat(countRows("goal")).isEqualTo(goalsBefore);
        assertThat(countRows("check_in")).isEqualTo(checkInsBefore);
    }

    @Test
    void apiDocsDeclaresDraftPathAndFrameSchema() throws Exception {
        JsonNode root = mapper.readTree(rest.getForEntity("/v3/api-docs", String.class).getBody());

        assertThat(root.path("paths").has(URI)).isTrue();
        JsonNode post = root.path("paths").path(URI).path("post");
        JsonNode content = post.path("responses").path("200").path("content");
        assertThat(content.has(MediaType.TEXT_EVENT_STREAM_VALUE)).isTrue();
        JsonNode frame = resolve(root, content.path(MediaType.TEXT_EVENT_STREAM_VALUE).path("schema"));
        assertThat(frame.path("properties").has("type")).isTrue();
        assertThat(frame.path("properties").has("text")).isTrue();

        assertThat(root.path("components").path("schemas").has("PlanDraftRequest")).isTrue();
        JsonNode body = resolve(root, post.path("requestBody").path("content")
                .path(MediaType.APPLICATION_JSON_VALUE).path("schema"));
        assertThat(body.path("properties").has("goalText")).isTrue();
    }

    private long countRows(String table) {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0L : count;
    }

    /** $ref 节点解析到 components.schemas（同 AssistantApiTest 先例，兼容 anyOf 包裹）。 */
    private JsonNode resolve(JsonNode root, JsonNode node) {
        JsonNode refNode = node;
        if (!refNode.has("$ref")) {
            for (String combinator : new String[] {"allOf", "anyOf"}) {
                JsonNode members = refNode.path(combinator);
                if (members.isArray()) {
                    for (JsonNode member : members) {
                        if (member.has("$ref")) {
                            refNode = member;
                            break;
                        }
                    }
                }
                if (refNode.has("$ref")) {
                    break;
                }
            }
        }
        if (!refNode.has("$ref")) {
            return node;
        }
        String ref = refNode.path("$ref").asText();
        return root.path("components").path("schemas").path(ref.substring(ref.lastIndexOf('/') + 1));
    }
}