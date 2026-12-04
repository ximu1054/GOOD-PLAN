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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/homepage-progress-tab：整月月历、按周趋势与 weeks 参数。
 * 真实 StatsService + mock 两个 Repository，"今天"以参数注入固定为 2026-12-15（周二）。
 */
class ProgressServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);

    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final CheckInRepository checkInRepository = mock(CheckInRepository.class);
    private final StatsService statsService = new StatsService(goalRepository, checkInRepository);
    private final ProgressService service = new ProgressService(goalRepository, checkInRepository, statsService);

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

    private void stubGoal(Goal goal) {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.ofNullable(goal));
    }

    private void stubNoDoneRecords() {
        when(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                anyLong(), any(LocalDate.class), any(LocalDate.class), eq("done")))
                .thenReturn(List.of());
    }

    private void stubDoneRecords(String start, String end, List<CheckIn> records) {
        when(checkInRepository.findByGoalIdAndActualDateBetweenAndStatus(
                eq(1L), eq(LocalDate.parse(start)), eq(LocalDate.parse(end)), eq("done")))
                .thenReturn(records);
    }

    private ProgressResponse.MonthDay day(ProgressResponse response, String date) {
        return response.month().days().stream()
                .filter(d -> d.date().equals(date))
                .findFirst()
                .orElseThrow(() -> new AssertionError("月历缺少日期 " + date));
    }

    @Test
    void monthMidCreationMarksDueDaysAndKeepsMonthStats() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 10)));
        stubNoDoneRecords();
        stubDoneRecords("2026-12-10", "2026-12-15", List.of(
                doneOn("2026-12-10", false),
                doneOn("2026-12-11", false),
                doneOn("2026-12-12", false),
                doneOn("2026-12-13", false)));

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(response.month().month()).isEqualTo("2026-12");
        assertThat(response.month().dueDays()).isEqualTo(6);
        assertThat(response.month().checkedDays()).isEqualTo(4);
        assertThat(response.month().ratePercent()).isEqualTo(67);
        assertThat(response.month().days()).hasSize(31);
        assertThat(response.month().days().get(0).date()).isEqualTo("2026-12-01");
        assertThat(response.month().days().get(30).date()).isEqualTo("2026-12-31");
        assertThat(day(response, "2026-12-09").due()).isFalse();
        assertThat(day(response, "2026-12-10").due()).isTrue();
        assertThat(day(response, "2026-12-10").checkedIn()).isTrue();
        assertThat(day(response, "2026-12-14").checkedIn()).isFalse();
        assertThat(day(response, "2026-12-15").due()).isTrue();
        assertThat(day(response, "2026-12-16").due()).isFalse();
    }

    @Test
    void crossMonthCreationClampsMonthStartAndKeepsWholeMonthGrid() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 11, 20)));
        stubNoDoneRecords();

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(response.month().dueDays()).isEqualTo(15);
        assertThat(response.month().days()).hasSize(31);
        assertThat(day(response, "2026-12-01").due()).isTrue();
        verify(checkInRepository).findByGoalIdAndActualDateBetweenAndStatus(
                1L, LocalDate.of(2026, 12, 1), TODAY, "done");
    }

    @Test
    void oldGoalReturnsEightWeeklyPointsEndingThisWeek() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 9, 1)));
        stubNoDoneRecords();

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(response.trend()).hasSize(8);
        assertThat(response.trend().get(0).weekStart()).isEqualTo("2026-10-26");
        assertThat(response.trend().get(7).weekStart()).isEqualTo("2026-12-14");
        assertThat(response.trend().get(6).dueDays()).isEqualTo(7);
        assertThat(response.trend().get(7).dueDays()).isEqualTo(2);
    }

    @Test
    void goalCreatedFourWeeksAgoSkipsWeeksBeforeCreation() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 11, 17)));
        stubNoDoneRecords();

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(response.trend()).hasSize(5);
        assertThat(response.trend().get(0).weekStart()).isEqualTo("2026-11-16");
        assertThat(response.trend().get(0).dueDays()).isEqualTo(6);
    }

    @Test
    void weeksParamControlsTrendWindowAndFallsBackWhenOutOfRange() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 9, 1)));
        stubNoDoneRecords();

        assertThat(service.getProgress(TODAY, 12).trend()).hasSize(12);
        assertThat(service.getProgress(TODAY, 0).trend()).hasSize(8);
        assertThat(service.getProgress(TODAY, 53).trend()).hasSize(8);
    }

    @Test
    void noActiveGoalReturnsEmptyProgress() {
        stubGoal(null);

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(response.month().month()).isEqualTo("2026-12");
        assertThat(response.month().ratePercent()).isZero();
        assertThat(response.month().checkedDays()).isZero();
        assertThat(response.month().dueDays()).isZero();
        assertThat(response.month().days()).isEmpty();
        assertThat(response.trend()).isEmpty();
    }

    @Test
    void downgradedDoneCountsAsCheckedIn() {
        stubGoal(goalCreatedOn(TODAY));
        stubNoDoneRecords();
        stubDoneRecords("2026-12-15", "2026-12-15", List.of(doneOn("2026-12-15", true)));

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(day(response, "2026-12-15").checkedIn()).isTrue();
        assertThat(response.month().checkedDays()).isEqualTo(1);
        assertThat(response.month().ratePercent()).isEqualTo(100);
    }

    @Test
    void duplicateSameDayRecordsCountOnce() {
        stubGoal(goalCreatedOn(TODAY));
        stubNoDoneRecords();
        stubDoneRecords("2026-12-15", "2026-12-15", List.of(
                doneOn("2026-12-15", false),
                doneOn("2026-12-15", false)));

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(response.month().checkedDays()).isEqualTo(1);
        assertThat(response.month().ratePercent()).isEqualTo(100);
        assertThat(response.trend()).hasSize(1);
        assertThat(response.trend().get(0).checkedDays()).isEqualTo(1);
    }

    @Test
    void onlyDoneRecordsCountAsCheckedIn() {
        stubGoal(goalCreatedOn(TODAY));
        stubNoDoneRecords();

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(day(response, "2026-12-15").checkedIn()).isFalse();
        assertThat(response.month().checkedDays()).isZero();
        assertThat(response.trend()).hasSize(1);
        assertThat(response.trend().get(0).ratePercent()).isZero();
    }

    @Test
    void sameDayCheckInIsNotMarkedBackfilled() {
        stubGoal(goalCreatedOn(TODAY));
        stubNoDoneRecords();
        stubDoneRecords("2026-12-15", "2026-12-15", List.of(doneOn("2026-12-15", false)));

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(day(response, "2026-12-15").checkedIn()).isTrue();
        assertThat(day(response, "2026-12-15").backfilled()).isFalse();
    }

    @Test
    void backfilledDayIsMarkedInMonthGrid() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 10)));
        stubNoDoneRecords();
        stubDoneRecords("2026-12-10", "2026-12-15", List.of(
                backfilledOn("2026-12-12", "2026-12-15")));

        ProgressResponse response = service.getProgress(TODAY, 8);

        assertThat(response.month().checkedDays()).isEqualTo(1);
        assertThat(day(response, "2026-12-12").checkedIn()).isTrue();
        assertThat(day(response, "2026-12-12").backfilled()).isTrue();
        assertThat(day(response, "2026-12-11").checkedIn()).isFalse();
        assertThat(day(response, "2026-12-11").backfilled()).isFalse();
        assertThat(day(response, "2026-12-20").due()).isFalse();
        assertThat(day(response, "2026-12-20").backfilled()).isFalse();
    }

    @Test
    void mainGoalSelectionMatchesTodayFocusCriteria() {
        stubGoal(goalCreatedOn(TODAY));
        stubNoDoneRecords();

        service.getProgress(TODAY, 8);

        verify(goalRepository).findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active");
    }
}
