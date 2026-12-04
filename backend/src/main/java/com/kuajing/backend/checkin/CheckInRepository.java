package com.kuajing.backend.checkin;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CheckInRepository extends JpaRepository<CheckIn, Long> {

    Optional<CheckIn> findByGoalIdAndActualDateAndStatus(Long goalId, LocalDate actualDate, String status);

    Optional<CheckIn> findByGoalIdAndActualDate(Long goalId, LocalDate actualDate);

    List<CheckIn> findByGoalIdAndActualDateBetweenAndStatus(Long goalId, LocalDate start, LocalDate end, String status);

    Optional<CheckIn> findFirstByGoalIdAndStatusOrderByActualDateDesc(Long goalId, String status);
}