package com.kuajing.backend.assistant.rag;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 模型输出护栏，对应 specs/ai-planning-chat「输出护栏」与基线 1.10 展示禁令。
 * 只作用于 RAG 生成文本：命中禁词或连续天数/streak 类数字即判违规，compose 据此退回模板。
 * 禁词集为单一来源，AssistantServiceTest 的措辞审计与本护栏共用（第三次出现同语义才抽象，DRY）。
 */
public class ForbiddenOutputGuard {

    /** 对外文案禁词（大小写无关）；与助手措辞审计共用同一处常量，不重复定义。 */
    public static final List<String> FORBIDDEN_WORDS =
            List.of("漏", "连续", "坚持", "加油", "失败", "streak");

    /**
     * streak 类连续天数数字：如「连着 5」「12 天不间断」「🔥 7」「7 🔥」。
     * 这类连续计数是基线 1.10 明令回避的展示口径，即便不含禁词也判违规。
     */
    private static final Pattern STREAK_NUMBER = Pattern.compile(
            "(?:不间断|接连|连着)\\s*\\d+|\\d+\\s*天\\s*(?:不间断|接连|连着)|🔥\\s*\\d+|\\d+\\s*🔥");

    /** 模型输出是否可对外展示：非空、不含禁词、不含连续天数/streak 类数字则为干净。 */
    public boolean isClean(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (FORBIDDEN_WORDS.stream().anyMatch(lower::contains)) {
            return false;
        }
        return !STREAK_NUMBER.matcher(text).find();
    }
}
