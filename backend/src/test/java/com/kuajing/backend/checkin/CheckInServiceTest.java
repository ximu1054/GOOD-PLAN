package com.kuajing.backend.checkin;

import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;
import com.kuajing.backend.today.TodayResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/homepage-checkin-action：写入字段、降级标记、同日覆盖、无目标 409；
 * 以及补签端点的六个分支（成功 / 今天 / 未来 / 早于创建日 / 已有记录 / 无目标）。
 * 纯 Mockito 单测，不依赖数据库；真实 MySQL 覆盖语义由运行验证任务证明。
 */
class CheckInServiceTest {

    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final CheckInRepository checkInRepository = mock(CheckInRepository.class);
    private final CheckInService service = new CheckInService(goalRepository, checkInRepository);

    private Goal goal() {
        Goal goal = new Goal();
        goal.setId(1L);
        goal.setUserId("dev-user");
        goal.setTitle("每天背单词");
        goal.setStatus("active");
        goal.setCreatedAt(LocalDate.now().minusDays(30).atStartOfDay());
        return goal;
    }

    private Goal goalCreatedOn(LocalDate createdDate) {
        Goal goal = goal();
        goal.setCreatedAt(createdDate.atStartOfDay());
        return goal;
    }

    private void stubGoal(Goal goal) {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.ofNullable(goal));
    }

    private void stubTodayRecord(CheckIn record) {
        when(checkInRepository.findByGoalIdAndActualDate(eq(1L), any(LocalDate.class)))
                .thenReturn(Optional.ofNullable(record));
    }

    private void stubDoneRecord(LocalDate date, CheckIn record) {
        when(checkInRepository.findByGoalIdAndActualDateAndStatus(eq(1L), eq(date), eq("done")))
                .thenReturn(Optional.ofNullable(record));
    }

    private void assertRejectedWith(HttpStatus expected, Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(expected));
    }

    private CheckIn captureSaved() {
        ArgumentCaptor<CheckIn> captor = ArgumentCaptor.forClass(CheckIn.class);
        verify(checkInRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void normalCheckInWritesTodayDoneRecord() {
        stubGoal(goal());
        stubTodayRecord(null);

        TodayResponse.TodayView result = service.checkIn(false);

        assertThat(result).isNotNull();
        assertThat(result.checkedIn()).isTrue();
        assertThat(result.downgraded()).isFalse();
        CheckIn saved = captureSaved();
        assertThat(saved.getGoalId()).isEqualTo(1L);
        assertThat(saved.getActualDate()).isEqualTo(LocalDate.now());
        assertThat(saved.getStatus()).isEqualTo("done");
        assertThat(saved.getIsDowngraded()).isFalse();
        assertThat(saved.getRecordedAt()).isNotNull();
    }

    @Test
    void downgradedCheckInMarksRecordDowngraded() {
        stubGoal(goal());
        stubTodayRecord(null);

        TodayResponse.TodayView result = service.checkIn(true);

        assertThat(result).isNotNull();
        assertThat(result.checkedIn()).isTrue();
        assertThat(result.downgraded()).isTrue();
        assertThat(captureSaved().getIsDowngraded()).isTrue();
    }

    @Test
    void repeatCheckInUpdatesExistingRecordInsteadOfInserting() {
        stubGoal(goal());
        CheckIn existing = new CheckIn();
        existing.setId(9L);
        existing.setGoalId(1L);
        existing.setActualDate(LocalDate.now());
        existing.setIsDowngraded(false);
        existing.setStatus("done");
        stubTodayRecord(existing);

        TodayResponse.TodayView result = service.checkIn(true);

        assertThat(result).isNotNull();
        assertThat(result.downgraded()).isTrue();
        CheckIn saved = captureSaved();
        assertThat(saved.getId()).isEqualTo(9L);
        assertThat(saved.getIsDowngraded()).isTrue();
        assertThat(saved.getStatus()).isEqualTo("done");
        assertThat(saved.getRecordedAt()).isNotNull();
    }

    @Test
    void noActiveGoalThrowsConflict() {
        stubGoal(null);

        assertThatThrownBy(() -> service.checkIn(false))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    // ---- 补签 ----

    @Test
    void backfillPastDayWritesDoneRecordForThatDay() {
        LocalDate target = LocalDate.now().minusDays(3);
        stubGoal(goal());
        stubDoneRecord(target, null);

        BackfillResponse result = service.backfill(target);

        assertThat(result.date()).isEqualTo(target);
        assertThat(result.backfilled()).isTrue();
        CheckIn saved = captureSaved();
        assertThat(saved.getId()).isNull();
        assertThat(saved.getGoalId()).isEqualTo(1L);
        assertThat(saved.getActualDate()).isEqualTo(target);
        assertThat(saved.getStatus()).isEqualTo("done");
        assertThat(saved.getIsDowngraded()).isFalse();
        assertThat(saved.getRecordedAt().toLocalDate()).isEqualTo(LocalDate.now());
    }

    @Test
    void backfillTodayIsRejected() {
        stubGoal(goal());

        assertRejectedWith(HttpStatus.BAD_REQUEST, () -> service.backfill(LocalDate.now()));
        verify(checkInRepository, never()).save(any(CheckIn.class));
    }

    @Test
    void backfillFutureIsRejected() {
        stubGoal(goal());

        assertRejectedWith(HttpStatus.BAD_REQUEST, () -> service.backfill(LocalDate.now().plusDays(1)));
        verify(checkInRepository, never()).save(any(CheckIn.class));
    }

    @Test
    void backfillBeforeGoalCreationIsRejected() {
        LocalDate createdDate = LocalDate.now().minusDays(5);
        stubGoal(goalCreatedOn(createdDate));

        assertRejectedWith(HttpStatus.BAD_REQUEST, () -> service.backfill(createdDate.minusDays(1)));
        verify(checkInRepository, never()).save(any(CheckIn.class));
    }

    @Test
    void backfillExistingDoneRecordThrowsConflictWithoutOverwrite() {
        LocalDate target = LocalDate.now().minusDays(2);
        stubGoal(goal());
        CheckIn existing = new CheckIn();
        existing.setId(9L);
        existing.setGoalId(1L);
        existing.setActualDate(target);
        existing.setStatus("done");
        stubDoneRecord(target, existing);

        assertRejectedWith(HttpStatus.CONFLICT, () -> service.backfill(target));
        verify(checkInRepository, never()).save(any(CheckIn.class));
    }

    @Test
    void backfillWithoutActiveGoalThrowsConflict() {
        stubGoal(null);

        assertRejectedWith(HttpStatus.CONFLICT, () -> service.backfill(LocalDate.now().minusDays(1)));
        verify(checkInRepository, never()).save(any(CheckIn.class));
    }
}