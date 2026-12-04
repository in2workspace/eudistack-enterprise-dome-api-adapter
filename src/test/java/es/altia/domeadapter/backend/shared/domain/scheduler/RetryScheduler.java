package es.altia.domeadapter.backend.shared.domain.scheduler;

import es.altia.domeadapter.backend.shared.domain.service.ProcedureRetryService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_CONTEXT_KEY;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.legacyRegistry;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.multiTenantRegistry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RetrySchedulerTest {

    private final ProcedureRetryService procedureRetryService = mock(ProcedureRetryService.class);
    private final List<String> pendingTenants = new CopyOnWriteArrayList<>();
    private final List<String> exhaustedTenants = new CopyOnWriteArrayList<>();

    private static Mono<Void> recordTenant(List<String> into) {
        return Mono.deferContextual(ctx -> {
            into.add(ctx.get(TENANT_CONTEXT_KEY));
            return Mono.empty();
        });
    }

    @Test
    void processRetries_legacyMode_runsBothStepsForTheOnlyTenant() {
        when(procedureRetryService.processPendingRetries()).thenReturn(recordTenant(pendingTenants));
        when(procedureRetryService.markRetryAsExhausted()).thenReturn(recordTenant(exhaustedTenants));

        StepVerifier.create(new RetryScheduler(procedureRetryService, legacyRegistry()).processRetries())
                .verifyComplete();

        assertThat(pendingTenants).containsExactly("dome");
        assertThat(exhaustedTenants).containsExactly("dome");
    }

    @Test
    void processRetries_multiTenant_runsEachTenantWithItsOwnContext() {
        when(procedureRetryService.processPendingRetries()).thenReturn(recordTenant(pendingTenants));
        when(procedureRetryService.markRetryAsExhausted()).thenReturn(recordTenant(exhaustedTenants));

        StepVerifier.create(new RetryScheduler(procedureRetryService, multiTenantRegistry()).processRetries())
                .verifyComplete();

        assertThat(pendingTenants).containsExactlyInAnyOrder("dome", "dome-dev2");
        assertThat(exhaustedTenants).containsExactlyInAnyOrder("dome", "dome-dev2");
    }

    @Test
    void processRetries_aFailingTenantDoesNotStopTheOthers() {
        when(procedureRetryService.processPendingRetries()).thenReturn(Mono.deferContextual(ctx ->
                "dome".equals(ctx.get(TENANT_CONTEXT_KEY))
                        ? Mono.error(new RuntimeException("SBX Verifier down"))
                        : recordTenant(pendingTenants)));
        when(procedureRetryService.markRetryAsExhausted()).thenReturn(recordTenant(exhaustedTenants));

        StepVerifier.create(new RetryScheduler(procedureRetryService, multiTenantRegistry()).processRetries())
                .verifyComplete();

        assertThat(pendingTenants).containsExactly("dome-dev2");
        assertThat(exhaustedTenants).containsExactly("dome-dev2");
    }

    @Test
    void processRetries_markRetryAsExhaustedFails_errorSwallowed_schedulerContinues() {
        when(procedureRetryService.processPendingRetries()).thenReturn(Mono.empty());
        when(procedureRetryService.markRetryAsExhausted()).thenReturn(Mono.error(new RuntimeException("db error")));

        StepVerifier.create(new RetryScheduler(procedureRetryService, legacyRegistry()).processRetries())
                .verifyComplete();
    }
}
