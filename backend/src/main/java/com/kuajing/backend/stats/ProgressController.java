package com.kuajing.backend.stats;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 进度 tab 完整页端点，对应 specs/homepage-progress-tab。
 */
@RestController
public class ProgressController {

    private final ProgressService progressService;

    public ProgressController(ProgressService progressService) {
        this.progressService = progressService;
    }

    @GetMapping("/api/home/progress")
    public ProgressResponse progress(@RequestParam(defaultValue = "8") int weeks) {
        return progressService.getProgress(weeks);
    }
}
