package com.kuajing.backend.assistant;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.kuajing.backend.assistant.rag.ExperienceIntentClassifier;
import com.kuajing.backend.assistant.rag.ExperienceReplyGenerator;
import com.kuajing.backend.assistant.rag.ForbiddenOutputGuard;
import com.kuajing.backend.assistant.rag.KnowledgeBaseService;
import com.kuajing.backend.assistant.rag.PlanIntentClassifier;
import com.kuajing.backend.assistant.rag.RagReplyGenerator;
import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

/**
 * 助手回复生成，对应 specs/ai-planning-chat：只读，取当前目标与近 7 天打卡事实套固定模板，不写库、不接外部模型。
 * 规则为包内私有方法的固定模板（沿用 ReviewService / GoalService.checkup 先例），不建规则抽象。
 * 措辞受基线 1.10 / visual-theme 展示禁令约束：不出现漏卡计数、连续天数、责备或催促措辞。
 */
@Service
public class AssistantService {

    private static final String USER_ID = "dev-user";
    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);
    private static final String STATUS_ACTIVE = "active";
    private static final String STATUS_DONE = "done";
    private static final int WINDOW_DAYS = 7;
    private static final int MAX_HISTORY_TURNS = 10;
    private static final int MAX_TEXT_CHARS = 500;
    /** A6 的结尾句 == A5 的触发条件，两条规则靠它串成多轮闭环。 */
    private static final String ASK_MORE = "你每天大概能留出多少时间？";

    private static final List<String> TIRED_WORDS = List.of(
            "不想", "放弃", "算了", "太累", "累了", "没时间", "没空", "忙");
    private static final List<String> PROGRESS_WORDS = List.of(
            "进度", "完成率", "做得怎么样", "表现", "多少天", "这周");
    private static final List<String> BREAKDOWN_WORDS = List.of(
            "怎么开始", "太大", "拆", "从哪", "计划", "安排", "做不到", "太多");

    /** 计划意图说法清单（add-plan-intent-offer，窄口径不碰 A4 拆解词表）：无钥匙时的识别降级路。 */
    private static final List<String> PLAN_INTENT_WORDS = List.of(
            "制定计划", "做个计划", "做一份计划", "帮我制定", "帮我计划", "帮我安排", "想养成", "出个计划");
    /** 主动询问固定问话（过展示禁令）；offer 回复＝本句 chunk + offerEnd。 */
    private static final String OFFER_TEXT = "看起来你想定个计划，要我帮你做一份吗？";

    /** 经验意图说法清单（add-assistant-experience-search，窄口径不碰 A4 拆解词表）：无 DASHSCOPE 时的识别降级路。 */
    private static final List<String> EXPERIENCE_WORDS = List.of(
            "复盘经验", "打卡经验", "自律经验", "经验帖", "别人怎么", "大家的经验", "有没有经验");
    /** 内置精选经验书架（design 第 7 节定死文案）：无钥匙 / 搜索失败 / 护栏拦截时的备胎，不声称搜过网。 */
    private static final String SHELF_REVIEW =
            "有人每周只写三行：这周做成了什么、卡在哪、下周试什么。你可以借这个格式，周末花两分钟写一遍。";
    private static final String SHELF_CHECK_IN =
            "有人把打卡绑在每天必做的动作后面：刷完牙就背五个词。不靠记性，靠顺序。";
    private static final String SHELF_DEFAULT =
            "有人把目标砍到 15 秒能做完：先翻开书就算数。状态差的日子，做最小版也算完成。";

    private final GoalRepository goalRepository;
    private final CheckInRepository checkInRepository;
    /** RAG 协作者：无密钥时对应 bean 不创建，经可选注入为 null → ragEnabled=false，compose 走既有模板。 */
    private final KnowledgeBaseService knowledgeBase;
    private final RagReplyGenerator rag;
    /** 计划意图分类器：无密钥时 bean 不创建→null→退说法清单识别。 */
    private final PlanIntentClassifier intentClassifier;
    /** 经验意图分类器（add-assistant-experience-search）：无 DASHSCOPE 时→null→退经验说法清单。 */
    private final ExperienceIntentClassifier experienceClassifier;
    /** 经验回复生成器（博查搜索 + 浓缩）：缺任一钥匙时不可用→退内置书架。 */
    private final ExperienceReplyGenerator experienceReply;
    private final ForbiddenOutputGuard guard = new ForbiddenOutputGuard();
    private final boolean ragEnabled;

    public AssistantService(GoalRepository goalRepository, CheckInRepository checkInRepository,
            @Nullable KnowledgeBaseService knowledgeBase, @Nullable RagReplyGenerator rag,
            @Nullable PlanIntentClassifier intentClassifier,
            @Nullable ExperienceIntentClassifier experienceClassifier,
            @Nullable ExperienceReplyGenerator experienceReply) {
        this.goalRepository = goalRepository;
        this.checkInRepository = checkInRepository;
        this.knowledgeBase = knowledgeBase;
        this.rag = rag;
        this.intentClassifier = intentClassifier;
        this.experienceClassifier = experienceClassifier;
        this.experienceReply = experienceReply;
        this.ragEnabled = knowledgeBase != null && rag != null;
    }

    public List<AssistantFrame> ask(AssistantAskRequest request) {
        return ask(LocalDate.now(), request);
    }

    /** 包内重载供单测固定"今天"，与 ReviewService.weekly(today, weeks) 同法。 */
    List<AssistantFrame> ask(LocalDate today, AssistantAskRequest request) {
        String message = normalizeMessage(request.message());
        List<AssistantAskRequest.AssistantTurn> history = trim(request.history());
        // 意图询问先于 A1：无 active 目标时计划流程仍可用（草案照常、willArchive=null）
        if (!Boolean.TRUE.equals(request.skipPlanIntent()) && isPlanIntent(message)) {
            return List.of(AssistantFrame.chunk(OFFER_TEXT), AssistantFrame.offerEnd());
        }
        // 经验意图先于 A1 与既有回复管线：无 active 目标问经验仍得经验回复（优先级：计划 > 经验 > A1）
        if (isExperienceIntent(message)) {
            return split(experienceReplyOrShelf(message));
        }
        return split(compose(today, message, history));
    }

    /** 经验意图：有分类器调模型（异常按否＋warn 脱敏）；无分类器（未配 DASHSCOPE）命中经验说法清单。 */
    private boolean isExperienceIntent(String message) {
        if (experienceClassifier != null) {
            try {
                return experienceClassifier.isExperienceIntent(message);
            } catch (RuntimeException e) {
                log.warn("经验意图识别降级（分类器异常）：{} {}", e.getClass().getSimpleName(), redactSecrets(e.getMessage()));
                return false;
            }
        }
        return hits(message, EXPERIENCE_WORDS);
    }

    /**
     * 经验回复分支（design 第 4 节门控矩阵）：双钥匙齐备时搜索 + 浓缩，
     * 无生成器 / 搜索无结果 / 异常 / 护栏拦截均退内置书架（不声称搜过网）。
     */
    private String experienceReplyOrShelf(String message) {
        if (experienceReply == null) {
            return experienceShelf(message);
        }
        try {
            String answer = experienceReply.generate(message);
            if (answer == null) {
                log.warn("经验回复降级（搜索无结果）");
                return experienceShelf(message);
            }
            if (guard.isClean(answer)) {
                return answer;
            }
            log.warn("经验回复降级（护栏拦截）");
        } catch (RuntimeException e) {
            log.warn("经验回复降级（搜索/浓缩异常）：{} {}", e.getClass().getSimpleName(), redactSecrets(e.getMessage()));
        }
        return experienceShelf(message);
    }

    /** 书架分派（命中第一条即停）：含「复盘」取复盘条，否则含「打卡」取打卡条，其余默认条。 */
    private static String experienceShelf(String message) {
        if (message.contains("复盘")) {
            return SHELF_REVIEW;
        }
        if (message.contains("打卡")) {
            return SHELF_CHECK_IN;
        }
        return SHELF_DEFAULT;
    }

    /** 有分类器调模型（异常按否＋warn 脱敏）；无分类器命中说法清单。 */
    private boolean isPlanIntent(String message) {
        if (intentClassifier != null) {
            try {
                return intentClassifier.isPlanIntent(message);
            } catch (RuntimeException e) {
                log.warn("计划意图识别降级（分类器异常）：{} {}", e.getClass().getSimpleName(), redactSecrets(e.getMessage()));
                return false;
            }
        }
        return hits(message, PLAN_INTENT_WORDS);
    }

    private String normalizeMessage(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "提问内容不能为空");
        }
        return truncate(raw.trim());
    }

    /** 裁剪顺序按 spec：忽略非法条目 → 只留最后 10 条 → 单条截断 500 字符。 */
    private List<AssistantAskRequest.AssistantTurn> trim(List<AssistantAskRequest.AssistantTurn> raw) {
        List<AssistantAskRequest.AssistantTurn> kept = new ArrayList<>();
        if (raw != null) {
            for (AssistantAskRequest.AssistantTurn turn : raw) {
                if (turn == null || turn.text() == null || turn.text().isBlank()) {
                    continue;
                }
                if (!"user".equals(turn.role()) && !"assistant".equals(turn.role())) {
                    continue;
                }
                kept.add(turn);
            }
        }
        if (kept.size() > MAX_HISTORY_TURNS) {
            kept = new ArrayList<>(kept.subList(kept.size() - MAX_HISTORY_TURNS, kept.size()));
        }
        List<AssistantAskRequest.AssistantTurn> normalized = new ArrayList<>(kept.size());
        for (AssistantAskRequest.AssistantTurn turn : kept) {
            normalized.add(new AssistantAskRequest.AssistantTurn(turn.role(), truncate(turn.text())));
        }
        return normalized;
    }

    /**
     * A1 短路 → RAG 接地（启用时）→ A2..A6 模板分派兜底。design 第 6 节降级矩阵：
     * 无 active 目标 → A1（不进 RAG）；无密钥（ragEnabled=false）→ 模板分派；检索为空（generate 返 null）→ A6 兜底；
     * 生成文本过护栏 → 返回模型文本（交给既有 split 分帧）；护栏拦截 / 出网 / 模型 / 检索 / embedding 异常 → 模板分派（异常不外泄）。
     * 模板方法体 tired/progress/breakdown/sized/fallback 一行未改，仅把 A2..A6 分派抽成 templateReply 供三处兜底复用（DRY 第 3 次出现）。
     */
    private String compose(LocalDate today, String message, List<AssistantAskRequest.AssistantTurn> history) {
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER_ID, STATUS_ACTIVE)
                .orElse(null);
        if (goal == null) {
            return "现在还没有进行中的目标。先去目标页创建一个，我再帮你把它拆成 15 秒能做完的动作。";
        }
        if (ragEnabled) {
            try {
                knowledgeBase.ensureFresh();
                String answer = rag.generate(message, history);
                if (answer == null) {
                    log.warn("助手 RAG 降级（检索为空）");
                    return fallback(goal);
                }
                if (guard.isClean(answer)) {
                    return answer;
                }
                log.warn("助手 RAG 降级（护栏拦截）");
                return templateReply(today, message, history, goal);
            } catch (RuntimeException e) {
                // 出网 / 模型 / 检索 / embedding 失败：不外泄堆栈，降级走模板分派；T16 记分支+异常类名/消息便于真机定位（不记堆栈/密钥）
                log.warn("助手 RAG 降级（生成/检索异常）：{} {}", e.getClass().getSimpleName(), redactSecrets(e.getMessage()));
                return templateReply(today, message, history, goal);
            }
        }
        return templateReply(today, message, history, goal);
    }

    /**
     * 日志脱敏：异常消息可能回声 Authorization 头（含密钥），sk- 令牌与 Bearer 令牌一律打码（密钥绝不入日志）。
     * Bearer 用 `\S+` 吃满整个非空白 token：实钥匙常为 Base64 / JWT 形态（含 `+ / =`），
     * 字符类写窄会在首个特殊符前停下、日志里留下明文尾段。
     */
    private static String redactSecrets(String message) {
        if (message == null) {
            return "";
        }
        return message.replaceAll("sk-[A-Za-z0-9._-]+", "sk-***")
                .replaceAll("Bearer\\s+\\S+", "Bearer ***");
    }

    /** 既有 A2 → A6 关键词分派，命中第一条即停；原样从旧 compose 抽出，模板方法体未改。 */
    private String templateReply(LocalDate today, String message,
            List<AssistantAskRequest.AssistantTurn> history, Goal goal) {
        if (hits(message, TIRED_WORDS)) {
            return tired(goal);
        }
        if (hits(message, PROGRESS_WORDS)) {
            return progress(today, goal);
        }
        if (hits(message, BREAKDOWN_WORDS)) {
            return breakdown(goal);
        }
        if (continuesPrevious(history)) {
            return sized(goal, message);
        }
        return fallback(goal);
    }

    private String tired(Goal goal) {
        if (hasText(goal.getMiniAction())) {
            return "今天状态不好就用最小动作顶着：" + quoted(goal.getMiniAction())
                    + "。这个目标断了不算输，回来接着算。";
        }
        return "先去目标页给" + quoted(goal.getTitle()) + "填一个 15 秒能完成的最小动作，状态差的日子用它顶着。"
                + "断了不算输，回来接着算。";
    }

    /**
     * 近 7 天事实。分母 = min(7, 今天 − 目标创建日 + 1)（起点即今天时至少为 1，避免除零式空句），
     * 分子 = 近 7 天窗口内 done 的去重日期数（降级计入）。措辞避开「完成率」，不与 baseline 1.3 周/月口径重定义。
     */
    private String progress(LocalDate today, Goal goal) {
        LocalDate windowStart = today.minusDays(WINDOW_DAYS - 1L);
        int dueDays = (int) Math.min(WINDOW_DAYS,
                ChronoUnit.DAYS.between(goal.getCreatedAt().toLocalDate(), today) + 1);
        if (dueDays < 1) {
            dueDays = 1;
        }
        Set<LocalDate> checkedDates = new HashSet<>();
        for (CheckIn record : checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                goal.getId(), windowStart, today, STATUS_DONE)) {
            checkedDates.add(record.getActualDate());
        }
        return goal.getTitle() + "近 " + dueDays + " 天打卡 " + checkedDates.size() + " / " + dueDays + " 天。"
                + "想调一调的话，把每天那一下再降一档，比多加天数更管用。";
    }

    private String breakdown(Goal goal) {
        if (hasText(goal.getMiniAction()) && hasText(goal.getAnchor())) {
            // 锚点不自带尾词，模板不再补「之后」，避免与 anchor 尾词叠用（design 2.4 定稿口径）
            return goal.getTitle() + "：" + goal.getAnchor().trim() + "，只做"
                    + quoted(goal.getMiniAction()) + "这一小步。";
        }
        if (hasText(goal.getMiniAction())) {
            return goal.getTitle() + "：先只做" + quoted(goal.getMiniAction())
                    + "，把它钉在每天必然发生的那件事之后。";
        }
        return goal.getTitle() + "：先降到 15 秒能做完的一件事，比如只打开材料看一行。"
                + "定下来后填进目标的最小动作里。";
    }

    private String sized(Goal goal, String message) {
        return "按你说的" + quoted(message) + "，" + goal.getTitle() + "就压到 15 秒的那一下："
                + quoted(orFallback(goal.getMiniAction(), "打开材料看一行")) + "。"
                + "接下来三天，都在" + quoted(orFallback(goal.getAnchor(), "每天同一件事")) + "这个时点做一遍。";
    }

    private String fallback(Goal goal) {
        if (hasText(goal.getMiniAction())) {
            return "我先按现在的目标答一句：" + goal.getTitle() + "当前盯的是"
                    + quoted(goal.getMiniAction()) + "。" + ASK_MORE;
        }
        return "我先按现在的目标答一句：" + goal.getTitle() + "还没定最小动作。" + ASK_MORE;
    }

    /** 用户自填值（最小动作 / 锚点 / 原话 / 目标名）统一用「」包住并去首尾空白。 */
    private String quoted(String value) {
        return "「" + value.trim() + "」";
    }

    /** 只有历史里最后一条 assistant 消息以追问句结尾才承接，避免长对话里的误接。 */
    private boolean continuesPrevious(List<AssistantAskRequest.AssistantTurn> history) {
        for (int index = history.size() - 1; index >= 0; index--) {
            AssistantAskRequest.AssistantTurn turn = history.get(index);
            if ("assistant".equals(turn.role())) {
                return turn.text().endsWith(ASK_MORE);
            }
        }
        return false;
    }

    /** 句末标点（全角与半角）后切段，紧跟的收尾引号归入同一段；句末标点不丢弃。包内静态供 PlanService 复用（帧契约与 reply 一致）。 */
    static List<AssistantFrame> split(String reply) {
        List<AssistantFrame> frames = new ArrayList<>();
        StringBuilder segment = new StringBuilder();
        for (int index = 0; index < reply.length(); index++) {
            char current = reply.charAt(index);
            segment.append(current);
            if (isSentenceEnd(current)) {
                while (index + 1 < reply.length() && isClosingQuote(reply.charAt(index + 1))) {
                    segment.append(reply.charAt(++index));
                }
                addSegment(frames, segment);
            }
        }
        addSegment(frames, segment);
        frames.add(AssistantFrame.end());
        return frames;
    }

    private static void addSegment(List<AssistantFrame> frames, StringBuilder segment) {
        String text = segment.toString().trim();
        if (!text.isEmpty()) {
            frames.add(AssistantFrame.chunk(text));
        }
        segment.setLength(0);
    }

    private static boolean isClosingQuote(char value) {
        return value == '」' || value == '』' || value == '》' || value == '"' || value == '\'';
    }

    private static boolean isSentenceEnd(char value) {
        return value == '。' || value == '！' || value == '？' || value == '!' || value == '?';
    }

    private boolean hits(String message, List<String> keywords) {
        return keywords.stream().anyMatch(message::contains);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String orFallback(String value, String fallback) {
        return hasText(value) ? value.trim() : fallback;
    }

    private String truncate(String value) {
        return value.length() <= MAX_TEXT_CHARS ? value : value.substring(0, MAX_TEXT_CHARS);
    }
}
