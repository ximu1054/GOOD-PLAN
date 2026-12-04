package com.kuajing.backend.nudge;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface NudgeRepository extends JpaRepository<Nudge, Long> {

    Optional<Nudge> findFirstByGoalIdAndTriggeredAtBetweenOrderByIdDesc(Long goalId, LocalDateTime start,
            LocalDateTime end);
}
