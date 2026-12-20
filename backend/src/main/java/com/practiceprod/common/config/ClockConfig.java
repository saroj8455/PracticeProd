package com.practiceprod.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Inject Clock instead of calling now() directly, so time-based code is testable (see P010). */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();   // JVM default = TZ from .env (Asia/Kolkata)
    }
}
