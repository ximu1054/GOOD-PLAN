package com.kuajing.backend.assistant.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.client.RestClient;

import com.kuajing.backend.goal.GoalService;
import com.kuajing.backend.rejoin.RejoinService;
import com.kuajing.backend.review.ReviewService;
import com.kuajing.backend.stats.ProgressService;
import com.kuajing.backend.stats.StatsService;

/**
 * RagConfig 门控测试：用 ApplicationContextRunner 轻量验证「有密钥→bean 存在；无密钥→bean 不存在」。
 * mock EmbeddingModel/ChatModel/5 只读服务，离线、零 token；vector-file 指向 target 下路径，构造不触发写。
 * 判据是环境变量 DASHSCOPE_API_KEY（占位 spring.ai.dashscope.api-key 恒非空，不能作判据，见 design 2.2）。
 */
class RagConfigTest {

    /**
     * 无钥匙用例必须自己把钥匙钉成空值（fix-backend-test-env-coupling T2）：
     * runner 默认带 StandardEnvironment（含系统环境变量），不覆盖则开发机上设了真钥匙
     * 就会把 RagConfig 门控打开，这三条用例测的就不再是「无钥匙」分支。
     *
     * <p>钉哪几把的判据只有一条，且不按厂商分档：<b>该属性在本 runner 内有无绑定点</b>。
     * 本 runner 不加载 {@code application.yml}，因此只有以环境变量名本身为键的
     * {@code DASHSCOPE_API_KEY} 有绑定点——即 {@code RagConfig.java:29} 的门控表达式
     * {@code !'${DASHSCOPE_API_KEY:}'.isEmpty()}。而 {@code BOCHA_API_KEY} →
     * {@code bocha.search.key}（{@code application.yml:67}）与 {@code AMAP_API_KEY} →
     * {@code amap.weather.key}（{@code application.yml:61}）这两条映射都写在 yml 里，
     * 本 runner 内无人读取：下面 {@code bochaKeyComesFromEnvironmentOnly} 用例正是另外用
     * {@code YamlPropertySourceLoader} 去读 yml 才拿到那条映射的，恰好反证 runner 里没有它。
     * 按 YAGNI，不留无人读取的配置项（全上下文类的钥匙封堵在
     * {@code NoVendorKeysSpringBootTest} 里，那边四件属性各有绑定点，判据不同）。
     */
    private static final String[] NO_VENDOR_KEYS = {"DASHSCOPE_API_KEY="};

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(RagConfig.class, MockBeans.class)
            .withPropertyValues(
                    "assistant.rag.vector-file=target/test-rag/vector-store.json",
                    "assistant.rag.case-vector-file=target/test-rag/case-store.json",
                    "assistant.rag.top-k=4");

    @Test
    void beansExistWhenDashScopeKeyIsSet() {
        runner.withPropertyValues("DASHSCOPE_API_KEY=test-key-not-real").run(context -> {
            assertThat(context.getBeansOfType(KnowledgeBaseService.class)).hasSize(1);
            assertThat(context.getBeansOfType(RagReplyGenerator.class)).hasSize(1);
        });
    }

    @Test
    void beansAbsentWhenDashScopeKeyIsNotSet() {
        runner.withPropertyValues(NO_VENDOR_KEYS).run(context -> {
            assertThat(context.getBeansOfType(VectorStore.class)).isEmpty();
            assertThat(context.getBeansOfType(KnowledgeBaseService.class)).isEmpty();
            assertThat(context.getBeansOfType(RagReplyGenerator.class)).isEmpty();
        });
    }

    // ---------- 案例向量库（add-case-grounded-plan-flow T2：独立案例库 bean + 同一门控） ----------

    @Test
    void caseBeansExistWhenDashScopeKeyIsSet() {
        runner.withPropertyValues("DASHSCOPE_API_KEY=test-key-not-real").run(context -> {
            // 事实库 + 案例库两库分离，检索配额互不挤占
            assertThat(context.getBeansOfType(VectorStore.class)).hasSize(2);
            assertThat(context).hasBean("caseVectorStore");
            assertThat(context.getBeansOfType(CaseLibraryService.class)).hasSize(1);
            assertThat(context.getBeansOfType(PlanDraftGenerator.class)).hasSize(1);
            assertThat(context.getBeansOfType(PlanProposalGenerator.class)).hasSize(1);
            assertThat(context.getBeansOfType(PlanIntentClassifier.class)).hasSize(1);
        });
    }

    @Test
    void caseBeansAbsentWhenDashScopeKeyIsNotSet() {
        runner.withPropertyValues(NO_VENDOR_KEYS).run(context -> {
            assertThat(context.containsBean("caseVectorStore")).isFalse();
            assertThat(context.getBeansOfType(CaseLibraryService.class)).isEmpty();
            assertThat(context.getBeansOfType(PlanDraftGenerator.class)).isEmpty();
            assertThat(context.getBeansOfType(PlanProposalGenerator.class)).isEmpty();
            assertThat(context.getBeansOfType(PlanIntentClassifier.class)).isEmpty();
        });
    }

    @Test
    void caseVectorFileDefaultsToDataDir() throws Exception {
        // 持久化路径默认绑定 ./data/assistant-case-store.json（data/ 已 gitignore，不入库不进 git）
        PropertySource<?> source = new YamlPropertySourceLoader()
                .load("application.yml", new ClassPathResource("application.yml")).get(0);
        assertThat(source.getProperty("assistant.rag.case-vector-file"))
                .isEqualTo("${ASSISTANT_CASE_VECTOR_FILE:./data/assistant-case-store.json}");
    }

    // ---------- 经验搜索分支（add-assistant-experience-search T6：同一密钥门控） ----------

    @Test
    void experienceBeansExistWhenDashScopeKeyIsSet() {
        runner.withPropertyValues("DASHSCOPE_API_KEY=test-key-not-real").run(context -> {
            assertThat(context.getBeansOfType(ExperienceIntentClassifier.class)).hasSize(1);
            assertThat(context.getBeansOfType(ExperienceReplyGenerator.class)).hasSize(1);
        });
    }

    @Test
    void experienceBeansAbsentWhenDashScopeKeyIsNotSet() {
        runner.withPropertyValues(NO_VENDOR_KEYS).run(context -> {
            assertThat(context.getBeansOfType(ExperienceIntentClassifier.class)).isEmpty();
            assertThat(context.getBeansOfType(ExperienceReplyGenerator.class)).isEmpty();
        });
    }

    @Test
    void bochaKeyComesFromEnvironmentOnly() throws Exception {
        // 博查钥匙只从环境变量 BOCHA_API_KEY 来，占位空串即未配置（真钥匙绝不入仓库）
        PropertySource<?> source = new YamlPropertySourceLoader()
                .load("application.yml", new ClassPathResource("application.yml")).get(0);
        assertThat(source.getProperty("bocha.search.key")).isEqualTo("${BOCHA_API_KEY:}");
    }

    /** 提供 RagConfig 所需的 mock 协作者，避免依赖真实 DashScope 自动配置与数据库。 */
    @Configuration
    static class MockBeans {
        @Bean
        public EmbeddingModel embeddingModel() {
            return mock(EmbeddingModel.class);
        }

        @Bean
        public RestClient.Builder restClientBuilder() {
            return RestClient.builder();
        }

        @Bean
        public ChatModel chatModel() {
            return mock(ChatModel.class);
        }

        @Bean
        public GoalService goalService() {
            return mock(GoalService.class);
        }

        @Bean
        public StatsService statsService() {
            return mock(StatsService.class);
        }

        @Bean
        public ProgressService progressService() {
            return mock(ProgressService.class);
        }

        @Bean
        public ReviewService reviewService() {
            return mock(ReviewService.class);
        }

        @Bean
        public RejoinService rejoinService() {
            return mock(RejoinService.class);
        }
    }
}
