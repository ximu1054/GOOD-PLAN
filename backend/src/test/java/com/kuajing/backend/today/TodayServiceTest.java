package com.kuajing.backend.today;

import java.time.LocalDate;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对应 specs/homepage-today-focus：主目标选取口径与今日状态口径。
 * 纯 Mockito 单测，不依赖数据库；真实 MySQL 正确性由运行验证任务证明。
 */
class TodayServiceTest {

    private final GoalRepository goalRepository = mock(GoalRepository.class);
    private final CheckInRepository checkInRepository = mock(CheckInRepository.class);
    private final TodayService service = new TodayService(goalRepository, checkInRepository);

    private Goal goal(Long id, String title, String anchor) {
        Goal goal = new Goal();
        goal.setId(id);
        goal.setUserId("dev-user");
        goal.setTitle(title);
        goal.setAnchor(anchor);
        goal.setStatus("active");
        return goal;
    }

    private CheckIn checkIn(boolean downgraded) {
        CheckIn checkIn = new CheckIn();
        checkIn.setGoalId(1L);
        checkIn.setActualDate(LocalDate.now());
        checkIn.setIsDowngraded(downgraded);
        checkIn.setStatus("done");
        return checkIn;
    }

    private void stubGoal(Goal goal) {
        when(goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active"))
                .thenReturn(Optional.ofNullable(goal));
    }

    private void stubTodayCheckIn(CheckIn checkIn) {
        when(checkInRepository.findByGoalIdAndActualDateAndStatus(eq(1L), any(LocalDate.class), eq("done")))
                .thenReturn(Optional.ofNullable(checkIn));
    }

    @Test
    void mainGoalIsEarliestActiveGoalOfDevUser() {
        stubGoal(goal(1L, "每天背单词", "吃完早饭"));
        stubTodayCheckIn(null);

        TodayResponse response = service.getToday();

        assertThat(response).isNotNull();
        assertThat(response.goal().title()).isEqualTo("每天背单词");
        assertThat(response.goal().anchor()).isEqualTo("吃完早饭");
        verify(goalRepository).findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active");
    }

    @Test
    void noActiveGoalReturnsNullGoalAndFalseToday() {
        stubGoal(null);

        TodayResponse response = service.getToday();

        assertThat(response).isNotNull();
        assertThat(response.goal()).isNull();
        assertThat(response.today().checkedIn()).isFalse();
        assertThat(response.today().downgraded()).isFalse();
    }

    @Test
    void noCheckInTodayReturnsUnchecked() {
        stubGoal(goal(1L, "每天背单词", "吃完早饭"));
        stubTodayCheckIn(null);

        TodayResponse response = service.getToday();

        assertThat(response).isNotNull();
        assertThat(response.today().checkedIn()).isFalse();
        assertThat(response.today().downgraded()).isFalse();
    }

    @Test
    void doneTodayReturnsCheckedInNotDowngraded() {
        stubGoal(goal(1L, "每天背单词", "吃完早饭"));
        stubTodayCheckIn(checkIn(false));

        TodayResponse response = service.getToday();

        assertThat(response).isNotNull();
        assertThat(response.today().checkedIn()).isTrue();
        assertThat(response.today().downgraded()).isFalse();
    }

    @Test
    void downgradedDoneReturnsCheckedInAndDowngraded() {
        stubGoal(goal(1L, "每天背单词", "吃完早饭"));
        stubTodayCheckIn(checkIn(true));

        TodayResponse response = service.getToday();

        assertThat(response).isNotNull();
        assertThat(response.today().checkedIn()).isTrue();
        assertThat(response.today().downgraded()).isTrue();
    }

    @Test
    void skippedRecordDoesNotCountAsCheckedIn() {
        stubGoal(goal(1L, "每天背单词", "吃完早饭"));
        stubTodayCheckIn(null);

        TodayResponse response = service.getToday();

        assertThat(response).isNotNull();
        assertThat(response.today().checkedIn()).isFalse();
        verify(checkInRepository).findByGoalIdAndActualDateAndStatus(1L, LocalDate.now(), "done");
    }
}