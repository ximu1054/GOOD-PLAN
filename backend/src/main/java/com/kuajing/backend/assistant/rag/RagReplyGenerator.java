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

import com.kuajing.backend.assistant.AssistantAskRequest;

/**
 * 检索 + 生成，对应 specs/ai-planning-chat「检索接地」。
 * 本轮提问做 topK 相似度检索 → 检索到的事实 + 裁剪后历史 + 提问组装进 prompt → 对话模型 .call() 取全文（非流式，控制器与前端零改动）。
 * 历史由 AssistantService.ask() 上游 trim() 已裁剪（最后 10 条 / 单条 ≤500 字），本类不重复裁剪（DRY，不新写一套）。
 * 检索为空返回 null，由 compose 短路到 A6 兜底（不凭空生成）；模型 / 检索异常向上抛，由 compose catch 后退回模板（不在本层吞）。
 * 只依赖 VectorStore 接口，换独立向量库时本类一行不改（见 ADR-0004 / design 第 3 节）。
 */
public class RagReplyGenerator {

    /**
     * system 指令：中文作答、只用事实不编造、2 到 3 句且 ≤80 字、语气温和体现「断了不算输」、
     * 禁止出现禁词与连续天数 / streak 数字、不鸡汤 / 催促 / 羞辱。与 ForbiddenOutputGuard 的输出护栏互为双保险（design 第 5/6 节）。
     */
    private static final String SYSTEM_INSTRUCTION =
            "你是「归队」打卡助手的回答生成器。请遵守：用中文作答；只依据下面【已知事实】里的内容回答，"
                    + "事实里没有的信息不编造、不臆测；篇幅控制在 2 到 3 句、不超过 80 字；语气平实温和，"
                    + "体现「断了不算输，回来接着算」；禁止出现「漏」「连续」「坚持」「加油」「失败」「streak」这些词，"
                    + "也禁止任何连续天数或打卡火焰数字；不鸡汤、不催促、不羞辱用户。";

    private final VectorStore vectorStore;
    private final ChatModel chatModel;
    private final int topK;

    public RagReplyGenerator(VectorStore vectorStore, ChatModel chatModel, int topK) {
        this.vectorStore = vectorStore;
        this.chatModel = chatModel;
        this.topK = topK;
    }

    /**
     * 检索接地生成。检索为空 → 返回 null（compose 据此走 A6）；否则组装 system+user prompt 调模型取全文。
     * 检索 / 模型异常不在此吞，向上抛由 compose 兜底。
     */
    public String generate(String message, List<AssistantAskRequest.AssistantTurn> history) {
        List<Document> facts = vectorStore.similaritySearch(
                SearchRequest.builder().query(message).topK(topK).build());
        if (facts == null || facts.isEmpty()) {
            return null;
        }
        List<Message> messages = List.of(
                new SystemMessage(SYSTEM_INSTRUCTION),
                new UserMessage(userContent(message, facts, history)));
        ChatResponse response = chatModel.call(new Prompt(messages));
        return response.getResult().getOutput().getText();
    }

    private String userContent(String message, List<Document> facts,
            List<AssistantAskRequest.AssistantTurn> history) {
        String factText = facts.stream().map(Document::getText).collect(Collectors.joining("\n"));
        return "【已知事实】\n" + factText
                + "\n【对话历史】\n" + historyText(history)
                + "\n【本次提问】\n" + message;
    }

    /** 历史已由上游 trim() 裁剪，此处只做格式化；空历史给占位，避免 prompt 出现空段。 */
    private String historyText(List<AssistantAskRequest.AssistantTurn> history) {
        if (history == null || history.isEmpty()) {
            return "（无）";
        }
        return history.stream()
                .map(turn -> turn.role() + "：" + turn.text())
                .collect(Collectors.joining("\n"));
    }
}
