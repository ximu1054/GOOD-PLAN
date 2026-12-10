package com.kuajing.backend.assistant.rag;

import java.util.List;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * 计划意图分类器（add-plan-intent-offer design 第 1 节）：独立小调用，只答「是 / 否」。
 * 与回复生成链路解耦（被否方案：一次调用同时返回意图+回复会动护栏链路）。
 * 异常向上抛，由 AssistantService catch 按「否」处理走原回复管线（降级不阻断）。
 */
public class PlanIntentClassifier {

    /** system 指令：二选一判断，不展开回答。 */
    private static final String SYSTEM_INSTRUCTION =
            "你是「归队」打卡助手的意图判断器。判断用户这句话是不是想为某个目标制定或安排一份可执行计划"
                    + "（含\"制定计划\"\"帮我安排\"\"想养成…习惯\"这类说法）。只回答一个字：是 或 否。";

    private final ChatModel chatModel;

    public PlanIntentClassifier(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    /** 模型答「是」（含「是。」等前缀形态）即为计划意图；其余一律 false。 */
    public boolean isPlanIntent(String message) {
        List<Message> messages = List.of(
                new SystemMessage(SYSTEM_INSTRUCTION),
                new UserMessage(message));
        ChatResponse response = chatModel.call(new Prompt(messages));
        String answer = response.getResult().getOutput().getText();
        return answer != null && answer.trim().startsWith("是");
    }
}