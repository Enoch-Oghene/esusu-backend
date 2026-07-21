package com.esusu.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Minimal context-loads smoke test for Phase 0, extended each phase as
 * new auto-configs enter the runtime.
 *
 * <p>DataSource / JPA / Flyway autoconfig is excluded via
 * {@code spring.autoconfigure.exclude} so the test does not require a
 * running Postgres. Redis is excluded for the same reason. Spring
 * Security's auto-configs (added in Phase 3) are excluded so no
 * default in-memory user is created — our real {@code SecurityConfig}
 * is itself {@code @Profile("!test")} and doesn't participate here.
 * Phase 12 introduces full Testcontainers-based integration tests that
 * DO exercise the full stack end-to-end.
 */
@SpringBootTest(
        classes = EsusuApplication.class,
        properties = {
                "spring.profiles.active=test",
                "spring.autoconfigure.exclude="
                        + "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration,"
                        + "org.springframework.boot.actuate.autoconfigure.security.servlet.ManagementWebSecurityAutoConfiguration"
        }
)
class EsusuApplicationTests {

    @Test
    void contextLoads() {
        // Intentionally empty: success is the Spring context starting cleanly.
    }
}
