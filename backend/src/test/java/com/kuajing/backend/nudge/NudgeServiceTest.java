package com.kuajing.backend.nudge;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/homepage-nudge-card：高风险判定规则、当天去重、干预文案与开关。
 * 纯 Mockito 单测，不依赖数据库；真实 MySQL 正确性由运行验证任务证明。
 */
class NudgeServiceTest {

    /** 2026-12-15 是周二，明天（12-16）是周三。 */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);

    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final CheckInRepository checkInRepository = mock(CheckInRepository.class);
    private final NudgeRepository nudgeRepository = mock(NudgeRepository.class);
    private final UserSettingsRepository userSettingsRepository = mock(UserSettingsRepository.class);
    private final NudgeService service = new NudgeService(goalRepository, checkInRepository, nudgeRepository,
            userSettingsRepository);

    @BeforeEach
    void setUp() {
        stubSettings(true);
        stubTodayNudge(null);
    }

    private void stubGoal(Goal goal) {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.ofNullable(goal));
    }

    private Goal goalCreatedOn(LocalDate createdAt, String miniAction) {
        Goal goal = new Goal();
        goal.setId(1L);
        goal.setUserId("dev-user");
        goal.setTitle("每天背单词");
        goal.setMiniAction(miniAction);
        goal.setStatus("active");
        goal.setCreatedAt(createdAt.atStartOfDay());
        return goal;
    }

    private void stubSettings(Boolean enabled) {
        if (enabled == null) {
            when(userSettingsRepository.findById(1L)).thenReturn(Optional.empty());
            return;
        }
        UserSettings settings = new UserSettings();
        settings.setId(1L);
        settings.setNudgeEnabled(enabled);
        when(userSettingsRepository.findById(1L)).thenReturn(Optional.of(settings));
    }

    private void stubTodayNudge(Nudge nudge) {
        when(nudgeRepository.findFirstByGoalIdAndTriggeredAtGreaterThanEqualAndTriggeredAtLessThanOrderByIdDesc(
                eq(1L), any(), any()))
                .thenReturn(Optional.ofNullable(nudge));
    }

    /** 应打卡区间 start..end 内，除 missed 外的每一天都有 done 记录。 */
    private void stubDoneExcept(LocalDate start, LocalDate end, LocalDate... missed) {
        Set<LocalDate> missedDates = Set.of(missed);
        List<CheckIn> checkIns = new ArrayList<>();
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            if (!missedDates.contains(date)) {
                checkIns.add(doneOn(date));
            }
        }
        when(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(eq(1L), any(), any(), eq("done")))
                .thenReturn(checkIns);
    }

    private CheckIn doneOn(LocalDate date) {
        CheckIn checkIn = new CheckIn();
        checkIn.setGoalId(1L);
        checkIn.setActualDate(date);
        checkIn.setIsDowngraded(false);
        checkIn.setStatus("done");
        return checkIn;
    }

    private Nudge todayNudge(String status, String content, String ruleHit) {
        Nudge nudge = new Nudge();
        nudge.setId(9L);
        nudge.setGoalId(1L);
        nudge.setType("high_risk_alert");
        nudge.setContent(content);
        nudge.setTriggeredAt(LocalDateTime.now());
        nudge.setStatus(status);
        nudge.setRuleHit(ruleHit);
        return nudge;
    }

    private Nudge lastSavedNudge() {
        ArgumentCaptor<Nudge> captor = ArgumentCaptor.forClass(Nudge.class);
        verify(nudgeRepository, atLeastOnce()).save(captor.capture());
        List<Nudge> saved = captor.getAllValues();
        return saved.get(saved.size() - 1);
    }

    @Test
    void hitsWeekdayRuleWhenTomorrowWeekdayMostlyMissed() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 11, 25), "背 5 个单词"));
        // 周三应打卡 3 天（11-25、12-02、12-09），漏 2 天 → 漏打卡率 67% ≥ 50%
        stubDoneExcept(LocalDate.of(2026, 11, 25), TODAY, LocalDate.of(2026, 11, 25), LocalDate.of(2026, 12, 2));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.enabled()).isTrue();
        assertThat(response.nudge()).isNotNull();
        assertThat(response.nudge().ruleHit()).isEqualTo("weekday:WEDNESDAY");
        assertThat(response.nudge().content())
                .isEqualTo("明天是周三，你通常容易漏——明天只做最小版就好：背 5 个单词");
        Nudge saved = lastSavedNudge();
        assertThat(saved.getType()).isEqualTo("high_risk_alert");
        assertThat(saved.getStatus()).isEqualTo("shown");
        assertThat(saved.getRuleHit()).isEqualTo("weekday:WEDNESDAY");
        assertThat(saved.getTriggeredAt()).isNotNull();
    }

    @Test
    void skipsWeekdayRuleWhenSampleTooSmall() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 9), "背 5 个单词"));
        // 周三应打卡仅 1 天（12-09）且漏 1 天 → 样本不足；最近 7 日漏 1 天 → R2 也不命中
        stubDoneExcept(LocalDate.of(2026, 12, 9), TODAY, LocalDate.of(2026, 12, 9));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.enabled()).isTrue();
        assertThat(response.nudge()).isNull();
        verify(nudgeRepository, never()).save(any());
    }

    @Test
    void hitsRecentLowRuleWhenThreeOfLastSevenMissed() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));
        // 周三（12-02、12-09）全勤 → R1 不命中；最近 7 日（12-09..12-15）漏 12-10、12-11、12-12 共 3 天
        stubDoneExcept(LocalDate.of(2026, 12, 1), TODAY, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11),
                LocalDate.of(2026, 12, 12));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.nudge()).isNotNull();
        assertThat(response.nudge().ruleHit()).isEqualTo("recent_low");
        assertThat(response.nudge().content()).isEqualTo("最近节奏有点低谷——明天只做最小版就好：背 5 个单词");
        assertThat(lastSavedNudge().getStatus()).isEqualTo("shown");
    }

    @Test
    void fallsBackToGenericCopyWhenMiniActionMissing() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), null));
        stubDoneExcept(LocalDate.of(2026, 12, 1), TODAY, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11),
                LocalDate.of(2026, 12, 12));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.nudge()).isNotNull();
        assertThat(response.nudge().content()).isEqualTo("最近节奏有点低谷——明天只做最小版就好");
    }

    @Test
    void returnsNoNudgeWhenNoRuleHit() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));
        // 仅 12-05 漏打卡：周三全勤、最近 7 日无漏 → 两规则均不命中
        stubDoneExcept(LocalDate.of(2026, 12, 1), TODAY, LocalDate.of(2026, 12, 5));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.enabled()).isTrue();
        assertThat(response.nudge()).isNull();
        verify(nudgeRepository, never()).save(any());
    }

    @Test
    void returnsNoNudgeWhenDisabled() {
        stubSettings(false);
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));
        stubDoneExcept(LocalDate.of(2026, 12, 1), TODAY);
        stubTodayNudge(todayNudge("pending", "待展示文案", "recent_low"));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.enabled()).isFalse();
        assertThat(response.nudge()).isNull();
        verify(nudgeRepository, never()).save(any());
    }

    @Test
    void treatsMissingSettingsAsEnabled() {
        stubSettings(null);
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));
        stubDoneExcept(LocalDate.of(2026, 12, 1), TODAY, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11),
                LocalDate.of(2026, 12, 12));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.enabled()).isTrue();
        assertThat(response.nudge()).isNotNull();
    }

    @Test
    void returnsExistingNudgeWithoutRegenerating() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));
        stubDoneExcept(LocalDate.of(2026, 12, 1), TODAY);
        stubTodayNudge(todayNudge("shown", "已有文案", "recent_low"));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.nudge()).isNotNull();
        assertThat(response.nudge().content()).isEqualTo("已有文案");
        assertThat(response.nudge().ruleHit()).isEqualTo("recent_low");
        verify(nudgeRepository, never()).save(any());
    }

    @Test
    void marksPendingNudgeAsShownWhenRead() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));
        stubDoneExcept(LocalDate.of(2026, 12, 1), TODAY);
        stubTodayNudge(todayNudge("pending", "待展示文案", "recent_low"));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.nudge()).isNotNull();
        assertThat(response.nudge().content()).isEqualTo("待展示文案");
        assertThat(lastSavedNudge().getStatus()).isEqualTo("shown");
    }

    @Test
    void returnsNoNudgeWhenTodayNudgeDismissed() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));
        stubDoneExcept(LocalDate.of(2026, 12, 1), TODAY);
        stubTodayNudge(todayNudge("dismissed", "已关闭文案", "recent_low"));

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.enabled()).isTrue();
        assertThat(response.nudge()).isNull();
        verify(nudgeRepository, never()).save(any());
    }

    @Test
    void returnsNoNudgeWhenNoActiveGoal() {
        stubGoal(null);

        NudgeResponse response = service.getNudge(TODAY);

        assertThat(response.enabled()).isTrue();
        assertThat(response.nudge()).isNull();
        verify(nudgeRepository, never()).save(any());
    }

    @Test
    void dismissMarksTodayNudgeDismissed() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));
        stubTodayNudge(todayNudge("shown", "已有文案", "recent_low"));

        service.dismiss();

        ArgumentCaptor<Nudge> captor = ArgumentCaptor.forClass(Nudge.class);
        verify(nudgeRepository).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("dismissed");
    }

    @Test
    void setEnabledUpdatesSettings() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));

        service.setEnabled(false);

        ArgumentCaptor<UserSettings> captor = ArgumentCaptor.forClass(UserSettings.class);
        verify(userSettingsRepository).save(captor.capture());
        assertThat(captor.getValue().getNudgeEnabled()).isFalse();
    }

    /**
     * fix-datetime-day-rollover T5：当天窗口必须是半开区间 {@code [今天零点, 明天零点)}。
     *
     * <p>{@link #stubTodayNudge} 的桩用的是 {@code any()}，窗口参数写错时 mock 恒绿、测不出来，
     * 故这里用 {@link ArgumentCaptor} 把实际传进去的两个时刻钉死：起点 = 今天零点、终点 = 明天零点
     * （不是 {@code 今天 23:59:59}，否则当天最后一秒内的提醒会漏出窗口）。
     */
    @Test
    void findTodayNudgeUsesHalfOpenWindowFromTodayMidnightToTomorrowMidnight() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1), "背 5 个单词"));
        stubDoneExcept(LocalDate.of(2026, 12, 1), TODAY);

        service.getNudge(TODAY);

        ArgumentCaptor<LocalDateTime> from = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> to = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(nudgeRepository).findFirstByGoalIdAndTriggeredAtGreaterThanEqualAndTriggeredAtLessThanOrderByIdDesc(
                eq(1L), from.capture(), to.capture());
        assertThat(from.getValue()).as("窗口起点 = 今天零点").isEqualTo(TODAY.atStartOfDay());
        assertThat(to.getValue()).as("窗口终点 = 明天零点（半开，不含）").isEqualTo(TODAY.plusDays(1).atStartOfDay());
    }
}
