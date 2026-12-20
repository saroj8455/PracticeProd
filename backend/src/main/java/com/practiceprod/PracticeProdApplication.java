package com.practiceprod;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** JVM time zone is set from TZ (.env) by common.config.DefaultTimeZoneListener. */
@SpringBootApplication
public class PracticeProdApplication {

    public static void main(String[] args) {
        SpringApplication.run(PracticeProdApplication.class, args);
    }
}
