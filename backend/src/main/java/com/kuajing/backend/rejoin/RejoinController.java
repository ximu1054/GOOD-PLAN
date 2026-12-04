package com.kuajing.backend.rejoin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 归队判定端点，对应 specs/homepage-rejoin-banner。
 */
@RestController
public class RejoinController {

    private final RejoinService rejoinService;

    public RejoinController(RejoinService rejoinService) {
        this.rejoinService = rejoinService;
    }

    @GetMapping("/api/home/rejoin")
    public RejoinResponse rejoin() {
        return rejoinService.getRejoin();
    }
}
