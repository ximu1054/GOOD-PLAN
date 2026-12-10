package com.kuajing.backend.assistant;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/ai-planning-chat：六条回复规则（A1–A6）、优先级、上下文裁剪与切帧口径。
 * 纯 Mockito 单测（同 ReviewServiceTest / GoalServiceTest 先例），不依赖数据库；"今天"经包内重载固定。
 */
class AssistantServiceTest {

    private static final String USER_ID = "dev-user";
    private static final Long GOAL_ID = 1L;
    /** 2026-12-07 为周一；近 7 天窗口为 12-01 至 12-07。 */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    private static final LocalDate WINDOW_START = TODAY.minusDays(6);
    /** A6 的结尾句 == A5 的触发条件，两条规则靠它串成可测的两轮闭环。 */
    private static final String ASK_MORE = "你每天大概能留出多少时间？";
    /** 目标创建于 20 天前 → 近 7 天窗口的分母不被创建日收窄。 */
    private static final LocalDate OLD_CREATED = LocalDate.of(2026, 11, 17);

    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final CheckInRepository checkInRepository = mock(CheckInRepository.class);
    /** 默认 service 无 RAG（可选注入 null）→ ragEnabled=false，既有 A1–A6 模板分派测试即「无密钥」降级路径。 */
    private final AssistantService service =
            new AssistantService(goalRepository, checkInRepository, null, null, null, null, null);
    private final KnowledgeBaseService knowledgeBase = mock(KnowledgeBaseService.class);
    private final RagReplyGenerator rag = mock(RagReplyGenerator.class);

    private final List<CheckIn> records = new ArrayList<>();

    private void givenNoGoal() {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER_ID, "active"))
                .thenReturn(Optional.empty());
    }

    private void givenGoal(String miniAction, String anchor, LocalDate createdAt) {
        Goal goal = new Goal();
        goal.setId(GOAL_ID);
        goal.setUserId(USER_ID);
        goal.setTitle("每天背单词");
        goal.setMiniAction(miniAction);
        goal.setAnchor(anchor);
        goal.setStatus("active");
        goal.setCreatedAt(createdAt.atTime(8, 0));
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER_ID, "active"))
                .thenReturn(Optional.of(goal));
        when(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                eq(GOAL_ID), any(LocalDate.class), any(LocalDate.class), eq("done")))
                .thenAnswer(invocation -> {
                    LocalDate start = invocation.getArgument(1);
                    LocalDate end = invocation.getArgument(2);
                    return records.stream()
                            .filter(record -> !record.getActualDate().isBefore(start)
                                    && !record.getActualDate().isAfter(end))
                            .toList();
                });
    }

    private void givenGoalWithMiniAction() {
        givenGoal("背 5 个单词", null, OLD_CREATED);
    }

    private void checkedOn(LocalDate... dates) {
        for (LocalDate date : dates) {
            CheckIn record = new CheckIn();
            record.setGoalId(GOAL_ID);
            record.setActualDate(date);
            record.setRecordedAt(date.atTime(9, 0));
            record.setIsDowngraded(false);
            record.setStatus("done");
            records.add(record);
        }
    }

    private List<AssistantFrame> frames(String message, List<AssistantAskRequest.AssistantTurn> history) {
        return service.ask(TODAY, new AssistantAskRequest(message, history, null));
    }

    private String replyOf(String message, List<AssistantAskRequest.AssistantTurn> history) {
        return frames(message, history).stream()
                .filter(frame -> "chunk".equals(frame.type()))
                .map(AssistantFrame::text)
                .reduce("", String::concat);
    }

    private static List<AssistantAskRequest.AssistantTurn> historyOf(Object... roleAndText) {
        List<AssistantAskRequest.AssistantTurn> turns = new ArrayList<>();
        for (int index = 0; index < roleAndText.length; index += 2) {
            turns.add(new AssistantAskRequest.AssistantTurn(
                    (String) roleAndText[index], (String) roleAndText[index + 1]));
        }
        return turns;
    }

    /** RAG 启用的 service：注入 mock 的 KnowledgeBaseService/RagReplyGenerator（ragEnabled=true）。 */
    private AssistantService serviceWithRag() {
        return new AssistantService(goalRepository, checkInRepository, knowledgeBase, rag, null, null, null);
    }

    private String replyOf(AssistantService target, String message,
            List<AssistantAskRequest.AssistantTurn> history) {
        return target.ask(TODAY, new AssistantAskRequest(message, history, null)).stream()
                .filter(frame -> "chunk".equals(frame.type()))
                .map(AssistantFrame::text)
                .reduce("", String::concat);
    }

    // ---------- A1：无进行中目标 ----------

    @Test
    void withoutActiveGoalGuidesToCreateOne() {
        givenNoGoal();
        String reply = replyOf("今天不想打卡", List.of());
        assertThat(reply).contains("现在还没有进行中的目标");
        assertThat(reply).contains("目标页");
        assertThat(reply).contains("15 秒");
    }

    // ---------- A2：状态不好 ----------

    @Test
    void tiredMessageSuggestsExistingMiniAction() {
        givenGoalWithMiniAction();
        String reply = replyOf("今天太累了", List.of());
        assertThat(reply).contains("今天状态不好就用最小动作顶着：「背 5 个单词」。");
        assertThat(reply).endsWith("这个目标断了不算输，回来接着算。");
        // A2 不读打卡事实
        verifyNoInteractions(checkInRepository);
    }

    @Test
    void tiredMessageWithoutMiniActionAsksToFillOne() {
        givenGoal(null, null, OLD_CREATED);
        String reply = replyOf("不想弄了", List.of());
        assertThat(reply).contains("先去目标页给「每天背单词」填一个 15 秒能完成的最小动作");
        assertThat(reply).endsWith("断了不算输，回来接着算。");
        // 目标名同段只出现一次，再指代时不重复点名
        assertThat(reply).doesNotContain("每天背单词 断了");
    }

    // ---------- A3：问近况（数字口径） ----------

    @Test
    void progressQuestionReportsRecentDays() {
        givenGoalWithMiniAction();
        checkedOn(WINDOW_START, WINDOW_START.plusDays(1), WINDOW_START.plusDays(3));
        String reply = replyOf("这周做得怎么样", List.of());
        assertThat(reply).contains("每天背单词近 7 天打卡 3 / 7 天");
    }

    @Test
    void progressQuestionCountsDowngradedDayAsChecked() {
        givenGoalWithMiniAction();
        CheckIn downgraded = new CheckIn();
        downgraded.setGoalId(GOAL_ID);
        downgraded.setActualDate(WINDOW_START);
        downgraded.setRecordedAt(WINDOW_START.atTime(23, 0));
        downgraded.setIsDowngraded(true);
        downgraded.setStatus("done");
        records.add(downgraded);
        String reply = replyOf("进度怎么样", List.of());
        assertThat(reply).contains("打卡 1 / 7 天");
    }

    @Test
    void progressQuestionNarrowsDueDaysForFreshGoal() {
        givenGoal("背 5 个单词", null, TODAY);
        String reply = replyOf("多少天", List.of());
        assertThat(reply).contains("近 1 天打卡 0 / 1 天");
    }

    // ---------- A4：问怎么开始 ----------

    @Test
    void breakdownQuestionWithAnchorAndMiniAction() {
        givenGoal("背 5 个单词", "吃完早饭", OLD_CREATED);
        String reply = replyOf("这个目标怎么开始", List.of());
        assertThat(reply).contains("每天背单词：吃完早饭，只做「背 5 个单词」这一小步。");
        // 单句模板 → 只切出一段
        assertThat(frames("这个目标怎么开始", List.of()))
                .extracting(AssistantFrame::type)
                .containsExactly("chunk", "end");
    }

    @Test
    void breakdownQuestionDoesNotStackTheAnchorTailWord() {
        givenGoal("把手机放到门外", "22:30 躺下之后", OLD_CREATED);
        String reply = replyOf("从哪开始", List.of());
        assertThat(reply).contains("每天背单词：22:30 躺下之后，只做「把手机放到门外」这一小步。");
        assertThat(reply).doesNotContain("之后」之后");
    }

    @Test
    void breakdownQuestionWithMiniActionOnly() {
        givenGoalWithMiniAction();
        String reply = replyOf("从哪开始比较好", List.of());
        assertThat(reply).contains("每天背单词：先只做「背 5 个单词」，把它钉在每天必然发生的那件事之后。");
    }

    @Test
    void breakdownQuestionWithoutMiniActionGivesExample() {
        givenGoal(null, null, OLD_CREATED);
        String reply = replyOf("目标太大怎么拆", List.of());
        assertThat(reply).contains("每天背单词：先降到 15 秒能做完的一件事");
        assertThat(reply).contains("定下来后填进目标的最小动作里。");
    }

    // ---------- A5：承接上一问（多轮上下文真的生效） ----------

    @Test
    void answersPreviousFollowUpQuestion() {
        givenGoalWithMiniAction();
        String reply = replyOf("半小时", historyOf("user", "不知道从哪开始", "assistant", ASK_MORE));
        assertThat(reply).contains("按你说的「半小时」，每天背单词就压到 15 秒的那一下：「背 5 个单词」。");
        assertThat(reply).contains("接下来三天，都在「每天同一件事」这个时点做一遍。");
        assertThat(reply).doesNotContain(ASK_MORE);
    }

    @Test
    void doesNotContinueWhenFollowUpIsNotLastAssistantTurn() {
        givenGoalWithMiniAction();
        String reply = replyOf("半小时", historyOf(
                "assistant", ASK_MORE,
                "user", "随便问问",
                "assistant", "我先按现在的目标答一句"));
        assertThat(reply).doesNotContain("半小时");
        assertThat(reply).endsWith(ASK_MORE);
    }

    // ---------- A6：兜底追问 ----------

    @Test
    void unmatchedMessageEndsWithFollowUpQuestion() {
        givenGoalWithMiniAction();
        String reply = replyOf("嗯嗯", List.of());
        assertThat(reply).contains("我先按现在的目标答一句：每天背单词当前盯的是「背 5 个单词」。");
        assertThat(reply).endsWith(ASK_MORE);
    }

    @Test
    void unmatchedMessageWithoutMiniActionSaysMiniActionNotSet() {
        givenGoal(null, null, OLD_CREATED);
        String reply = replyOf("嗯嗯", List.of());
        assertThat(reply).contains("每天背单词还没定最小动作。");
        assertThat(reply).doesNotContain("当前盯的是");
        assertThat(reply).endsWith(ASK_MORE);
    }

    // ---------- 优先级 ----------

    @Test
    void emotionKeywordWinsOverBreakdownKeyword() {
        givenGoalWithMiniAction();
        String reply = replyOf("太累了，不知道从哪开始", List.of());
        assertThat(reply).contains("断了不算输，回来接着算");
        assertThat(reply).doesNotContain("每天必然发生");
    }

    @Test
    void noGoalWinsOverEmotionKeyword() {
        givenNoGoal();
        assertThat(replyOf("太累了", List.of())).contains("现在还没有进行中的目标");
    }

    // ---------- 切帧 ----------

    @Test
    void twoSentenceReplySplitsIntoTwoChunksPlusEnd() {
        givenGoalWithMiniAction();
        List<AssistantFrame> frames = frames("今天太累了", List.of());
        assertThat(frames).extracting(AssistantFrame::type)
                .containsExactly("chunk", "chunk", "end");
        assertThat(frames.get(2).text()).isNull();
        // 句末标点归入前段，段尾不残留空白
        assertThat(frames.get(0).text()).endsWith("。");
        assertThat(frames).allSatisfy(frame -> {
            if ("chunk".equals(frame.type())) {
                assertThat(frame.text()).isNotBlank();
            }
        });
    }

    @Test
    void halfWidthSentenceMarksAlsoEndASegment() {
        givenGoalWithMiniAction();
        // A5 会把用户原话带进回复，借此验证半角句末标点同样切段（design 2.2 切帧口径）
        assertThat(frames("半小时?", historyOf("assistant", ASK_MORE)).get(0).text())
                .endsWith("半小时?」");
        assertThat(frames("十分钟!", historyOf("assistant", ASK_MORE)).get(0).text())
                .endsWith("十分钟!」");
    }

    @Test
    void chunkTextsConcatenateToFullReply() {
        givenGoalWithMiniAction();
        List<AssistantFrame> frames = frames("这周做得怎么样", List.of());
        String joined = frames.stream()
                .filter(frame -> "chunk".equals(frame.type()))
                .map(AssistantFrame::text)
                .reduce("", String::concat);
        assertThat(joined).isEqualTo(replyOf("这周做得怎么样", List.of()));
        assertThat(frames.get(frames.size() - 1).type()).isEqualTo("end");
    }

    // ---------- 上下文裁剪 ----------

    @Test
    void historyLongerThanTenTurnsKeepsOnlyLastTen() {
        givenGoalWithMiniAction();
        List<AssistantAskRequest.AssistantTurn> longHistory = new ArrayList<>();
        longHistory.add(new AssistantAskRequest.AssistantTurn("user", "第一句"));
        longHistory.add(new AssistantAskRequest.AssistantTurn("assistant", ASK_MORE));
        for (int index = 0; index < 10; index++) {
            longHistory.add(new AssistantAskRequest.AssistantTurn("user", "中间句 " + index));
            longHistory.add(new AssistantAskRequest.AssistantTurn("assistant", "回一句 " + index));
        }
        // 追问句位于第 2 条，被裁到窗口之外 → 不承接，落回 A6
        String reply = replyOf("半小时", longHistory);
        assertThat(reply).doesNotContain("半小时");
        assertThat(reply).endsWith(ASK_MORE);
    }

    @Test
    void historyWithinTenTurnsIsKept() {
        givenGoalWithMiniAction();
        List<AssistantAskRequest.AssistantTurn> shortHistory = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            shortHistory.add(new AssistantAskRequest.AssistantTurn("user", "中间句 " + index));
            shortHistory.add(new AssistantAskRequest.AssistantTurn("assistant", "回一句 " + index));
        }
        shortHistory.add(new AssistantAskRequest.AssistantTurn("assistant", ASK_MORE));
        // 共 17 条，追问句仍在最后 10 条内 → 承接生效
        assertThat(replyOf("半小时", shortHistory)).contains("半小时");
    }

    @Test
    void turnsWithUnknownRoleAreIgnored() {
        givenGoalWithMiniAction();
        // system 条目被忽略后，最后一条 assistant 不再是追问句
        String reply = replyOf("半小时", historyOf("system", ASK_MORE, "assistant", "别的话"));
        assertThat(reply).doesNotContain("半小时");
        assertThat(reply).endsWith(ASK_MORE);
    }

    @Test
    void historyTextLongerThanFiveHundredIsTruncated() {
        givenGoalWithMiniAction();
        String oversized = "说".repeat(587) + ASK_MORE; // 600 字符，追问句落在 500 之后
        String reply = replyOf("半小时", historyOf("assistant", oversized));
        assertThat(reply).doesNotContain("半小时");
        assertThat(reply).endsWith(ASK_MORE);
    }

    @Test
    void messageLongerThanFiveHundredIsTruncatedInReply() {
        givenGoalWithMiniAction();
        String reply = replyOf("点".repeat(600), historyOf("assistant", ASK_MORE));
        assertThat(reply).doesNotContain("点".repeat(501));
        assertThat(reply).contains("点".repeat(500));
    }

    @Test
    void missingHistoryIsTreatedAsEmpty() {
        givenGoalWithMiniAction();
        assertThat(service.ask(TODAY, new AssistantAskRequest("今天太累了", null, null)))
                .isNotEmpty();
    }

    // ---------- 入参边界 ----------

    @Test
    void blankMessageIsRejected() {
        givenGoalWithMiniAction();
        assertThatThrownBy(() -> frames("   ", List.of()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    // ---------- 措辞审计（基线 1.10 / visual-theme 展示禁令） ----------

    @Test
    void everyBranchAvoidsForbiddenWords() {
        List<String> forbidden = ForbiddenOutputGuard.FORBIDDEN_WORDS;
        List<String> allReplies = new ArrayList<>();

        givenNoGoal();
        allReplies.add(replyOf("今天不想打卡", List.of()));

        givenGoalWithMiniAction();
        allReplies.add(replyOf("今天太累了", List.of()));
        allReplies.add(replyOf("这周做得怎么样", List.of()));
        allReplies.add(replyOf("从哪开始比较好", List.of()));
        allReplies.add(replyOf("嗯嗯", List.of()));
        allReplies.add(replyOf("半小时", historyOf("assistant", ASK_MORE)));
        allReplies.add(replyOf("太累了，不知道从哪开始", List.of()));

        givenGoal(null, null, OLD_CREATED);
        allReplies.add(replyOf("不想弄了", List.of()));
        allReplies.add(replyOf("目标太大怎么拆", List.of()));
        allReplies.add(replyOf("嗯嗯", List.of()));

        assertThat(allReplies).allSatisfy(reply -> {
            assertThat(reply).isNotBlank();
            forbidden.forEach(word -> assertThat(reply).doesNotContain(word));
        });
    }

    // ---------- RAG 接地与降级矩阵（design 第 6 节） ----------

    @Test
    void ragEnabledAndCleanAnswerIsReturned() {
        givenGoalWithMiniAction();
        when(rag.generate(eq("从哪开始"), any())).thenReturn("先从「背 5 个单词」开始，钉在刷牙之后。");
        String reply = replyOf(serviceWithRag(), "从哪开始", List.of());
        assertThat(reply).isEqualTo("先从「背 5 个单词」开始，钉在刷牙之后。");
        verify(knowledgeBase).ensureFresh();
    }

    @Test
    void noActiveGoalShortCircuitsBeforeRag() {
        givenNoGoal();
        String reply = replyOf(serviceWithRag(), "从哪开始", List.of());
        assertThat(reply).contains("现在还没有进行中的目标");
        verifyNoInteractions(knowledgeBase, rag);
    }

    @Test
    void guardRejectsForbiddenAnswerAndFallsBackToTemplate() {
        givenGoalWithMiniAction();
        when(rag.generate(any(), any())).thenReturn("你已经连续打卡 3 天了，真棒！");
        String reply = replyOf(serviceWithRag(), "嗯嗯", List.of());
        verify(rag).generate(any(), any());
        assertThat(reply).contains("我先按现在的目标答一句");
        assertThat(reply).doesNotContain("连续");
    }

    @Test
    void modelExceptionFallsBackToTemplateWithoutLeaking() {
        givenGoalWithMiniAction();
        when(rag.generate(any(), any()))
                .thenThrow(new IllegalStateException("内部查询失败 detail=SELECT * FROM check_in"));
        String reply = replyOf(serviceWithRag(), "嗯嗯", List.of());
        verify(rag).generate(any(), any());
        assertThat(reply).contains("我先按现在的目标答一句");
        assertThat(reply).doesNotContain("SELECT").doesNotContain("IllegalStateException");
    }

    @Test
    void embeddingFailureInEnsureFreshFallsBackToTemplateWithoutLeaking() {
        givenGoalWithMiniAction();
        // pt8：embedding / 灌注在 ensureFresh 阶段就抛异常（出网失败、超时、限流），
        // 是 generate 之前的独立降级路径（design 降级矩阵 embedding 行），须同样兜底到模板且不外泄内部信息
        doThrow(new IllegalStateException("embedding 出网失败 detail=SELECT * FROM check_in"))
                .when(knowledgeBase).ensureFresh();

        String reply = replyOf(serviceWithRag(), "嗯嗯", List.of());

        verify(knowledgeBase).ensureFresh();
        verifyNoInteractions(rag); // ensureFresh 抛出后不应再触达模型
        assertThat(reply).contains("我先按现在的目标答一句");
        assertThat(reply).doesNotContain("SELECT").doesNotContain("IllegalStateException");
    }

    @Test
    void emptyRetrievalFallsBackToA6NotKeywordDispatch() {
        givenGoalWithMiniAction();
        when(rag.generate(any(), any())).thenReturn(null);
        // “这周做得怎么样” 命中 A3 进度关键词；检索为空须短路到 A6 兜底，而非进度模板
        String reply = replyOf(serviceWithRag(), "这周做得怎么样", List.of());
        assertThat(reply).contains("我先按现在的目标答一句");
        assertThat(reply).doesNotContain("近 7 天打卡");
    }

    /** T16：降级可观测性——三个降级分支各须打一条 WARN，且不记堆栈（throwableProxy==null）、不记密钥。 */
    private ListAppender<ILoggingEvent> attachWarnAppender() {
        Logger logger = (Logger) LoggerFactory.getLogger(AssistantService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private void detachAppender(ListAppender<ILoggingEvent> appender) {
        ((Logger) LoggerFactory.getLogger(AssistantService.class)).detachAppender(appender);
    }

    @Test
    void degradationOnExceptionLogsWarnWithoutStackTrace() {
        givenGoalWithMiniAction();
        // 异常消息可能回声 Authorization 头（含密钥）；日志必须脱敏，密钥绝不入日志
        doThrow(new IllegalStateException("embedding 出网失败 Authorization: Bearer sk-FAKEKEY12345"))
                .when(knowledgeBase).ensureFresh();
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            replyOf(serviceWithRag(), "嗯嗯", List.of());
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("降级")
                    && e.getFormattedMessage().contains("IllegalStateException")
                    && e.getThrowableProxy() == null);
            assertThat(appender.list).allMatch(e -> !e.getFormattedMessage().contains("sk-FAKEKEY12345"));
        } finally {
            detachAppender(appender);
        }
    }

    @Test
    void degradationOnGuardBlockLogsWarn() {
        givenGoalWithMiniAction();
        when(rag.generate(any(), any())).thenReturn("你已经连续打卡 3 天了，真棒！");
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            replyOf(serviceWithRag(), "嗯嗯", List.of());
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("护栏")
                    && e.getThrowableProxy() == null);
        } finally {
            detachAppender(appender);
        }
    }

    @Test
    void degradationOnEmptyRetrievalLogsWarn() {
        givenGoalWithMiniAction();
        when(rag.generate(any(), any())).thenReturn(null);
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            replyOf(serviceWithRag(), "嗯嗯", List.of());
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("检索为空")
                    && e.getThrowableProxy() == null);
        } finally {
            detachAppender(appender);
        }
    }

    // ---------- 计划意图识别与主动询问（add-plan-intent-offer T1） ----------

    private static final String OFFER = "看起来你想定个计划，要我帮你做一份吗？";
    private final PlanIntentClassifier classifier = mock(PlanIntentClassifier.class);

    private AssistantService serviceWithClassifier() {
        return new AssistantService(goalRepository, checkInRepository, null, null, classifier, null, null);
    }

    private List<AssistantFrame> askFrames(String message, Boolean skip) {
        return service.ask(TODAY, new AssistantAskRequest(message, null, skip));
    }

    @Test
    void noKeyPlanPhraseReturnsOfferWithPlanOfferEndFrame() {
        givenGoalWithMiniAction();

        List<AssistantFrame> frames = askFrames("帮我制定一份每天阅读的计划", null);

        assertThat(frames).hasSize(2);
        assertThat(frames.get(0).type()).isEqualTo("chunk");
        assertThat(frames.get(0).text()).isEqualTo(OFFER);
        assertThat(frames.get(1).type()).isEqualTo("end");
        assertThat(frames.get(1).text()).isNull();
        assertThat(frames.get(1).planOffer()).isTrue();
    }

    @Test
    void noKeyNonPlanPhraseKeepsTemplateAndNullPlanOffer() {
        givenGoalWithMiniAction();

        List<AssistantFrame> frames = askFrames("今天太累了", null);

        assertThat(frames.get(frames.size() - 1).planOffer()).isNull();
        assertThat(frames.get(0).text()).contains("今天状态不好就用最小动作顶着");
    }

    @Test
    void skipPlanIntentBypassesOffer() {
        givenGoalWithMiniAction();

        List<AssistantFrame> frames = askFrames("帮我制定一份每天阅读的计划", true);

        assertThat(frames.get(frames.size() - 1).planOffer()).isNull();
        assertThat(frames.get(0).text()).doesNotContain(OFFER);
    }

    @Test
    void classifierYesOffersEvenForPlainPhrase() {
        givenGoalWithMiniAction();
        when(classifier.isPlanIntent("这周做得怎么样")).thenReturn(true);

        List<AssistantFrame> frames = serviceWithClassifier()
                .ask(TODAY, new AssistantAskRequest("这周做得怎么样", null, null));

        assertThat(frames.get(0).text()).isEqualTo(OFFER);
        assertThat(frames.get(1).planOffer()).isTrue();
    }

    @Test
    void classifierNoKeepsExistingPipeline() {
        givenGoalWithMiniAction();
        when(classifier.isPlanIntent("今天太累了")).thenReturn(false);

        String reply = replyOf(serviceWithClassifier(), "今天太累了", List.of());

        assertThat(reply).contains("今天状态不好就用最小动作顶着");
        verify(classifier).isPlanIntent("今天太累了");
    }

    @Test
    void classifierExceptionFallsBackWithRedactedWarn() {
        givenGoalWithMiniAction();
        when(classifier.isPlanIntent(any()))
                .thenThrow(new IllegalStateException("意图模型出网失败 sk-FAKEINTENT999"));
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            String reply = replyOf(serviceWithClassifier(), "今天太累了", List.of());
            assertThat(reply).contains("今天状态不好就用最小动作顶着");
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("意图")
                    && e.getFormattedMessage().contains("sk-***")
                    && e.getThrowableProxy() == null);
            assertThat(appender.list).allMatch(e -> !e.getFormattedMessage().contains("sk-FAKEINTENT999"));
        } finally {
            detachAppender(appender);
        }
    }

    @Test
    void offerPrecedesA1WhenNoActiveGoal() {
        givenNoGoal();

        List<AssistantFrame> frames = askFrames("帮我制定一份每天阅读的计划", null);

        assertThat(frames.get(0).text()).isEqualTo(OFFER);
    }

    @Test
    void offerWordingPassesDisplayBan() {
        assertThat(new ForbiddenOutputGuard().isClean(OFFER)).isTrue();
    }

    // ---------- 经验意图与内置书架（add-assistant-experience-search T5） ----------

    private static final String SHELF_REVIEW =
            "有人每周只写三行：这周做成了什么、卡在哪、下周试什么。你可以借这个格式，周末花两分钟写一遍。";
    private static final String SHELF_CHECKIN =
            "有人把打卡绑在每天必做的动作后面：刷完牙就背五个词。不靠记性，靠顺序。";
    private static final String SHELF_DEFAULT =
            "有人把目标砍到 15 秒能做完：先翻开书就算数。状态差的日子，做最小版也算完成。";

    private final ExperienceIntentClassifier experienceClassifier = mock(ExperienceIntentClassifier.class);
    private final ExperienceReplyGenerator experienceReply = mock(ExperienceReplyGenerator.class);

    /** 有 DASHSCOPE（经验分类器在）但未配博查钥匙（生成器 null）：门控矩阵第 2 行。 */
    private AssistantService serviceWithExperienceClassifier() {
        return new AssistantService(goalRepository, checkInRepository, null, null, null, experienceClassifier, null);
    }

    /** 双钥匙齐备：经验分类器与生成器都在。 */
    private AssistantService serviceWithExperienceSearch() {
        return new AssistantService(goalRepository, checkInRepository, null, null, null,
                experienceClassifier, experienceReply);
    }

    private List<AssistantFrame> askWith(AssistantService target, String message) {
        return target.ask(TODAY, new AssistantAskRequest(message, null, null));
    }

    @Test
    void noKeyExperiencePhraseReturnsShelfDefault() {
        givenGoalWithMiniAction();
        assertThat(replyOf("有没有自律经验", List.of())).isEqualTo(SHELF_DEFAULT);
    }

    @Test
    void shelfDispatchesReviewCopy() {
        givenGoalWithMiniAction();
        assertThat(replyOf("有没有复盘经验", List.of())).isEqualTo(SHELF_REVIEW);
    }

    @Test
    void shelfDispatchesCheckInCopy() {
        givenGoalWithMiniAction();
        assertThat(replyOf("有没有打卡经验", List.of())).isEqualTo(SHELF_CHECKIN);
    }

    @Test
    void experienceIntentWithoutBochaKeyUsesShelfAndSkipsSearch() {
        givenGoalWithMiniAction();
        // 命中「这周」也不走 A3：经验意图先于 compose
        when(experienceClassifier.isExperienceIntent("这周过得怎么样")).thenReturn(true);

        assertThat(replyOf(serviceWithExperienceClassifier(), "这周过得怎么样", List.of()))
                .isEqualTo(SHELF_DEFAULT);
        verifyNoInteractions(experienceReply);
    }

    @Test
    void experienceClassifierNoKeepsExistingPipeline() {
        givenGoalWithMiniAction();
        when(experienceClassifier.isExperienceIntent("今天太累了")).thenReturn(false);

        String reply = replyOf(serviceWithExperienceSearch(), "今天太累了", List.of());

        assertThat(reply).contains("今天状态不好就用最小动作顶着");
        verifyNoInteractions(experienceReply);
    }

    @Test
    void experienceClassifierExceptionFallsBackWithRedactedWarn() {
        givenGoalWithMiniAction();
        when(experienceClassifier.isExperienceIntent(any()))
                .thenThrow(new IllegalStateException("经验意图模型出网失败 sk-FAKEEXP999"));
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            String reply = replyOf(serviceWithExperienceClassifier(), "今天太累了", List.of());
            assertThat(reply).contains("今天状态不好就用最小动作顶着");
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("经验")
                    && e.getFormattedMessage().contains("sk-***")
                    && e.getThrowableProxy() == null);
            assertThat(appender.list).allMatch(e -> !e.getFormattedMessage().contains("sk-FAKEEXP999"));
        } finally {
            detachAppender(appender);
        }
    }

    @Test
    void concentratedAnswerKeepsFrameContract() {
        givenGoalWithMiniAction();
        when(experienceClassifier.isExperienceIntent(any())).thenReturn(true);
        when(experienceReply.generate(any()))
                .thenReturn("翻了几篇大家的经验帖。有人说先把动作砍到一眼能做完。");

        List<AssistantFrame> frames = askWith(serviceWithExperienceSearch(), "有没有复盘经验");

        assertThat(frames).extracting(AssistantFrame::type).containsExactly("chunk", "chunk", "end");
        assertThat(frames).allSatisfy(frame -> assertThat(frame.planOffer()).isNull());
        assertThat(frames.stream().filter(frame -> "chunk".equals(frame.type()))
                .map(AssistantFrame::text).reduce("", String::concat))
                .isEqualTo("翻了几篇大家的经验帖。有人说先把动作砍到一眼能做完。");
    }

    @Test
    void emptySearchResultFallsBackToShelfWithWarn() {
        givenGoalWithMiniAction();
        when(experienceClassifier.isExperienceIntent(any())).thenReturn(true);
        when(experienceReply.generate(any())).thenReturn(null);
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            String reply = replyOf(serviceWithExperienceSearch(), "有没有打卡经验", List.of());
            assertThat(reply).isEqualTo(SHELF_CHECKIN);
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("经验") && e.getThrowableProxy() == null);
        } finally {
            detachAppender(appender);
        }
    }

    @Test
    void searchExceptionFallsBackToShelfAndRedactsBearer() {
        givenGoalWithMiniAction();
        when(experienceClassifier.isExperienceIntent(any())).thenReturn(true);
        when(experienceReply.generate(any()))
                .thenThrow(new IllegalStateException("博查出网失败 Authorization: Bearer fake-bocha-key"));
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            String reply = replyOf(serviceWithExperienceSearch(), "有没有自律经验", List.of());
            assertThat(reply).isEqualTo(SHELF_DEFAULT);
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("Bearer ***") && e.getThrowableProxy() == null);
            assertThat(appender.list).allMatch(e -> !e.getFormattedMessage().contains("fake-bocha-key"));
        } finally {
            detachAppender(appender);
        }
    }

    /** 密钥红线：Base64 / JWT 形态的 Bearer 令牌含 `+ / =`，打码须吃满整个非空白 token，不得残留尾段。 */
    @Test
    void bearerTokenWithBase64CharsIsFullyRedacted() {
        givenGoalWithMiniAction();
        when(experienceClassifier.isExperienceIntent(any())).thenReturn(true);
        // token 含 `+` 与 `==`：旧正则 [A-Za-z0-9._-]+ 会在首个特殊符前停下，留下后半段明文
        when(experienceReply.generate(any())).thenThrow(new IllegalStateException(
                "博查 401 Authorization: Bearer dXNlrMT+rIzNA==segRET end"));
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            replyOf(serviceWithExperienceSearch(), "有没有自律经验", List.of());
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("Bearer ***"));
            // 令牌的前后两段都不得以明文出现在日志里
            assertThat(appender.list).allMatch(e -> !e.getFormattedMessage().contains("dXNlrMT"));
            assertThat(appender.list).allMatch(e -> !e.getFormattedMessage().contains("segRET"));
            assertThat(appender.list).allMatch(e -> !e.getFormattedMessage().contains("rIzNA=="));
        } finally {
            detachAppender(appender);
        }
    }

    @Test
    void guardRejectsConcentratedAnswerAndUsesShelf() {
        givenGoalWithMiniAction();
        when(experienceClassifier.isExperienceIntent(any())).thenReturn(true);
        when(experienceReply.generate(any())).thenReturn("大家都会连续打卡，加油。");
        ListAppender<ILoggingEvent> appender = attachWarnAppender();
        try {
            String reply = replyOf(serviceWithExperienceSearch(), "有没有复盘经验", List.of());
            assertThat(reply).isEqualTo(SHELF_REVIEW);
            assertThat(appender.list).anyMatch(e -> e.getLevel() == Level.WARN
                    && e.getFormattedMessage().contains("护栏") && e.getThrowableProxy() == null);
        } finally {
            detachAppender(appender);
        }
    }

    @Test
    void planIntentWinsOverExperienceIntent() {
        givenGoalWithMiniAction();
        // 一句话同时命中计划说法（帮我制定）与经验说法（复盘经验）→ 计划询问优先
        assertThat(askFrames("帮我制定一份复盘经验的计划", null).get(0).text()).isEqualTo(OFFER);
    }

    @Test
    void experienceBranchPrecedesA1WhenNoActiveGoal() {
        givenNoGoal();
        // 无钥匙走说法清单（「复盘经验」直接命中），仍先于 A1 无目标短路
        assertThat(replyOf("有没有复盘经验", List.of())).isEqualTo(SHELF_REVIEW);
    }

    @Test
    void experienceShelfCopiesPassDisplayBan() {
        ForbiddenOutputGuard outputGuard = new ForbiddenOutputGuard();
        for (String copy : List.of(SHELF_REVIEW, SHELF_CHECKIN, SHELF_DEFAULT)) {
            assertThat(outputGuard.isClean(copy)).as(copy).isTrue();
        }
    }
}
