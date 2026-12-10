package com.kuajing.backend.nudge;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface NudgeRepository extends JpaRepository<Nudge, Long> {

    /**
     * 半开区间 {@code [from, to)}：起点含、终点不含，语义即「from 所在的那一天」。
     * 终点必须是次日零点而不是 {@code 23:59:59}，当天最后一秒内的时刻才不会漏。
     */
    Optional<Nudge> findFirstByGoalIdAndTriggeredAtGreaterThanEqualAndTriggeredAtLessThanOrderByIdDesc(Long goalId,
            LocalDateTime from, LocalDateTime to);
}
