package com.kuajing.backend.goal;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 目标 tab 端点，对应 specs/homepage-goals-tab。
 */
@RestController
public class GoalController {

    private final GoalService goalService;

    public GoalController(GoalService goalService) {
        this.goalService = goalService;
    }

    @GetMapping("/api/home/goals")
    public GoalsResponse list() {
        return goalService.list();
    }

    @PostMapping("/api/home/goals")
    @ResponseStatus(HttpStatus.CREATED)
    public GoalResponse create(@RequestBody GoalCreateRequest request) {
        return goalService.create(request);
    }

    @PutMapping("/api/home/goals/{id}/archive")
    public GoalResponse archive(@PathVariable Long id) {
        return goalService.archive(id);
    }

    @PostMapping("/api/home/goals/checkup")
    public GoalCheckupResponse checkup(@RequestBody GoalCreateRequest request) {
        return goalService.checkup(request);
    }
}
