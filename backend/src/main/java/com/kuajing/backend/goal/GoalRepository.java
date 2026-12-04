package com.kuajing.backend.goal;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface GoalRepository extends JpaRepository<Goal, Long> {

    Optional<Goal> findFirstByUserIdAndStatusOrderByCreatedAtAsc(String userId, String status);

    List<Goal> findByUserIdAndStatusOrderByArchivedAtDesc(String userId, String status);
}