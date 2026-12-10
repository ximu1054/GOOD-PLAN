package com.kuajing.backend.nudge;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

/**
 * 低干预提醒规则引擎，对应 specs/homepage-nudge-card。
 * 主目标选取与 Today/Stats/Rejoin 同口径；应打卡区间 = 目标创建日至今天（含两端）。
 * 命中即提前一天轻推；当天去重靠 nudge 记录，用户「知道了」置 dismissed。
 */
@Service
public class NudgeService {

    private static final String TYPE = "high_risk_alert";
    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_SHOWN = "shown";
    private static final String STATUS_DISMISSED = "dismissed";
    private static final int WEEKDAY_MIN_SAMPLE = 2;
    private static final int RECENT_WINDOW_DAYS = 7;
    private static final int RECENT_MISSED_THRESHOLD = 3;

    private final GoalRepository goalRepository;
    private final CheckInRepository checkInRepository;
    private final NudgeRepository nudgeRepository;
    private final UserSettingsRepository userSettingsRepository;

    public NudgeService(GoalRepository goalRepository, CheckInRepository checkInRepository,
            NudgeRepository nudgeRepository, UserSettingsRepository userSettingsRepository) {
        this.goalRepository = goalRepository;
        this.checkInRepository = checkInRepository;
        this.nudgeRepository = nudgeRepository;
        this.userSettingsRepository = userSettingsRepository;
    }

    public NudgeResponse getNudge() {
        return getNudge(LocalDate.now());
    }

    NudgeResponse getNudge(LocalDate today) {
        if (!isEnabled()) {
            return new NudgeResponse(false, null);
        }
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
                .orElse(null);
        if (goal == null) {
            return new NudgeResponse(true, null);
        }

        Optional<Nudge> todayNudge = findTodayNudge(goal.getId(), today);
        if (todayNudge.isPresent()) {
            Nudge existing = todayNudge.get();
            if (STATUS_DISMISSED.equals(existing.getStatus())) {
                return new NudgeResponse(true, null);
            }
            if (STATUS_PENDING.equals(existing.getStatus())) {
                existing.setStatus(STATUS_SHOWN);
                nudgeRepository.save(existing);
            }
            return new NudgeResponse(true, new NudgeResponse.NudgeView(existing.getContent(), existing.getRuleHit()));
        }

        String ruleHit = detectRuleHit(goal, today);
        if (ruleHit == null) {
            return new NudgeResponse(true, null);
        }

        Nudge nudge = new Nudge();
        nudge.setGoalId(goal.getId());
        nudge.setType(TYPE);
        nudge.setContent(buildContent(ruleHit, today.plusDays(1), goal.getMiniAction()));
        nudge.setTriggeredAt(LocalDateTime.now());
        nudge.setStatus(STATUS_PENDING);
        nudge.setRuleHit(ruleHit);
        nudgeRepository.save(nudge);
        nudge.setStatus(STATUS_SHOWN);
        nudgeRepository.save(nudge);
        return new NudgeResponse(true, new NudgeResponse.NudgeView(nudge.getContent(), nudge.getRuleHit()));
    }

    public void dismiss() {
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
                .orElse(null);
        if (goal == null) {
            return;
        }
        findTodayNudge(goal.getId(), LocalDate.now()).ifPresent(nudge -> {
            if (!STATUS_DISMISSED.equals(nudge.getStatus())) {
                nudge.setStatus(STATUS_DISMISSED);
                nudgeRepository.save(nudge);
            }
        });
    }

    public void setEnabled(boolean enabled) {
        UserSettings settings = userSettingsRepository.findById(1L).orElseGet(() -> {
            UserSettings created = new UserSettings();
            created.setId(1L);
            return created;
        });
        settings.setNudgeEnabled(enabled);
        userSettingsRepository.save(settings);
    }

    private boolean isEnabled() {
        return userSettingsRepository.findById(1L)
                .map(settings -> Boolean.TRUE.equals(settings.getNudgeEnabled()))
                .orElse(true);
    }

    private Optional<Nudge> findTodayNudge(Long goalId, LocalDate today) {
        return nudgeRepository.findFirstByGoalIdAndTriggeredAtGreaterThanEqualAndTriggeredAtLessThanOrderByIdDesc(
                goalId, today.atStartOfDay(), today.plusDays(1).atStartOfDay());
    }

    /**
     * R1 星期模式优先于 R2 近期低谷；样本不足不触发（低干预）。
     */
    private String detectRuleHit(Goal goal, LocalDate today) {
        LocalDate start = goal.getCreatedAt().toLocalDate();
        if (start.isAfter(today)) {
            return null;
        }
        Set<LocalDate> doneDates = new HashSet<>();
        for (CheckIn checkIn : checkInRepository
                .findByGoalIdAndActualDateBetweenAndStatus(goal.getId(), start, today, "done")) {
            doneDates.add(checkIn.getActualDate());
        }
        List<LocalDate> dueDates = start.datesUntil(today.plusDays(1)).toList();

        DayOfWeek tomorrow = today.plusDays(1).getDayOfWeek();
        int due = 0;
        int missed = 0;
        for (LocalDate date : dueDates) {
            if (date.getDayOfWeek() == tomorrow) {
                due++;
                if (!doneDates.contains(date)) {
                    missed++;
                }
            }
        }
        if (due >= WEEKDAY_MIN_SAMPLE && missed * 2 >= due) {
            return "weekday:" + tomorrow.name();
        }

        List<LocalDate> recent = dueDates.subList(Math.max(0, dueDates.size() - RECENT_WINDOW_DAYS), dueDates.size());
        long recentMissed = recent.stream().filter(date -> !doneDates.contains(date)).count();
        if (recentMissed >= RECENT_MISSED_THRESHOLD) {
            return "recent_low";
        }
        return null;
    }

    private String buildContent(String ruleHit, LocalDate tomorrow, String miniAction) {
        String head = ruleHit.startsWith("weekday:")
                ? "明天是" + weekdayLabel(tomorrow.getDayOfWeek()) + "，你通常容易漏——明天只做最小版就好"
                : "最近节奏有点低谷——明天只做最小版就好";
        if (miniAction == null || miniAction.isBlank()) {
            return head;
        }
        return head + "：" + miniAction;
    }

    private String weekdayLabel(DayOfWeek dayOfWeek) {
        return switch (dayOfWeek) {
            case MONDAY -> "周一";
            case TUESDAY -> "周二";
            case WEDNESDAY -> "周三";
            case THURSDAY -> "周四";
            case FRIDAY -> "周五";
            case SATURDAY -> "周六";
            case SUNDAY -> "周日";
        };
    }
}
