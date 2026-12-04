package com.kuajing.backend.stats;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

/**
 * 当月完成率与迷你热力图统计，对应 specs/homepage-progress-summary。
 * 主目标选取与 TodayService 同口径（dev-user 的 active 目标中创建最早者）；
 * 应打卡区间 = max(目标创建日, 当月 1 日) 至今天（含两端）；已打卡按 actual_date 去重的 done 记录。
 * 是否补签由 recorded_at 日期晚于 actual_date 判定，只影响展示，不改变任何计数。
 */
@Service
public class StatsService {

    private final GoalRepository goalRepository;
    private final CheckInRepository checkInRepository;

    public StatsService(GoalRepository goalRepository, CheckInRepository checkInRepository) {
        this.goalRepository = goalRepository;
        this.checkInRepository = checkInRepository;
    }

    public StatsResponse getStats() {
        return getStats(LocalDate.now());
    }

    StatsResponse getStats(LocalDate today) {
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
                .orElse(null);
        return getStats(goal, today);
    }

    /** goal 为 null 时返回空统计；月度口径与 homepage-progress-summary 完全一致。 */
    StatsResponse getStats(Goal goal, LocalDate today) {
        if (goal == null) {
            return new StatsResponse(0, 0, 0, List.of());
        }
        LocalDate start = goal.getCreatedAt().toLocalDate();
        LocalDate monthStart = today.withDayOfMonth(1);
        if (start.isBefore(monthStart)) {
            start = monthStart;
        }
        Set<LocalDate> doneDates = new HashSet<>();
        Set<LocalDate> backfilledDates = new HashSet<>();
        for (CheckIn checkIn : checkInRepository
                .findByGoalIdAndActualDateBetweenAndStatus(goal.getId(), start, today, "done")) {
            doneDates.add(checkIn.getActualDate());
            if (isBackfilled(checkIn)) {
                backfilledDates.add(checkIn.getActualDate());
            }
        }
        int dueDays = (int) java.time.temporal.ChronoUnit.DAYS.between(start, today) + 1;
        int checkedDays = doneDates.size();
        int ratePercent = Math.round(checkedDays * 100f / dueDays);
        List<StatsResponse.DayCell> days = start.datesUntil(today.plusDays(1))
                .map(date -> new StatsResponse.DayCell(date.toString(), doneDates.contains(date),
                        backfilledDates.contains(date)))
                .toList();
        return new StatsResponse(ratePercent, checkedDays, dueDays, days);
    }

    /** 补签 = 记录时间落在实际日期之后；recorded_at 与 actual_date 同日不算。 */
    private static boolean isBackfilled(CheckIn checkIn) {
        return checkIn.getRecordedAt().toLocalDate().isAfter(checkIn.getActualDate());
    }
}
