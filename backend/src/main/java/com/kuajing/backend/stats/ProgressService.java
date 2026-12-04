package com.kuajing.backend.stats;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

/**
 * 进度 tab 完整页数据：整月月历热力图 + 按周完成率趋势，对应 specs/homepage-progress-tab。
 * 月度数字复用 StatsService，保证与今日 tab 同口径；趋势按周一起始切片，不补零周。
 */
@Service
public class ProgressService {

    private final GoalRepository goalRepository;
    private final CheckInRepository checkInRepository;
    private final StatsService statsService;

    public ProgressService(GoalRepository goalRepository, CheckInRepository checkInRepository,
            StatsService statsService) {
        this.goalRepository = goalRepository;
        this.checkInRepository = checkInRepository;
        this.statsService = statsService;
    }

    public ProgressResponse getProgress(int weeks) {
        return getProgress(LocalDate.now(), weeks);
    }

    ProgressResponse getProgress(LocalDate today, int weeks) {
        int normalizedWeeks = (weeks >= 1 && weeks <= 52) ? weeks : 8;
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
                .orElse(null);
        YearMonth yearMonth = YearMonth.from(today);
        if (goal == null) {
            return new ProgressResponse(
                    new ProgressResponse.MonthHeatmap(yearMonth.toString(), 0, 0, 0, List.of()), List.of());
        }

        LocalDate goalStart = goal.getCreatedAt().toLocalDate();
        StatsResponse monthStats = statsService.getStats(goal, today);
        Set<LocalDate> monthChecked = new HashSet<>();
        Set<LocalDate> monthBackfilled = new HashSet<>();
        for (StatsResponse.DayCell cell : monthStats.days()) {
            if (cell.checkedIn()) {
                monthChecked.add(LocalDate.parse(cell.date()));
            }
            if (cell.backfilled()) {
                monthBackfilled.add(LocalDate.parse(cell.date()));
            }
        }

        LocalDate monthStart = yearMonth.atDay(1);
        LocalDate monthEnd = yearMonth.atEndOfMonth();
        List<ProgressResponse.MonthDay> days = monthStart.datesUntil(monthEnd.plusDays(1))
                .map(date -> {
                    boolean due = !date.isBefore(goalStart) && !date.isAfter(today);
                    return new ProgressResponse.MonthDay(date.toString(), due,
                            due && monthChecked.contains(date), due && monthBackfilled.contains(date));
                })
                .toList();

        LocalDate currentWeekStart = today.minusDays(today.getDayOfWeek().getValue() - 1L);
        LocalDate earliestWeekStart = currentWeekStart.minusWeeks(normalizedWeeks - 1L);
        LocalDate trendQueryStart = earliestWeekStart.isBefore(goalStart) ? goalStart : earliestWeekStart;
        Set<LocalDate> trendDone = queryDoneDates(goal.getId(), trendQueryStart, today);

        List<ProgressResponse.WeekPoint> trend = new ArrayList<>();
        for (LocalDate weekStart = earliestWeekStart; !weekStart.isAfter(currentWeekStart);
                weekStart = weekStart.plusWeeks(1)) {
            LocalDate start = weekStart.isBefore(goalStart) ? goalStart : weekStart;
            LocalDate end = weekStart.plusDays(6).isAfter(today) ? today : weekStart.plusDays(6);
            if (start.isAfter(end)) {
                continue;
            }
            int dueDays = (int) ChronoUnit.DAYS.between(start, end) + 1;
            int checkedDays = (int) trendDone.stream()
                    .filter(date -> !date.isBefore(start) && !date.isAfter(end))
                    .count();
            trend.add(new ProgressResponse.WeekPoint(weekStart.toString(),
                    Math.round(checkedDays * 100f / dueDays), checkedDays, dueDays));
        }

        return new ProgressResponse(
                new ProgressResponse.MonthHeatmap(yearMonth.toString(), monthStats.ratePercent(),
                        monthStats.checkedDays(), monthStats.dueDays(), days),
                trend);
    }

    private Set<LocalDate> queryDoneDates(Long goalId, LocalDate start, LocalDate end) {
        Set<LocalDate> dates = new HashSet<>();
        for (CheckIn checkIn : checkInRepository
                .findByGoalIdAndActualDateBetweenAndStatus(goalId, start, end, "done")) {
            dates.add(checkIn.getActualDate());
        }
        return dates;
    }
}
