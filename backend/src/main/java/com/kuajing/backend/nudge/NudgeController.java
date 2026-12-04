package com.kuajing.backend.nudge;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 干预卡片端点，对应 specs/homepage-nudge-card。
 */
@RestController
public class NudgeController {

    private final NudgeService nudgeService;

    public NudgeController(NudgeService nudgeService) {
        this.nudgeService = nudgeService;
    }

    @GetMapping("/api/home/nudge")
    public NudgeResponse nudge() {
        return nudgeService.getNudge();
    }

    @PutMapping("/api/home/nudge/dismiss")
    public void dismiss() {
        nudgeService.dismiss();
    }

    @PutMapping("/api/home/nudge/settings")
    public void settings(@RequestBody NudgeSettingsRequest request) {
        nudgeService.setEnabled(request.enabled());
    }
}
