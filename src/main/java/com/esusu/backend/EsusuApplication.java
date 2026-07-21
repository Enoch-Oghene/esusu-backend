package com.esusu.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point for the Esusu backend.
 *
 * <p>The application is profile-driven: {@code local}, {@code sandbox}, {@code live}, {@code test}.
 * The active profile is selected via {@code SPRING_PROFILES_ACTIVE} — never by code changes.
 *
 * <p>{@code @EnableScheduling} activates cron / fixed-delay tasks from Phase 6 onward
 * (see {@code PayoutScheduler}). {@code @EnableAsync} activates {@code @Async}
 * methods from Phase 8 onward (notification fanout to non-IN_APP channels).
 * Individual scheduled / async beans still profile-scope themselves; enabling
 * here is a one-time global switch.
 */
@SpringBootApplication
@EnableScheduling
@EnableAsync
public class EsusuApplication {

    public static void main(String[] args) {
        SpringApplication.run(EsusuApplication.class, args);
    }
}
