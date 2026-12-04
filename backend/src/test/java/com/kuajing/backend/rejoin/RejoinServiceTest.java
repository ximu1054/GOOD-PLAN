package com.kuajing.backend.rejoin;

import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/homepage-rejoin-banner：断签判定口径。
 * 纯 Mockito 单测，不依赖数据库；真实 MySQL 正确性由运行验证任务证明。
 */
class RejoinServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);

    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final CheckInRepository checkInRepository = mock(CheckInRepository.class);
    private final RejoinService service = new RejoinService(goalRepository, checkInRepository);

    private void stubGoal(Goal goal) {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.ofNullable(goal));
    }

    private Goal goalCreatedOn(LocalDate createdAt) {
        Goal goal = new Goal();
        goal.setId(1L);
        goal.setUserId("dev-user");
        goal.setTitle("每天读 10 分钟英语");
        goal.setStatus("active");
        goal.setCreatedAt(createdAt.atStartOfDay());
        return goal;
    }

    private void stubLastDone(CheckIn checkIn) {
        when(checkInRepository.findFirstByGoalIdAndStatusOrderByActualDateDesc(1L, "done"))
                .thenReturn(Optional.ofNullable(checkIn));
    }

    private CheckIn doneOn(LocalDate date) {
        CheckIn checkIn = new CheckIn();
        checkIn.setGoalId(1L);
        checkIn.setActualDate(date);
        checkIn.setIsDowngraded(false);
        checkIn.setStatus("done");
        return checkIn;
    }

    @Test
    void brokenWhenMissedTwoDays() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1)));
        stubLastDone(doneOn(LocalDate.of(2026, 12, 13)));

        RejoinResponse response = service.getRejoin(TODAY);

        assertThat(response.broken()).isTrue();
        assertThat(response.missedDays()).isEqualTo(2);
        assertThat(response.lastCheckInDate()).isEqualTo("2026-12-13");
    }

    @Test
    void notBrokenWhenMissedOneDay() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1)));
        stubLastDone(doneOn(LocalDate.of(2026, 12, 14)));

        RejoinResponse response = service.getRejoin(TODAY);

        assertThat(response.broken()).isFalse();
        assertThat(response.missedDays()).isEqualTo(1);
    }

    @Test
    void notBrokenWhenCheckedInToday() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 1)));
        stubLastDone(doneOn(TODAY));

        RejoinResponse response = service.getRejoin(TODAY);

        assertThat(response.broken()).isFalse();
        assertThat(response.missedDays()).isZero();
        assertThat(response.lastCheckInDate()).isEqualTo("2026-12-15");
    }

    @Test
    void brokenSinceCreationWhenNeverCheckedIn() {
        stubGoal(goalCreatedOn(LocalDate.of(2026, 12, 11)));
        stubLastDone(null);

        RejoinResponse response = service.getRejoin(TODAY);

        assertThat(response.broken()).isTrue();
        assertThat(response.missedDays()).isEqualTo(5);
        assertThat(response.lastCheckInDate()).isNull();
    }

    @Test
    void notBrokenWhenGoalCreatedToday() {
        stubGoal(goalCreatedOn(TODAY));
        stubLastDone(null);

        RejoinResponse response = service.getRejoin(TODAY);

        assertThat(response.broken()).isFalse();
        assertThat(response.missedDays()).isEqualTo(1);
    }

    @Test
    void notBrokenWhenNoActiveGoal() {
        stubGoal(null);

        RejoinResponse response = service.getRejoin(TODAY);

        assertThat(response.broken()).isFalse();
        assertThat(response.missedDays()).isZero();
        assertThat(response.lastCheckInDate()).isNull();
    }
}
