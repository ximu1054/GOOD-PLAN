package com.kuajing.backend.rejoin;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.kuajing.backend.checkin.CheckIn;
import com.kuajing.backend.checkin.CheckInRepository;
import com.kuajing.backend.goal.Goal;
import com.kuajing.backend.goal.GoalRepository;

/**
 * 断签判定与归队状态，对应 specs/homepage-rejoin-banner。
 * 主目标选取与 TodayService/StatsService 同口径（dev-user 的 active 目标中创建最早者）；
 * 连续漏天数 = 最近一次 done 次日至今天（含两端），从未打卡从创建日数起；broken = 连续漏 ≥ 2 天。
 * goal.status 全程不变（查询层判定，打卡即归队）。
 */
@Service
public class RejoinService {

    private final GoalRepository goalRepository;
    private final CheckInRepository checkInRepository;

    public RejoinService(GoalRepository goalRepository, CheckInRepository checkInRepository) {
        this.goalRepository = goalRepository;
        this.checkInRepository = checkInRepository;
    }

    public RejoinResponse getRejoin() {
        return getRejoin(LocalDate.now());
    }

    RejoinResponse getRejoin(LocalDate today) {
        Goal goal = goalRepository.findFirstByUserIdAndStatusOrderByCreatedAtAsc("dev-user", "active")
                .orElse(null);
        if (goal == null) {
            return new RejoinResponse(false, 0, null);
        }
        LocalDate missedStart;
        Optional<CheckIn> lastDone = checkInRepository
                .findFirstByGoalIdAndStatusOrderByActualDateDesc(goal.getId(), "done");
        if (lastDone.isPresent()) {
            missedStart = lastDone.get().getActualDate().plusDays(1);
        } else {
            missedStart = goal.getCreatedAt().toLocalDate();
        }
        int missedDays = Math.max(0, (int) ChronoUnit.DAYS.between(missedStart, today) + 1);
        boolean broken = missedDays >= 2;
        String lastCheckInDate = lastDone.map(checkIn -> checkIn.getActualDate().toString()).orElse(null);
        return new RejoinResponse(broken, missedDays, lastCheckInDate);
    }
}
