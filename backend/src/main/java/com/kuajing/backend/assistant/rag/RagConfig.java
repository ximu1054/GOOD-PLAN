package com.kuajing.backend.assistant.rag;

import java.io.File;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import com.kuajing.backend.goal.GoalService;
import com.kuajing.backend.rejoin.RejoinService;
import com.kuajing.backend.review.ReviewService;
import com.kuajing.backend.stats.ProgressService;
import com.kuajing.backend.stats.StatsService;

/**
 * RAG bean 装配与门控，对应 design 第 2.2/3 节。
 * 仅当环境变量 DASHSCOPE_API_KEY 非空时整体装配：无密钥则本配置不生效，
 * VectorStore / KnowledgeBaseService / RagReplyGenerator 三个 bean 均不存在，
 * AssistantService 的 @Nullable 注入拿到 null → ragEnabled=false → 全程走既有模板回复（零 token、零外部调用）。
 * 判据用环境变量而非 spring.ai.dashscope.api-key，因后者占位默认值恒非空（见 design 2.2）。
 */
@Configuration
@ConditionalOnExpression("!'${DASHSCOPE_API_KEY:}'.isEmpty()")
public class RagConfig {

    @Bean
    public SimpleVectorStore vectorStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel).build();
    }

    /** 独立案例向量库（add-case-grounded-plan-flow）：与事实库分离，检索配额互不挤占；同一密钥门控。 */
    @Bean
    public SimpleVectorStore caseVectorStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel).build();
    }

    @Bean
    public CaseLibraryService caseLibraryService(@Qualifier("caseVectorStore") SimpleVectorStore caseVectorStore,
            @Value("${assistant.rag.case-vector-file}") String caseVectorFile) {
        return new CaseLibraryService(caseVectorStore, new File(caseVectorFile));
    }

    @Bean
    public KnowledgeBaseService knowledgeBaseService(@Qualifier("vectorStore") SimpleVectorStore vectorStore, GoalService goalService,
            StatsService statsService, ProgressService progressService, ReviewService reviewService,
            RejoinService rejoinService, @Value("${assistant.rag.vector-file}") String vectorFile) {
        return new KnowledgeBaseService(vectorStore, goalService, statsService, progressService,
                reviewService, rejoinService, new File(vectorFile));
    }

    @Bean
    public RagReplyGenerator ragReplyGenerator(@Qualifier("vectorStore") SimpleVectorStore vectorStore, ChatModel chatModel,
            @Value("${assistant.rag.top-k}") int topK) {
        return new RagReplyGenerator(vectorStore, chatModel, topK);
    }

    /** 计划草案生成器：案例库 top3 + 事实库 top2，两库独立（add-case-grounded-plan-flow design 第 2 节）。 */
    @Bean
    public PlanDraftGenerator planDraftGenerator(@Qualifier("caseVectorStore") SimpleVectorStore caseVectorStore,
            @Qualifier("vectorStore") SimpleVectorStore vectorStore, ChatModel chatModel) {
        return new PlanDraftGenerator(caseVectorStore, vectorStore, chatModel);
    }

    /** 计划提案生成器：案例库 top3 接地，把确认后的计划转结构化字段（design 第 4 节）。 */
    @Bean
    public PlanProposalGenerator planProposalGenerator(@Qualifier("caseVectorStore") SimpleVectorStore caseVectorStore,
            ChatModel chatModel) {
        return new PlanProposalGenerator(caseVectorStore, chatModel);
    }

    /** 计划意图分类器（add-plan-intent-offer）：独立小调用只答是/否，同一密钥门控。 */
    @Bean
    public PlanIntentClassifier planIntentClassifier(ChatModel chatModel) {
        return new PlanIntentClassifier(chatModel);
    }

    /** 经验意图分类器（add-assistant-experience-search）：独立小调用只答是/否，同一密钥门控。 */
    @Bean
    public ExperienceIntentClassifier experienceIntentClassifier(ChatModel chatModel) {
        return new ExperienceIntentClassifier(chatModel);
    }

    /**
     * 经验回复生成器（add-assistant-experience-search）：博查搜索 + 模型浓缩。
     * 与上同一个 DASHSCOPE 门控；博查钥匙单独取 BOCHA_API_KEY，缺它则空串→零出网退书架。
     */
    @Bean
    public ExperienceReplyGenerator experienceReplyGenerator(RestClient.Builder restClientBuilder,
            @Value("${bocha.search.key:}") String bochaApiKey, ChatModel chatModel) {
        return new ExperienceReplyGenerator(restClientBuilder, bochaApiKey, chatModel);
    }
}
