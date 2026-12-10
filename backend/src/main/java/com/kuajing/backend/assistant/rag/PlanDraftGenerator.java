package com.kuajing.backend.assistant.rag;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

/**
 * 计划草案的检索 + 生成，对应 add-case-grounded-plan-flow design 第 2/3 节。
 * 检索配额硬保证：案例库 top3 + 事实库 top2，两库独立调用互不挤占（既有 reply 的事实 topK=4 不变）。
 * 案例检索为空返回 null（不交模型凭空写），由 PlanService 退内置简版计划；模型/检索异常向上抛由 PlanService 兜底。
 * 只依赖 VectorStore 接口，只读不写库。
 */
public class PlanDraftGenerator {

    /** 草案检索配额（design 第 2 节）：案例 top3、事实 top2。 */
    private static final int CASE_TOP_K = 3;
    private static final int FACT_TOP_K = 2;

    /**
     * system 指令：中文、只用案例与事实、体现最小动作·锚点·断了不算输、禁词与 streak 数字、≤120 字 3–4 句。
     * 与 ForbiddenOutputGuard 互为双保险（同 RagReplyGenerator 先例）。
     */
    private static final String SYSTEM_INSTRUCTION =
            "你是「归队」打卡助手的计划生成器。请遵守：用中文作答；只依据下面【参考案例】与【你的近况】里的内容制定计划，"
                    + "不编造、不臆测；计划要体现最小动作（15 秒能起步）、锚点（钉在每天必然发生的事之后）、"
                    + "「断了不算输，回来接着算」；篇幅控制在 3 到 4 句、不超过 120 字；"
                    + "禁止出现「漏」「连续」「坚持」「加油」「失败」「streak」这些词，"
                    + "也禁止任何连续天数或打卡火焰数字；不鸡汤、不催促、不羞辱用户。";

    private final VectorStore caseVectorStore;
    private final VectorStore factVectorStore;
    private final ChatModel chatModel;

    public PlanDraftGenerator(VectorStore caseVectorStore, VectorStore factVectorStore, ChatModel chatModel) {
        this.caseVectorStore = caseVectorStore;
        this.factVectorStore = factVectorStore;
        this.chatModel = chatModel;
    }

    /**
     * 案例接地生成计划草案。案例检索为空 → 返回 null；否则案例 + 近况 + 目标组装 prompt 调模型取全文。
     * 近况为空给占位（无 active 目标时草案仍可生成，见降级矩阵）；异常不在此吞。
     */
    public String generate(String goalText) {
        List<Document> cases = caseVectorStore.similaritySearch(
                SearchRequest.builder().query(goalText).topK(CASE_TOP_K).build());
        if (cases == null || cases.isEmpty()) {
            return null;
        }
        List<Document> facts = factVectorStore.similaritySearch(
                SearchRequest.builder().query(goalText).topK(FACT_TOP_K).build());
        List<Message> messages = List.of(
                new SystemMessage(SYSTEM_INSTRUCTION),
                new UserMessage(userContent(goalText, cases, facts)));
        ChatResponse response = chatModel.call(new Prompt(messages));
        return response.getResult().getOutput().getText();
    }

    private String userContent(String goalText, List<Document> cases, List<Document> facts) {
        String caseText = cases.stream().map(Document::getText).collect(Collectors.joining("\n"));
        String factText = facts == null || facts.isEmpty() ? "（无）"
                : facts.stream().map(Document::getText).collect(Collectors.joining("\n"));
        return "【参考案例】\n" + caseText
                + "\n【你的近况】\n" + factText
                + "\n【用户目标】\n" + goalText;
    }
}