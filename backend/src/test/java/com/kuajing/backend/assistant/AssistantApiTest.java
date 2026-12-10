package com.kuajing.backend.assistant;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.kuajing.backend.NoVendorKeysSpringBootTest;
import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/ai-planning-chat：POST /api/home/assistant/reply 的流式帧契约（随机端口真实请求，同 ReviewApiTest 先例）。
 * 仓储用 mock 保证回复内容可控；真实库只经 sql 初始化，用例前后比对行数证明零写入。
 * 断言读取的是**原始帧文本**（String），解析口径与前端 assistantApi 一致：按空行分帧、只认 data: 行。
 * 本类用例靠「未配密钥」路径，钥匙属性由统一注解 {@link NoVendorKeysSpringBootTest} 钉为空串
 *（根源 add-assistant-experience-search 审查项 4，收敛于 fix-backend-test-env-coupling）：
 * 否则在导出过真钥匙的 shell 里直跑会烧博查 / 百炼配额且结果随账号余额漂移，违背「自动化测试恒离线」前置。
 */
@NoVendorKeysSpringBootTest
class AssistantApiTest {

    private static final String URI = "/api/home/assistant/reply";
    private static final Long GOAL_ID = 1L;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private GoalRepository goalRepository;

    @MockitoBean
    private CheckInRepository checkInRepository;

    private final ObjectMapper mapper = new ObjectMapper();

    private void givenGoalWithMiniAction() {
        Goal goal = new Goal();
        goal.setId(GOAL_ID);
        goal.setUserId("dev-user");
        goal.setTitle("每天背单词");
        goal.setMiniAction("背 5 个单词");
        goal.setStatus("active");
        goal.setCreatedAt(LocalDate.of(2026, 11, 1).atTime(8, 0));
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.of(goal));
    }

    /** 返回原始响应，body 为整段 SSE 文本。 */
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
    void replyStreamsChunkFramesThenEndFrame() throws Exception {
        givenGoalWithMiniAction();

        ResponseEntity<String> res = ask("{\"message\":\"今天太累了\"}");

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getHeaders().getContentType()).isNotNull();
        assertThat(res.getHeaders().getContentType().toString()).contains("text/event-stream");

        List<JsonNode> frames = frames(res.getBody());
        assertThat(frames).extracting(frame -> frame.path("type").asText())
                .containsExactly("chunk", "chunk", "end");
        // end 帧不带文本
        assertThat(frames.get(2).path("text").isNull()).isTrue();
        // 拼接后等于该输入下的完整回复，且句末标点归入前段
        assertThat(frames.get(0).path("text").asText()).endsWith("。");
        assertThat(joinedChunks(res.getBody()))
                .contains("今天状态不好就用最小动作顶着：「背 5 个单词」。")
                .endsWith("这个目标断了不算输，回来接着算。");
    }

    @Test
    void chunksAreSeparatedByPushIntervalSoTextArrivesIncrementally() {
        givenGoalWithMiniAction();
        long start = System.nanoTime();

        ask("{\"message\":\"今天太累了\"}");

        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
        // 两段 chunk 之间固定节流，整轮至少跨过 1 个间隔（真机可观察到逐段到达）
        assertThat(elapsedMillis).isGreaterThanOrEqualTo(120);
    }

    @Test
    void blankMessageIsRejectedBeforeStreamStarts() {
        givenGoalWithMiniAction();

        ResponseEntity<String> blank = ask("{\"message\":\"   \"}");
        ResponseEntity<String> missing = ask("{}");
        assertThat(blank.getStatusCode().value()).isEqualTo(400);
        assertThat(missing.getStatusCode().value()).isEqualTo(400);
        // T9 契约：400 在流开始前返回（不开半个流），且响应体不泄露堆栈/SQL/内部类名
        for (ResponseEntity<String> res : List.of(blank, missing)) {
            assertThat(res.getHeaders().getContentType() == null
                    || !res.getHeaders().getContentType().toString().contains("text/event-stream")).isTrue();
            String body = res.getBody() == null ? "" : res.getBody();
            assertThat(body)
                    .doesNotContain("at com.kuajing")
                    .doesNotContain("java.lang.")
                    .doesNotContain("AssistantService")
                    .doesNotContain("ResponseStatusException")
                    .doesNotContain("SELECT");
        }
    }

    @Test
    void missingOrNullHistoryStillCompletesStream() throws Exception {
        givenGoalWithMiniAction();

        ResponseEntity<String> withoutField = ask("{\"message\":\"今天太累了\"}");
        ResponseEntity<String> withNull = ask("{\"message\":\"今天太累了\",\"history\":null}");
        ResponseEntity<String> withEmpty = ask("{\"message\":\"今天太累了\",\"history\":[]}");

        for (ResponseEntity<String> res : List.of(withoutField, withNull, withEmpty)) {
            assertThat(res.getStatusCode().value()).isEqualTo(200);
            assertThat(frames(res.getBody()).get(frames(res.getBody()).size() - 1)
                    .path("type").asText()).isEqualTo("end");
        }
    }

    @Test
    void unknownRoleInHistoryIsIgnoredWithoutBreakingReply() throws Exception {
        givenGoalWithMiniAction();

        ResponseEntity<String> res = ask("""
                {"message":"半小时","history":[{"role":"system","text":"你每天大概能留出多少时间？"}]}
                """);

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        // system 条目被忽略 → 不承接，落回兜底追问
        assertThat(joinedChunks(res.getBody())).doesNotContain("半小时");
        assertThat(joinedChunks(res.getBody())).endsWith("你每天大概能留出多少时间？");
    }

    @Test
    void assistantReplyReadsWithoutWritingAnyRow() throws Exception {
        givenGoalWithMiniAction();
        long goalsBefore = countRows("goal");
        long checkInsBefore = countRows("check_in");

        ask("{\"message\":\"这周做得怎么样\",\"history\":[{\"role\":\"assistant\",\"text\":\"你每天大概能留出多少时间？\"}]}");

        assertThat(countRows("goal")).isEqualTo(goalsBefore);
        assertThat(countRows("check_in")).isEqualTo(checkInsBefore);
        verify(goalRepository, never()).save(any(Goal.class));
        verify(goalRepository, never()).delete(any(Goal.class));
        verify(checkInRepository, never()).save(any(CheckIn.class));
        verify(checkInRepository, never()).delete(any(CheckIn.class));
    }

    @Test
    void unexpectedFailureDoesNotLeakInternals() {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenThrow(new IllegalStateException("内部查询失败 detail=leak-me"));

        ResponseEntity<String> res = ask("{\"message\":\"今天太累了\"}");
        HttpHeaders headers = res.getHeaders();

        assertThat(res.getStatusCode().value()).isEqualTo(500);
        // 实测：本端点失败时 Spring 直接结束响应（无 Content-Type、无响应体），不会先开一个流。
        // 故口径为“没开出流 + 响应体（若有）不泄露内部信息”。
        assertThat(headers.getContentType() == null
                || !headers.getContentType().toString().contains("text/event-stream")).isTrue();
        String body = res.getBody() == null ? "" : res.getBody();
        assertThat(body)
                .doesNotContain("java.lang.IllegalStateException")
                .doesNotContain("at com.kuajing")
                .doesNotContain("AssistantService")
                .doesNotContain("leak-me");
    }

    private long countRows(String table) {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0L : count;
    }

    // ---------- 契约暴露（design 2.6 / R1：前端类型只能来自生成物） ----------

    @Test
    void apiDocsDeclaresStreamFrameSchemaForAssistantEndpoint() throws Exception {
        JsonNode root = mapper.readTree(rest.getForEntity("/v3/api-docs", String.class).getBody());
        JsonNode content = root.path("paths").path(URI).path("post")
                .path("responses").path("200").path("content");

        // 推送体必须挂在 text/event-stream 上，否则 openapi-typescript 生成不出帧类型
        assertThat(content.has(MediaType.TEXT_EVENT_STREAM_VALUE)).isTrue();
        JsonNode frame = resolve(root, content.path(MediaType.TEXT_EVENT_STREAM_VALUE).path("schema"));
        assertThat(frame.path("properties").has("type")).isTrue();
        assertThat(frame.path("properties").has("text")).isTrue();
        assertThat(expressesNull(frame.path("properties").path("text"))).isTrue();

        JsonNode schemas = root.path("components").path("schemas");
        for (String name : List.of("AssistantAskRequest", "AssistantTurn", "AssistantFrame")) {
            assertThat(schemas.has(name)).as(name).isTrue();
        }
        // 请求体字段名冻结：message / history，且 history 可空
        JsonNode body = resolve(root, root.path("paths").path(URI).path("post")
                .path("requestBody").path("content").path(MediaType.APPLICATION_JSON_VALUE)
                .path("schema"));
        assertThat(body.path("properties").has("message")).isTrue();
        JsonNode history = body.path("properties").path("history");
        assertThat(history.isMissingNode()).isFalse();
        assertThat(expressesNull(history) || expressesNull(resolve(root, history))).isTrue();
    }

    /** null 语义判定（同 ApiDocsTest 先例，兼容 3.0 nullable / 3.1 type 含 null / anyOf 包裹）。 */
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

    /** $ref 节点（含 allOf/anyOf 单 ref 包裹）解析到 components.schemas 对应 schema；其余原样返回。 */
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

    // ---------- 经验搜索分支（add-assistant-experience-search T7） ----------

    /** 与 AssistantService 内置书架默认条逐字一致（无钥匙、无博查走书架路径）。 */
    private static final String SHELF_DEFAULT =
            "有人把目标砍到 15 秒能做完：先翻开书就算数。状态差的日子，做最小版也算完成。";

    @Test
    void experienceQuestionWithoutKeysStreamsShelfCopyWithoutWriting() throws Exception {
        givenGoalWithMiniAction();
        long goalsBefore = countRows("goal");
        long checkInsBefore = countRows("check_in");

        ResponseEntity<String> res = ask("{\"message\":\"有没有自律经验\"}");

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getHeaders().getContentType()).isNotNull();
        assertThat(res.getHeaders().getContentType().toString()).contains("text/event-stream");
        List<JsonNode> frames = frames(res.getBody());
        // 帧契约不变：多个 chunk 后恰一个 end，且 planOffer 为 null
        assertThat(frames).extracting(frame -> frame.path("type").asText())
                .containsExactly("chunk", "chunk", "end");
        assertThat(frames.get(frames.size() - 1).path("planOffer").isNull()).isTrue();
        assertThat(joinedChunks(res.getBody())).isEqualTo(SHELF_DEFAULT);
        assertThat(countRows("goal")).isEqualTo(goalsBefore);
        assertThat(countRows("check_in")).isEqualTo(checkInsBefore);
    }

    @Test
    void planPhraseStillWinsOverExperienceBranch() throws Exception {
        givenGoalWithMiniAction();

        ResponseEntity<String> res = ask("{\"message\":\"帮我制定一份打卡经验的计划\"}");

        List<JsonNode> frames = frames(res.getBody());
        assertThat(frames).hasSize(2);
        assertThat(joinedChunks(res.getBody()))
                .isEqualTo("看起来你想定个计划，要我帮你做一份吗？");
        assertThat(frames.get(1).path("planOffer").asBoolean()).isTrue();
    }

    @Test
    void experienceBranchAddsNoNewEndpointOrSchema() throws Exception {
        JsonNode root = mapper.readTree(rest.getForEntity("/v3/api-docs", String.class).getBody());
        List<String> paths = new ArrayList<>();
        root.path("paths").fieldNames().forEachRemaining(paths::add);
        assertThat(paths).noneMatch(name -> name.contains("experience")
                || name.contains("search") || name.contains("bocha"));
        List<String> schemas = new ArrayList<>();
        root.path("components").path("schemas").fieldNames().forEachRemaining(schemas::add);
        assertThat(schemas).noneMatch(name -> name.contains("Experience") || name.contains("Bocha"));
        // 既有请求体与帧字段冻结：本变更不动契约
        assertThat(propertyNames(root.path("components").path("schemas").path("AssistantAskRequest")))
                .containsExactlyInAnyOrder("message", "history", "skipPlanIntent");
        assertThat(propertyNames(root.path("components").path("schemas").path("AssistantFrame")))
                .containsExactlyInAnyOrder("type", "text", "planOffer");
    }

    private List<String> propertyNames(JsonNode schema) {
        List<String> names = new ArrayList<>();
        schema.path("properties").fieldNames().forEachRemaining(names::add);
        return names;
    }
}
