package com.kuajing.backend.review;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 周度归因小结端点，对应 specs/weekly-review：GET /api/home/review。
 */
@RestController
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/api/home/review")
    public ReviewResponse review(@RequestParam(defaultValue = "8") int weeks) {
        return reviewService.weekly(weeks);
    }
}
