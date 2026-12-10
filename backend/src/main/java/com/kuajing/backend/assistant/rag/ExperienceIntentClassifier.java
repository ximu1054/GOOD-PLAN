package com.kuajing.backend.assistant.rag;

import java.util.List;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * 经验意图分类器（add-assistant-experience-search design 第 4 节）：独立模型小调用，只答「是 / 否」。
 * 与计划意图、回复生成链路解耦（镜像 PlanIntentClassifier 先例）。
 * 异常向上抛，由 AssistantService catch 按「否」处理走原回复管线（降级不阻断）。
 */
public class ExperienceIntentClassifier {

    /** system 指令：二选一判断，不展开回答。 */
    private static final String SYSTEM_INSTRUCTION =
            "你是「归队」打卡助手的意图判断器。判断用户这句话是不是想看别人在复盘、打卡、自律方面的经验"
                    + "（含\"别人怎么做\"\"有没有经验帖\"\"大家的经验\"这类说法），而不是要为自己制定计划。只回答一个字：是 或 否。";

    private final ChatModel chatModel;

    public ExperienceIntentClassifier(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    /** 模型答「是」（含「是。」等前缀形态）即为经验意图；其余一律 false。 */
    public boolean isExperienceIntent(String message) {
        List<Message> messages = List.of(
                new SystemMessage(SYSTEM_INSTRUCTION),
                new UserMessage(message));
        ChatResponse response = chatModel.call(new Prompt(messages));
        String answer = response.getResult().getOutput().getText();
        return answer != null && answer.trim().startsWith("是");
    }
}
