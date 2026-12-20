package com.practiceprod.common.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.OffsetDateTime;

@RestController
@RequestMapping("/api")
public class PingController {

    private final Clock clock;
    private final String appName;

    public PingController(Clock clock, @Value("${spring.application.name}") String appName) {
        this.clock = clock;
        this.appName = appName;
    }

    @GetMapping("/ping")
    public PingResponse ping() {
        return new PingResponse("UP", appName, clock.getZone().getId(), OffsetDateTime.now(clock));
    }

    public record PingResponse(String status, String app, String timezone, OffsetDateTime serverTime) {}
}
