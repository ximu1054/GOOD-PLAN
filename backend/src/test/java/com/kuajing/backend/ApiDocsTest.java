package com.kuajing.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kuajing.backend.assistant.rag.CaseLibraryService;
import com.kuajing.backend.assistant.rag.ExperienceReplyGenerator;
import com.kuajing.backend.assistant.rag.KnowledgeBaseService;
import com.kuajing.backend.assistant.rag.PlanDraftGenerator;
import com.kuajing.backend.assistant.rag.PlanIntentClassifier;
import com.kuajing.backend.assistant.rag.RagConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.ResponseEntity;

import java.util.Iterator;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 对应 api-type-alignment 能力的 OpenAPI 契约暴露需求。
 * 全上下文测试：加载真实数据源（本地 MySQL），与业务端点全局约定一致。
 * 厂商钥匙由统一注解钉为空值（fix-backend-test-env-coupling），否则本类的门控断言会随运行机器环境翻转。
 */
@NoVendorKeysSpringBootTest
class ApiDocsTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ApplicationContext applicationContext;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void apiDocsExposesAllRestPaths() throws Exception {
        ResponseEntity<String> res = rest.getForEntity("/v3/api-docs", String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        JsonNode paths = mapper.readTree(res.getBody()).path("paths");
        assertThat(paths.has("/api/health")).isTrue();
        assertThat(paths.has("/api/home/today")).isTrue();
        assertThat(paths.has("/api/home/check-in")).isTrue();

        // fix-backend-test-env-coupling Scenario 4：全仓库只在这一处验「门控真的关掉」，不给
        // 每个无钥匙类各抄一份。断言直连真实 Environment：开发机上导出了真 DASHSCOPE_API_KEY
        // 而上下文未钉空值时，这五个 bean 会被装配，断言则红——即「测试被环境翻转」的直接证据。
        // 写在既有用例内而不是新开一条，是为了守住本变更「用例总数不增不减」的验收口径。
        for (Class<?> gated : new Class<?>[] {
                KnowledgeBaseService.class, CaseLibraryService.class, PlanDraftGenerator.class,
                PlanIntentClassifier.class, ExperienceReplyGenerator.class }) {
            assertThat(applicationContext.getBeanNamesForType(gated))
                    .as("RagConfig 门控应关闭，%s 不应装配", gated.getSimpleName())
                    .isEmpty();
        }
        // 再钉门控配置类本身（fix-backend-test-env-coupling T7）：上面五行是逐类点名，将来
        // RagConfig 内新增任何 bean 都会静默逃出覆盖；而 @ConditionalOnExpression 关的是整个
        // 配置类，它不在容器里就等价于其内当前与将来的全部 bean 都不存在，一条断言永久覆盖。
        assertThat(applicationContext.getBeanNamesForType(RagConfig.class))
                .as("RagConfig 门控配置类本身不应注册进容器")
                .isEmpty();
    }

    @Test
    void nullableFieldsAreMarkedInSchemas() throws Exception {
        ResponseEntity<String> res = rest.getForEntity("/v3/api-docs", String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        JsonNode root = mapper.readTree(res.getBody());

        JsonNode todaySchema = resolve(root, responseSchema(root, "/api/home/today"));
        JsonNode goal = todaySchema.path("properties").path("goal");
        // null 语义可在属性本身或其引用的 schema 上（类型级 nullable 经 $ref 传递）
        assertThat(expressesNull(goal) || expressesNull(resolve(root, goal))).isTrue();

        JsonNode goalSchema = resolve(root, goal);
        assertThat(goalSchema.path("properties").has("title")).isTrue();
        assertThat(expressesNull(goalSchema.path("properties").path("anchor"))).isTrue();

        // 字段必 present：record 默认不生成 required，须 requiredMode 声明
        JsonNode required = todaySchema.path("required");
        assertThat(required.isArray()).isTrue();
        assertThat(required.toString()).contains("goal").contains("today");
    }

    /** null 语义判定：兼容 3.0 nullable=true、3.1 type 含 null、以及 allOf/anyOf/oneOf 包裹形态。 */
    private boolean expressesNull(JsonNode node) {
        if (node.path("nullable").asBoolean(false)) {
            return true;
        }
        JsonNode type = node.path("type");
        if (type.isTextual() && "null".equals(type.asText())) {
            return true;
        }
        if (type.isArray()) {
            for (JsonNode t : type) {
                if ("null".equals(t.asText())) {
                    return true;
                }
            }
        }
        for (String combinator : new String[]{"allOf", "anyOf", "oneOf"}) {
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

    /** 取某 GET 端点 200 响应首个 content 类型的 schema 节点（不猜测 media type 键名）。 */
    private JsonNode responseSchema(JsonNode root, String path) {
        JsonNode content = root.path("paths").path(path).path("get")
                .path("responses").path("200").path("content");
        Iterator<Map.Entry<String, JsonNode>> fields = content.fields();
        assertThat(fields.hasNext()).isTrue();
        return fields.next().getValue().path("schema");
    }

    /** $ref 节点（含 allOf/anyOf 单 ref 包裹）解析到 components.schemas 对应 schema；其余原样返回。 */
    private JsonNode resolve(JsonNode root, JsonNode node) {
        JsonNode refNode = node;
        if (!refNode.has("$ref")) {
            for (String combinator : new String[]{"allOf", "anyOf"}) {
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
        String name = ref.substring(ref.lastIndexOf('/') + 1);
        return root.path("components").path("schemas").path(name);
    }
}