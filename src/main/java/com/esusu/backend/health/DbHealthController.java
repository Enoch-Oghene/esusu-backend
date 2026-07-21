package com.esusu.backend.health;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/health")
@Profile("!test")
public class DbHealthController {

    private static final int EXPECTED_TABLES_PHASE_1 = 17;

    private final JdbcTemplate jdbcTemplate;

    public DbHealthController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/db")
    public DbHealthResponse dbHealth() {
        Integer migrationsApplied = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true",
                Integer.class);

        Integer tableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public'",
                Integer.class);

        return new DbHealthResponse(
                "UP",
                migrationsApplied == null ? 0 : migrationsApplied,
                tableCount == null ? 0 : tableCount,
                EXPECTED_TABLES_PHASE_1);
    }

    public record DbHealthResponse(
            String status,
            int migrationsApplied,
            int tableCount,
            int expectedTables) {
    }
}
