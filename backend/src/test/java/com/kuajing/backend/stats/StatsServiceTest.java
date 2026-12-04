package com.kuajing.backend.stats;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/homepage-progress-summary：月度口径与已打卡判定口径。
 * 纯 Mockito 单测，"今天"以参数注入固定为 2026-12-15；真实 MySQL 正确性由运行验证任务证明。
 */
class StatsServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);

    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final CheckInRepository checkInRepository = mock(CheckInRepository.class);
    private final StatsService service = new StatsService(goalRepository, checkInRepository);

    private Goal goalCreatedOn(LocalDate createdAt) {
        Goal goal = new Goal();
        goal.setId(1L);
        goal.setUserId("dev-user");
        goal.setTitle("每天背单词");
        goal.setAnchor("吃完早饭");
        goal.setStatus("active");
        goal.setCreatedAt(createdAt.atStartOfDay());
        return goal;
    }

    private CheckIn doneOn(String date, boolean downgraded) {
        CheckIn checkIn = new CheckIn();
        checkIn.setGoalId(1L);
        checkIn.setActualDate(LocalDate.parse(date));
        // 当天记的：recorded_at 与 actual_date 同日，不算补签
        checkIn.setRecordedAt(LocalDate.parse(date).atTime(9, 0));
        checkIn.setIsDowngraded(downgraded);
        checkIn.setStatus("done");
        return checkIn;
    }

    private CheckIn backfilledOn(String date, String recordedOn) {
        CheckIn checkIn = doneOn(date, false);
        checkIn.setRecordedAt(LocalDate.parse(recordedOn).atTime(9, 0));
        return checkIn;
    }

    private StatsResponse.DayCell day(StatsResponse stats, String date) {
        return stats.days().stream()
                .filter(d -> d.date().equals(date))
                .findFirst()
                .orElseThrow(() -> new AssertionError("月历缺少日期 " + date));
    }

    private void stubGoal(Goal goal) {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.ofNullable(goal));
    }

    private void stubDoneRecords(String start, String end, List<CheckIn> records) {
        when(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                eq(1L), eq(LocalDate.parse(start)), eq(LocalDate.parse(end)), eq("done")))
                .thenReturn(records);
    }

    @Test
    void monthMidCreationComputesDueDaysAndRoundedRate() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 10)));
        stubDoneRecords("2026-12-10", "2026-12-15", List.of(
                doneOn("2026-12-10", false),
                doneOn("2026-12-11", false),
                doneOn("2026-12-12", false),
                doneOn("2026-12-13", false)));

        StatsResponse stats = service.getStats(TODAY);

        assertThat(stats.dueDays()).isEqualTo(6);
        assertThat(stats.checkedDays()).isEqualTo(4);
        assertThat(stats.ratePercent()).isEqualTo(67);
        assertThat(stats.days()).hasSize(6);
        assertThat(stats.days().get(0).date()).isEqualTo("2026-12-10");
        assertThat(stats.days().get(0).checkedIn()).isTrue();
        assertThat(stats.days().get(4).date()).isEqualTo("2026-12-14");
        assertThat(stats.days().get(4).checkedIn()).isFalse();
        assertThat(stats.days().get(5).date()).isEqualTo("2026-12-15");
    }

    @Test
    void crossMonthCreationClampsToCurrentMonthStart() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 11, 20)));
        stubDoneRecords("2026-12-01", "2026-12-15", List.of());

        StatsResponse stats = service.getStats(TODAY);

        assertThat(stats.dueDays()).isEqualTo(15);
        assertThat(stats.checkedDays()).isZero();
        assertThat(stats.days()).hasSize(15);
        assertThat(stats.days().get(0).date()).isEqualTo("2026-12-01");
        verify(checkInRepository).findByGoalIdAndActualDateBetweenAndStatus(
                1L, LocalDate.of(2026, 12, 1), TODAY, "done");
    }

    @Test
    void createdTodayYieldsSingleCell() {
        stubGoal(goalCreatedOn(TODAY));
        stubDoneRecords("2026-12-15", "2026-12-15", List.of());

        StatsResponse stats = service.getStats(TODAY);

        assertThat(stats.dueDays()).isEqualTo(1);
        assertThat(stats.checkedDays()).isZero();
        assertThat(stats.ratePercent()).isZero();
        assertThat(stats.days()).hasSize(1);
        assertThat(stats.days().get(0).date()).isEqualTo("2026-12-15");
    }

    @Test
    void noActiveGoalReturnsEmptyStats() {
        stubGoal(null);

        StatsResponse stats = service.getStats(TODAY);

        assertThat(stats.ratePercent()).isZero();
        assertThat(stats.checkedDays()).isZero();
        assertThat(stats.dueDays()).isZero();
        assertThat(stats.days()).isEmpty();
    }

    @Test
    void downgradedDoneCountsAsCheckedIn() {
        stubGoal(goalCreatedOn(TODAY));
        stubDoneRecords("2026-12-15", "2026-12-15", List.of(doneOn("2026-12-15", true)));

        StatsResponse stats = service.getStats(TODAY);

        assertThat(stats.checkedDays()).isEqualTo(1);
        assertThat(stats.ratePercent()).isEqualTo(100);
        assertThat(stats.days().get(0).checkedIn()).isTrue();
    }

    @Test
    void duplicateSameDayRecordsCountOnce() {
        stubGoal(goalCreatedOn(TODAY));
        stubDoneRecords("2026-12-15", "2026-12-15", List.of(
                doneOn("2026-12-15", false),
                doneOn("2026-12-15", false)));

        StatsResponse stats = service.getStats(TODAY);

        assertThat(stats.checkedDays()).isEqualTo(1);
        assertThat(stats.ratePercent()).isEqualTo(100);
    }

    @Test
    void onlyDoneRecordsAreCounted() {
        stubGoal(goalCreatedOn(TODAY));
        stubDoneRecords("2026-12-15", "2026-12-15", List.of());

        StatsResponse stats = service.getStats(TODAY);

        assertThat(stats.checkedDays()).isZero();
        assertThat(stats.days().get(0).checkedIn()).isFalse();
        verify(checkInRepository).findByGoalIdAndActualDateBetweenAndStatus(1L, TODAY, TODAY, "done");
    }

    @Test
    void sameDayCheckInIsNotMarkedBackfilled() {
        stubGoal(goalCreatedOn(TODAY));
        stubDoneRecords("2026-12-15", "2026-12-15", List.of(doneOn("2026-12-15", false)));

        StatsResponse stats = service.getStats(TODAY);

        assertThat(day(stats, "2026-12-15").checkedIn()).isTrue();
        assertThat(day(stats, "2026-12-15").backfilled()).isFalse();
    }

    @Test
    void backfilledDayIsMarkedAndStillCountsAsChecked() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 10)));
        stubDoneRecords("2026-12-10", "2026-12-15", List.of(
                backfilledOn("2026-12-12", "2026-12-15")));

        StatsResponse stats = service.getStats(TODAY);

        assertThat(stats.checkedDays()).isEqualTo(1);
        assertThat(day(stats, "2026-12-12").checkedIn()).isTrue();
        assertThat(day(stats, "2026-12-12").backfilled()).isTrue();
        assertThat(day(stats, "2026-12-11").checkedIn()).isFalse();
        assertThat(day(stats, "2026-12-11").backfilled()).isFalse();
    }

    @Test
    void mainGoalSelectionMatchesTodayFocusCriteria() {
        stubGoal(goalCreatedOn(TODAY));
        stubDoneRecords("2026-12-15", "2026-12-15", List.of());

        service.getStats(TODAY);

        verify(goalRepository).findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active");
    }
}
