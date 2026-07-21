package com.esusu.backend.integration;

import com.esusu.backend.EsusuApplication;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Base class for follow-up #3 integration tests
 * ({@link AuthFlowIT}, {@link AdminRoleIT}, {@link AuditFlowIT}).
 *
 * <p>Same Testcontainers wiring as {@link AppContextIT} (Postgres 16 +
 * Redis 7 via {@link ServiceConnection}), same {@code sandbox} profile.
 * Extracted to a base so the three new ITs don't each re-declare the
 * container fields — and so a future change to the container images or
 * connection wiring lives in one place.
 *
 * <p><b>{@code static} containers.</b> Testcontainers reuses static
 * container fields across all tests in a JVM run; Spring's per-class
 * context cache combines with that so the four ITs (AppContextIT + 3
 * new) collectively cost roughly one container startup instead of four.
 * Fresh-clone first-run is ~60s (image pulls); subsequent runs ~15-20s
 * per class boundary, ~30s total.
 *
 * <p><b>Profile.</b> Uses {@code sandbox} because the test-scope
 * {@code application-sandbox.yml} under {@code src/test/resources/} is
 * already carrying non-secret defaults for every required bind — see
 * bug #21 in the running bugs list. Adding a fourth profile would just
 * mean maintaining another YAML for no gain.
 *
 * <p><b>Monnify.</b> The three flows exercised here (auth lifecycle,
 * role promotion, loan-request audit) don't touch Monnify collaborators,
 * so no {@code @TestConfiguration} fakes are needed. Deeper flows that
 * DO touch Monnify (contribution → checkout → webhook → reconciliation)
 * are a natural next follow-up; they can lean on either WireMock or a
 * {@code @TestConfiguration} that re-registers the follow-up #2 local
 * stubs as {@code @Primary} beans under {@code sandbox}.
 */
@Testcontainers
@SpringBootTest(
        classes = EsusuApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK
)
@AutoConfigureMockMvc
@ActiveProfiles("sandbox")
public abstract class AbstractSandboxIT {

    @Container
    @ServiceConnection
    @SuppressWarnings("resource") // Testcontainers manages lifecycle
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(
            DockerImageName.parse("postgres:16-alpine"))
            .withDatabaseName("esusu_test")
            .withUsername("esusu")
            .withPassword("esusu");

    @Container
    @ServiceConnection(name = "redis")
    @SuppressWarnings("resource")
    static GenericContainer<?> redis = new GenericContainer<>(
            DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);
}
