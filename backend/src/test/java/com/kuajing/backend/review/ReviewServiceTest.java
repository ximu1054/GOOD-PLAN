package com.kuajing.backend.review;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/weekly-review：周窗口口径与五条归因规则的边界值（R3「断在固定日子」于 2026-12-05 删除）。
 * 纯 Mockito 单测（同 GoalServiceTest 体检先例），不依赖数据库；"今天"经包内重载固定。
 */
class ReviewServiceTest {

    private static final String USER_ID = "dev-user";
    private static final Long GOAL_ID = 1L;

    /** 2026-12-04 为周五：最近的完整周是 11-23（周一）至 11-29（周日），进行中的周为 11-30 起。 */
    private static final LocalDate FRIDAY = LocalDate.of(2026, 12, 4);
    private static final LocalDate LAST_WEEK = LocalDate.of(2026, 11, 23);
    private static final LocalDate EARLIER_WEEK = LocalDate.of(2026, 11, 16);

    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final CheckInRepository checkInRepository = mock(CheckInRepository.class);
    private final ReviewService service = new ReviewService(goalRepository, checkInRepository);

    private final List<CheckIn> records = new ArrayList<>();

    /** 默认目标创建于 2026-10-01（周一）、无锚点，回看窗口内每周都能出卡。 */
    private void givenGoal() {
        givenGoal(LocalDate.of(2026, 10, 1), null);
    }

    private void givenGoal(LocalDate createdAt, String anchor) {
        Goal goal = new Goal();
        goal.setId(GOAL_ID);
        goal.setUserId(USER_ID);
        goal.setTitle("每天背单词");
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

    private void checked(LocalDate date) {
        addRecord(date, false, false);
    }

    private void checkedDowngraded(LocalDate date) {
        addRecord(date, true, false);
    }

    /** 补签判定：recorded_at 的日期晚于 actual_date（基线 1.4）。 */
    private void checkedBackfilled(LocalDate date) {
        addRecord(date, false, true);
    }

    private void addRecord(LocalDate date, boolean downgraded, boolean backfilled) {
        CheckIn record = new CheckIn();
        record.setGoalId(GOAL_ID);
        record.setActualDate(date);
        record.setStatus("done");
        record.setIsDowngraded(downgraded);
        record.setRecordedAt(backfilled ? date.plusDays(1).atTime(21, 0) : date.atTime(8, 30));
        records.add(record);
    }

    /** 取上一张卡的最新一周（倒序第 1 项）。 */
    private ReviewResponse.ReviewWeekView latestCard() {
        return latestCard(FRIDAY);
    }

    private ReviewResponse.ReviewWeekView latestCard(LocalDate today) {
        List<ReviewResponse.ReviewWeekView> weeks = service.weekly(today, 8).weeks();
        assertThat(weeks).isNotEmpty();
        return weeks.get(0);
    }

    @Test
    void returnsEmptyWhenNoActiveGoalAndDoesNotReadCheckIns() {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc(USER_ID, "active"))
                .thenReturn(Optional.empty());

        assertThat(service.weekly(FRIDAY, 8).weeks()).isEmpty();
        verifyNoInteractions(checkInRepository);
    }

    @Test
    void returnsEmptyWhenGoalCreatedAfterLastFullWeek() {
        // 目标创建于本周一之后：既无上一完整周可算，也不出本周的卡
        givenGoal(LocalDate.of(2026, 12, 1), "吃完早饭");

        assertThat(service.weekly(FRIDAY, 8).weeks()).isEmpty();
    }

    @Test
    void returnsCompletedWeeksInDescendingOrderWithoutCurrentWeek() {
        givenGoal();

        List<ReviewResponse.ReviewWeekView> weeks = service.weekly(FRIDAY, 2).weeks();

        assertThat(weeks).hasSize(2);
        assertThat(weeks.get(0).weekStart()).isEqualTo("2026-11-23");
        assertThat(weeks.get(0).weekEnd()).isEqualTo("2026-11-29");
        assertThat(weeks.get(1).weekStart()).isEqualTo("2026-11-16");
        assertThat(weeks.get(1).weekEnd()).isEqualTo("2026-11-22");
        // 进行中的本周（11-30 起）永不出卡
        assertThat(weeks).noneMatch(week -> week.weekStart().equals("2026-11-30"));
    }

    @Test
    void excludesWeekPartialBeforeGoalCreation() {
        // 今天 12-10（周四）：11-30 那周完整落在创建日之后，11-23 那周被创建日切掉一半
        LocalDate today = LocalDate.of(2026, 12, 10);
        givenGoal(LocalDate.of(2026, 11, 25), "吃完早饭");

        List<ReviewResponse.ReviewWeekView> weeks = service.weekly(today, 8).weeks();

        assertThat(weeks).extracting(ReviewResponse.ReviewWeekView::weekStart)
                .containsExactly("2026-11-30")
                .doesNotContain("2026-11-23");
    }

    @Test
    void weeksParamOutOfRangeFallsBackToEight() {
        givenGoal(LocalDate.of(2026, 1, 5), null);

        assertThat(service.weekly(FRIDAY, 0).weeks()).hasSize(8);
        assertThat(service.weekly(FRIDAY, -3).weeks()).hasSize(8);
        assertThat(service.weekly(FRIDAY, 9).weeks()).hasSize(8);
        assertThat(service.weekly(FRIDAY, 2).weeks()).hasSize(2);
    }

    @Test
    void whatHappenedReportsCheckedDaysOnlyWithoutWeekDates() {
        givenGoal();
        checked(LAST_WEEK);
        checked(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));
        checked(LAST_WEEK.plusDays(4));

        ReviewResponse.ReviewWeekView card = latestCard();

        assertThat(card.whatHappened()).isEqualTo("打卡 5 / 7 天");
        assertThat(card.whatHappened()).doesNotContain("11-23").doesNotContain("11-29");
    }

    @Test
    void missedThreeDaysHitsLowAttendance() {
        givenGoal();
        checked(LAST_WEEK);
        checked(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));

        ReviewResponse.ReviewWeekView card = latestCard();

        assertThat(card.ruleHit()).isEqualTo("low_attendance");
        assertThat(card.whatHappened()).isEqualTo("打卡 4 / 7 天");
        assertThat(card.possibleWhy()).isEqualTo("本周只打卡了 4 天，任务量可能还是偏重");
        assertThat(card.tryNext()).isEqualTo("把每天的任务降到 15 秒能完成的最小动作，先保住节奏");
        // 4 天 ≥ 半数，不叠加完成率句
        assertThat(card.tryNext()).doesNotContain("完成率");
    }

    @Test
    void missedTwoDaysDoesNotHitLowAttendance() {
        givenGoal();
        checked(LAST_WEEK);
        checked(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));
        checked(LAST_WEEK.plusDays(4));

        assertThat(latestCard().ruleHit()).isNotEqualTo("low_attendance");
    }

    @Test
    void downgradedMajorityOfCheckedDaysHitsAllDowngraded() {
        givenGoal();
        checkedDowngraded(LAST_WEEK);
        checkedDowngraded(LAST_WEEK.plusDays(1));
        checkedDowngraded(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));
        checked(LAST_WEEK.plusDays(4));

        ReviewResponse.ReviewWeekView card = latestCard();

        assertThat(card.ruleHit()).isEqualTo("all_downgraded");
        assertThat(card.possibleWhy()).isEqualTo("打卡的 5 天里有 3 天用的是最小动作，状态普遍偏紧");
        assertThat(card.tryNext()).isEqualTo("看看是时间不够还是任务太重，挑一个方向调，而不是硬撑完整量");
    }

    @Test
    void downgradedBelowHalfDoesNotHitAllDowngraded() {
        givenGoal();
        checkedDowngraded(LAST_WEEK);
        checkedDowngraded(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));
        checked(LAST_WEEK.plusDays(4));

        // 降级 2/5 未过半、只漏 2 天、无补签：落兜底
        assertThat(latestCard().ruleHit()).isEqualTo("steady");
    }

    @Test
    void twoBackfilledDaysHitMostlyBackfill() {
        givenGoal();
        checkedBackfilled(LAST_WEEK);
        checkedBackfilled(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));
        checked(LAST_WEEK.plusDays(4));

        ReviewResponse.ReviewWeekView card = latestCard();

        assertThat(card.ruleHit()).isEqualTo("mostly_backfill");
        assertThat(card.possibleWhy()).isEqualTo("本周有 2 天是事后补上的，当天可能顾不上记");
        assertThat(card.tryNext()).isEqualTo("把打卡挪到当天必然发生的那件事之后，减少回头补的情况");
    }

    @Test
    void singleBackfilledDayDoesNotHitMostlyBackfill() {
        givenGoal();
        checkedBackfilled(LAST_WEEK);
        checked(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));
        checked(LAST_WEEK.plusDays(4));

        assertThat(latestCard().ruleHit()).isEqualTo("steady");
    }

    @Test
    void lowRateSentenceOverlaysFirstRuleWithoutReplacingIt() {
        givenGoal();
        checked(LAST_WEEK);
        checked(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));

        ReviewResponse.ReviewWeekView card = latestCard();

        // R5 只叠加第三行，不抢占 R1 的归因
        assertThat(card.ruleHit()).isEqualTo("low_attendance");
        assertThat(card.tryNext()).isEqualTo("把每天的任务降到 15 秒能完成的最小动作，先保住节奏"
                + "。本周完成率 43%，比想象中低，先从最容易的一天恢复");
    }

    @Test
    void fullyMissedWeekReportsZeroDaysAndZeroRateOverlay() {
        // 边界：完整周内一天未打卡（0/7）。当前仅在空数据用例中附带出现，三行内容从未被断言。
        givenGoal();

        ReviewResponse.ReviewWeekView card = service.weekly(FRIDAY, 1).weeks().get(0);

        assertThat(card.weekStart()).isEqualTo("2026-11-23");
        assertThat(card.whatHappened()).isEqualTo("打卡 0 / 7 天");
        assertThat(card.ruleHit()).isEqualTo("low_attendance");
        assertThat(card.possibleWhy()).isEqualTo("本周只打卡了 0 天，任务量可能还是偏重");
        // 0*2 < 7 触发 R5 叠加，完成率 0%
        assertThat(card.tryNext()).isEqualTo("把每天的任务降到 15 秒能完成的最小动作，先保住节奏"
                + "。本周完成率 0%，比想象中低，先从最容易的一天恢复");
    }

    @Test
    void lowAttendanceWinsOverBackfill() {
        givenGoal();
        checkedBackfilled(LAST_WEEK);
        checkedBackfilled(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));

        // 同时满足 R1（漏 3 天）与 R4（补签 2 天）时只出 R1
        assertThat(latestCard().ruleHit()).isEqualTo("low_attendance");
    }

    @Test
    void allDowngradedWinsOverMostlyBackfill() {
        givenGoal();
        // 打卡 5 天（漏 2 天，R1 不成立），其中 3 天降级（R2 成立）且 2 天事后补记（R4 成立）
        checkedDowngraded(LAST_WEEK);
        checkedDowngraded(LAST_WEEK.plusDays(1));
        checkedDowngraded(LAST_WEEK.plusDays(2));
        checkedBackfilled(LAST_WEEK.plusDays(3));
        checkedBackfilled(LAST_WEEK.plusDays(4));

        // 按 R1 → R2 → R4 顺序命中即停，因此只出降级过半，不再输出补签
        assertThat(latestCard().ruleHit()).isEqualTo("all_downgraded");
    }

    @Test
    void steadyFallbackHasAllThreeLines() {
        givenGoal();
        for (int day = 0; day < 7; day++) {
            checked(LAST_WEEK.plusDays(day));
        }

        ReviewResponse.ReviewWeekView card = latestCard();

        assertThat(card.ruleHit()).isEqualTo("steady");
        assertThat(card.whatHappened()).isEqualTo("打卡 7 / 7 天");
        assertThat(card.possibleWhy()).isEqualTo("节奏平稳，没看出特别的模式");
        assertThat(card.tryNext()).isEqualTo("保持现在的安排就行，不用加量");
    }

    @Test
    void duplicateRowsForSameDateCountAsOneCheckedDay() {
        givenGoal();
        checked(LAST_WEEK);
        checked(LAST_WEEK);
        checked(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));

        ReviewResponse.ReviewWeekView card = latestCard();

        assertThat(card.whatHappened()).isEqualTo("打卡 4 / 7 天");
        assertThat(card.possibleWhy()).isEqualTo("本周只打卡了 4 天，任务量可能还是偏重");
    }

    @Test
    void eachCompletedWeekGetsItsOwnAttribution() {
        givenGoal();
        // 上一周漏 3 天，更早一周天天打卡
        checked(LAST_WEEK);
        checked(LAST_WEEK.plusDays(1));
        checked(LAST_WEEK.plusDays(2));
        checked(LAST_WEEK.plusDays(3));
        for (int day = 0; day < 7; day++) {
            checked(EARLIER_WEEK.plusDays(day));
        }

        List<ReviewResponse.ReviewWeekView> weeks = service.weekly(FRIDAY, 2).weeks();

        assertThat(weeks.get(0).ruleHit()).isEqualTo("low_attendance");
        assertThat(weeks.get(0).weekStart()).isEqualTo("2026-11-23");
        assertThat(weeks.get(1).ruleHit()).isEqualTo("steady");
        assertThat(weeks.get(1).weekStart()).isEqualTo("2026-11-16");
    }

    @Test
    void outwardLinesNeverUseBannedWords() {
        givenGoal();
        checked(LAST_WEEK);
        checked(LAST_WEEK.plusDays(1));
        checkedDowngraded(EARLIER_WEEK);
        checkedDowngraded(EARLIER_WEEK.plusDays(1));
        checkedDowngraded(EARLIER_WEEK.plusDays(2));
        checkedDowngraded(EARLIER_WEEK.plusDays(3));
        checkedDowngraded(EARLIER_WEEK.plusDays(4));

        List<ReviewResponse.ReviewWeekView> weeks = service.weekly(FRIDAY, 8).weeks();

        assertThat(weeks).isNotEmpty();
        for (ReviewResponse.ReviewWeekView card : weeks) {
            assertThat(List.of(card.whatHappened(), card.possibleWhy(), card.tryNext()))
                    .allSatisfy(line -> assertThat(line)
                            .doesNotContain("漏", "连续", "坚持", "加油", "失败"));
        }
    }

    @Test
    void removedClusterRuleNeverFiresAndAnchorIsNeverEchoed() {
        // 守卫：R3 已删（单周内同一星期几只可能漏一次，判定恒不成立）。
        // 故意给一个有锚点的目标，并让两周都固定漏掉周六、周日，仍不得出现聚集类结论或引用锚点。
        givenGoal(LocalDate.of(2026, 10, 1), "刷完牙");
        for (int week = 0; week < 2; week++) {
            LocalDate monday = LAST_WEEK.minusWeeks(week);
            for (int day = 0; day < 5; day++) {
                checked(monday.plusDays(day));
            }
        }

        List<ReviewResponse.ReviewWeekView> weeks = service.weekly(FRIDAY, 2).weeks();

        assertThat(weeks).hasSize(2);
        for (ReviewResponse.ReviewWeekView card : weeks) {
            assertThat(card.ruleHit()).isNotEqualTo("missed_clustered");
            assertThat(List.of(card.whatHappened(), card.possibleWhy(), card.tryNext()))
                    .allSatisfy(line -> assertThat(line).doesNotContain("刷完牙"));
        }
    }

    @Test
    void reviewDoesNotWriteAnyData() {
        givenGoal();
        checked(LAST_WEEK);

        service.weekly(FRIDAY, 8);

        verify(goalRepository, never()).save(any(Goal.class));
        verify(checkInRepository, never()).save(any(CheckIn.class));
        verify(checkInRepository, never()).delete(any(CheckIn.class));
    }
}
