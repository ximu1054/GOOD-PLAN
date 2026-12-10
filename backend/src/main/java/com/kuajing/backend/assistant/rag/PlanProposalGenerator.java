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
 * 计划提案的检索 + 生成（add-case-grounded-plan-flow design 第 4 节）：第二次模型调用，把确认后的计划转结构化字段。
 * 案例 top3 检索接地；返回模型原文（JSON 解析与校验在 PlanService，失败退确定性映射）。
 * 案例检索为空返回 null（不交模型凭空写）；异常向上抛由 PlanService 兜底。只读不写库。
 */
public class PlanProposalGenerator {

    /** 提案案例检索配额与草案一致（design 第 2 节）。 */
    private static final int CASE_TOP_K = 3;

    /** system 指令：只输出 JSON 四字段、≤255 字、只依据案例与已确认计划、禁词（与护栏互为双保险）。 */
    private static final String SYSTEM_INSTRUCTION =
            "你是「归队」打卡助手的计划提案转换器。把用户确认的计划转换成 JSON 对象，恰好四个字段："
                    + "title（目标名，非空）、description（计划描述）、miniAction（15 秒能起步的最小动作，可为 null）、"
                    + "anchor（每天必然发生的锚点动作，可为 null）。每个字段不超过 255 字；"
                    + "内容只依据下面【参考案例】与【已确认计划】，不编造、不臆测；"
                    + "只输出 JSON 对象本身，不要输出任何其他文字或代码块标记；"
                    + "禁止出现「漏」「连续」「坚持」「加油」「失败」「streak」这些词，也禁止任何连续天数数字。";

    private final VectorStore caseVectorStore;
    private final ChatModel chatModel;

    public PlanProposalGenerator(VectorStore caseVectorStore, ChatModel chatModel) {
        this.caseVectorStore = caseVectorStore;
        this.chatModel = chatModel;
    }

    /** 案例接地生成提案 JSON 原文；案例检索为空 → null；异常不在此吞。 */
    public String generate(String goalText, String planText) {
        List<Document> cases = caseVectorStore.similaritySearch(
                SearchRequest.builder().query(goalText).topK(CASE_TOP_K).build());
        if (cases == null || cases.isEmpty()) {
            return null;
        }
        String caseText = cases.stream().map(Document::getText).collect(Collectors.joining("\n"));
        List<Message> messages = List.of(
                new SystemMessage(SYSTEM_INSTRUCTION),
                new UserMessage("【参考案例】\n" + caseText
                        + "\n【用户目标】\n" + goalText
                        + "\n【已确认计划】\n" + planText));
        ChatResponse response = chatModel.call(new Prompt(messages));
        return response.getResult().getOutput().getText();
    }
}