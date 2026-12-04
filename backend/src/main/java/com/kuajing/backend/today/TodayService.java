package com.kuajing.backend.today;

import java.time.LocalDate;

import org.springframework.stereotype.Service;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

/**
 * 今日焦点区查询，对应 specs/homepage-today-focus。
 * 主目标 = dev-user 的 active 目标中创建最早者；今日状态按当日 done 记录判定。
 */
@Service
public class TodayService {

    private final GoalRepository goalRepository;
    private final CheckInRepository checkInRepository;

    public TodayService(GoalRepository goalRepository, CheckInRepository checkInRepository) {
        this.goalRepository = goalRepository;
        this.checkInRepository = checkInRepository;
    }

    public TodayResponse getToday() {
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
                .orElse(null);
        if (goal == null) {
            return new TodayResponse(null, new TodayResponse.TodayView(false, false));
        }
        CheckIn checkIn = checkInRepository
                .findByGoalIdAndActualDateAndStatus(goal.getId(), LocalDate.now(), "done")
                .orElse(null);
        boolean checkedIn = checkIn != null;
        boolean downgraded = checkedIn && Boolean.TRUE.equals(checkIn.getIsDowngraded());
        return new TodayResponse(
                new TodayResponse.GoalView(goal.getTitle(), goal.getAnchor()),
                new TodayResponse.TodayView(checkedIn, downgraded));
    }
}