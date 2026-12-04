package es.altia.domeadapter.backend.shared.infrastructure.repository;

import es.altia.domeadapter.backend.shared.domain.model.entities.ProcedureRetry;
import es.altia.domeadapter.backend.shared.domain.model.enums.ActionType;
import es.altia.domeadapter.backend.shared.domain.model.enums.RetryStatus;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.data.r2dbc.DataR2dbcTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.test.StepVerifier;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EUD-392 P-14, AC-13 and AC-14 against a real PostgreSQL: the V3 migration keeps the existing
 * rows as the legacy tenant, and every repository query stays inside one tenant.
 */
@DataR2dbcTest
@Testcontainers(disabledWithoutDocker = true)
class ProcedureRetryRepositoryTenantIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final UUID LEGACY_CREDENTIAL = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID SHARED_CREDENTIAL = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final ActionType UPLOAD = ActionType.UPLOAD_LABEL_TO_RESPONSE_URI;

    @Autowired
    private ProcedureRetryRepository repository;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + POSTGRES.getHost() + ":"
                + POSTGRES.getFirstMappedPort() + "/" + POSTGRES.getDatabaseName());
        registry.add("spring.r2dbc.username", POSTGRES::getUsername);
        registry.add("spring.r2dbc.password", POSTGRES::getPassword);
        registry.add("spring.flyway.enabled", () -> "false");
    }

    /** V1 and V2, a row written before this change, then V3: as it will happen in STG. */
    @BeforeAll
    static void migrate() throws SQLException {
        flyway("2").migrate();
        try (Connection c = jdbc(); PreparedStatement ps = c.prepareStatement("""
                INSERT INTO dome_adapter.procedure_retry
                    (credential_id, action_type, status, attempt_count, first_failure_at, payload)
                VALUES (?, ?, 'PENDING', 0, ?, '{}')
                """)) {
            ps.setObject(1, LEGACY_CREDENTIAL);
            ps.setString(2, UPLOAD.name());
            ps.setTimestamp(3, Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)));
            ps.executeUpdate();
        }
        flyway(null).migrate();
    }

    private static Flyway flyway(String target) {
        var config = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .defaultSchema("dome_adapter")
                .schemas("dome_adapter")
                .placeholders(Map.of("legacy_tenant", "dome"))
                .locations("classpath:db/migration");
        if (target != null) {
            config.target(target);
        }
        return config.load();
    }

    private static Connection jdbc() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static ProcedureRetry retry(String tenant, UUID credentialId) {
        return ProcedureRetry.builder()
                .id(UUID.randomUUID())
                .tenantId(tenant)
                .credentialId(credentialId)
                .actionType(UPLOAD)
                .status(RetryStatus.PENDING)
                .attemptCount(0)
                .firstFailureAt(Instant.now().minus(30, ChronoUnit.DAYS))
                .payload("{}")
                .build();
    }

    @Test
    void existingRowsBecomeTheLegacyTenant() throws SQLException {
        try (Connection c = jdbc(); PreparedStatement ps = c.prepareStatement(
                "SELECT tenant_id FROM dome_adapter.procedure_retry WHERE credential_id = ?")) {
            ps.setObject(1, LEGACY_CREDENTIAL);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("dome");
            }
        }
        StepVerifier.create(repository.findByTenantIdAndCredentialIdAndActionType("dome", LEGACY_CREDENTIAL, UPLOAD))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void theSameCredentialCanBeRetriedInTwoTenantsWithoutTouchingEachOther() {
        StepVerifier.create(repository.upsert(retry("dome", SHARED_CREDENTIAL))
                        .then(repository.upsert(retry("dome-dev2", SHARED_CREDENTIAL))))
                .expectNext(1)
                .verifyComplete();

        StepVerifier.create(repository.markAsCompleted("dome-dev2", SHARED_CREDENTIAL, UPLOAD)
                        .then(repository.incrementAttemptCount("dome-dev2", SHARED_CREDENTIAL, UPLOAD, Instant.now(), "x"))
                        .then(repository.findByTenantIdAndCredentialIdAndActionType("dome", SHARED_CREDENTIAL, UPLOAD)))
                .assertNext(sbx -> {
                    assertThat(sbx.getStatus()).isEqualTo(RetryStatus.PENDING);
                    assertThat(sbx.getAttemptCount()).isZero();
                })
                .verifyComplete();

        StepVerifier.create(repository.findByTenantIdAndCredentialIdAndActionType("dome-dev2", SHARED_CREDENTIAL, UPLOAD))
                .assertNext(dev2 -> {
                    assertThat(dev2.getStatus()).isEqualTo(RetryStatus.COMPLETED);
                    assertThat(dev2.getAttemptCount()).isEqualTo(1);
                })
                .verifyComplete();
    }

    @Test
    void pendingAndExhaustionQueriesSeeOnlyTheirTenant() {
        UUID dev2Only = UUID.randomUUID();
        StepVerifier.create(repository.upsert(retry("dome-dev2", dev2Only))).expectNext(1).verifyComplete();

        StepVerifier.create(repository.findByTenantIdAndStatus("dome-dev2", RetryStatus.PENDING)
                        .map(ProcedureRetry::getTenantId).distinct())
                .expectNext("dome-dev2")
                .verifyComplete();
        StepVerifier.create(repository.findPendingRecordsOlderThan("dome", Instant.now())
                        .filter(r -> r.getCredentialId().equals(dev2Only)))
                .verifyComplete();

        StepVerifier.create(repository.markAsExhausted("dome", dev2Only, UPLOAD))
                .expectNext(0)
                .verifyComplete();
    }
}
