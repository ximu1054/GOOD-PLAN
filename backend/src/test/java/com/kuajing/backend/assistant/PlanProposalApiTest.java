package com.kuajing.backend.assistant;

import java.util.List;
import java.util.Optional;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * POST /api/home/assistant/plan/proposal 集成测试（add-case-grounded-plan-flow T4，随机端口真实请求）。
 * 自动化测试恒无密钥 → 提案走确定性映射（title=goalText、description=planText、miniAction/anchor=null）；
 * willArchive 由 mock 仓储控制两种状态；真实库只经 sql 初始化，用例前后比对行数证明零写入。
 */
@NoVendorKeysSpringBootTest
class PlanProposalApiTest {

    private static final String URI = "/api/home/assistant/plan/proposal";
    private static final String GOAL = "我想养成阅读习惯";
    private static final String PLAN = "先翻开书只读一段。把它钉在睡前坐到床上之后。";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private GoalRepository goalRepository;

    private final ObjectMapper mapper = new ObjectMapper();

    private void givenActiveGoal() {
        Goal goal = new Goal();
        goal.setId(1L);
        goal.setTitle("每天背单词");
        goal.setStatus("active");
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.of(goal));
    }

    private ResponseEntity<String> propose(String jsonBody) {
        RequestEntity<String> request = RequestEntity
                .method(HttpMethod.POST, URI)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(jsonBody);
        return rest.exchange(request, String.class);
    }

    @Test
    void noKeyReturnsDeterministicMappingWithWillArchive() throws Exception {
        givenActiveGoal();

        ResponseEntity<String> res = propose("{\"goalText\":\"" + GOAL + "\",\"planText\":\"" + PLAN + "\"}");

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        JsonNode body = mapper.readTree(res.getBody());
        assertThat(body.path("title").asText()).isEqualTo(GOAL);
        assertThat(body.path("description").asText()).isEqualTo(PLAN);
        assertThat(body.path("miniAction").isNull()).isTrue();
        assertThat(body.path("anchor").isNull()).isTrue();
        assertThat(body.path("willArchive").path("id").asLong()).isEqualTo(1L);
        assertThat(body.path("willArchive").path("title").asText()).isEqualTo("每天背单词");
    }

    @Test
    void noActiveGoalReturnsWillArchiveNull() throws Exception {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.empty());

        JsonNode body = mapper.readTree(
                propose("{\"goalText\":\"" + GOAL + "\",\"planText\":\"" + PLAN + "\"}").getBody());

        assertThat(body.path("willArchive").isNull()).isTrue();
    }

    @Test
    void blankInputsReturn400WithoutInternalLeak() {
        ResponseEntity<String> blankGoal = propose("{\"goalText\":\"  \",\"planText\":\"" + PLAN + "\"}");
        ResponseEntity<String> blankPlan = propose("{\"goalText\":\"" + GOAL + "\",\"planText\":\"  \"}");
        ResponseEntity<String> missing = propose("{}");

        for (ResponseEntity<String> res : List.of(blankGoal, blankPlan, missing)) {
            assertThat(res.getStatusCode().value()).isEqualTo(400);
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
    void proposalReadsWithoutWritingAnyRow() {
        givenActiveGoal();
        long goalsBefore = countRows("goal");
        long checkInsBefore = countRows("check_in");

        propose("{\"goalText\":\"" + GOAL + "\",\"planText\":\"" + PLAN + "\"}");

        assertThat(countRows("goal")).isEqualTo(goalsBefore);
        assertThat(countRows("check_in")).isEqualTo(checkInsBefore);
        verify(goalRepository, never()).save(any(Goal.class));
        verify(goalRepository, never()).delete(any(Goal.class));
    }

    @Test
    void apiDocsDeclaresProposalPathAndSchemas() throws Exception {
        JsonNode root = mapper.readTree(rest.getForEntity("/v3/api-docs", String.class).getBody());

        assertThat(root.path("paths").has(URI)).isTrue();
        JsonNode schemas = root.path("components").path("schemas");
        for (String name : List.of("PlanProposalRequest", "PlanProposalResponse", "ArchiveRef")) {
            assertThat(schemas.has(name)).as(name).isTrue();
        }
        JsonNode response = schemas.path("PlanProposalResponse");
        // 可空字段契约（baseline 1.6）：miniAction / anchor / willArchive 表达 null 语义，五字段必 present
        for (String field : List.of("miniAction", "anchor", "willArchive")) {
            assertThat(expressesNull(response.path("properties").path(field))
                    || expressesNull(resolve(root, response.path("properties").path(field))))
                    .as(field).isTrue();
        }
        JsonNode required = response.path("required");
        assertThat(required.toString())
                .contains("title").contains("description").contains("miniAction")
                .contains("anchor").contains("willArchive");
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

    /** $ref 节点解析到 components.schemas（兼容 anyOf 包裹）。 */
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