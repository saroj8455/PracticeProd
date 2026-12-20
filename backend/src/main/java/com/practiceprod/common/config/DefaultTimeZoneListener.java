package com.practiceprod.common.config;

import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;

import java.util.TimeZone;

/**
 * Sets the JVM default time zone from TZ in the root .env (Asia/Kolkata) before any bean is created,
 * so IDE runs and tests behave like Docker (where -Duser.timezone is also passed).
 * Registered in META-INF/spring.factories so it runs on every boot, including @SpringBootTest.
 * Lowest precedence = runs after the .env file has been imported into the Environment.
 */
public class DefaultTimeZoneListener implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        String tz = event.getEnvironment().getProperty("TZ");
        if (tz != null && !tz.isBlank()) {
            TimeZone.setDefault(TimeZone.getTimeZone(tz));
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
