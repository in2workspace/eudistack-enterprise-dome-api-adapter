package es.altia.domeadapter.backend.shared.domain.scheduler;

import es.altia.domeadapter.backend.shared.domain.service.ProcedureRetryService;
import es.altia.domeadapter.backend.shared.infrastructure.config.TenantSettingsRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;

import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_CONTEXT_KEY;

@Slf4j
@Component
@EnableScheduling
@RequiredArgsConstructor
public class RetryScheduler {

    private final ProcedureRetryService procedureRetryService;
    private final TenantSettingsRegistry tenantSettingsRegistry;

    /**
     * Retries the pending label deliveries of every tenant, one tenant after the other, each with
     * its own settings (EUD-392 P-14). A failure in one tenant does not stop the others.
     */
    @Scheduled(initialDelay = 120000, fixedRate = 12 * 60 * 60 * 1000)
    public Mono<Void> processRetries() {
        log.info("[RETRY] [RetryScheduler] Scheduled Task - Executing retry processing at: {}", Instant.now());
        return Flux.fromIterable(tenantSettingsRegistry.tenantIds())
                .concatMap(this::processTenant)
                .then()
                .doOnSuccess(unused -> log.info("[RETRY] [RetryScheduler] Completed scheduled retry processing at {}", Instant.now()));
    }

    private Mono<Void> processTenant(String tenant) {
        return Mono.defer(() -> procedureRetryService.processPendingRetries()
                        .then(Mono.defer(procedureRetryService::markRetryAsExhausted)))
                .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, tenant))
                .doOnError(e -> log.error("[RETRY] [RetryScheduler] ERROR during scheduled retry processing of tenant {}: {}",
                        tenant, e.getMessage(), e))
                .onErrorResume(e -> Mono.empty());
    }
}
