package es.altia.domeadapter.backend.shared.infrastructure.config;

import es.altia.domeadapter.backend.shared.domain.model.tenant.TenantSettings;
import es.altia.domeadapter.backend.shared.infrastructure.config.adapter.factory.ConfigAdapterFactory;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.CorsProperties;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;

import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_CONTEXT_KEY;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.*;
import static org.mockito.Mockito.mock;

class AppConfigCurrentTenantTest {

    private static AppConfig appConfig(TenantSettingsRegistry registry) {
        return new AppConfig(mock(ConfigAdapterFactory.class), appProperties(null, null), legacyIdentity(),
                legacyRetry(), new CorsProperties(List.of()), registry);
    }

    @Test
    void returnsTheTenantOfTheContext() {
        StepVerifier.create(appConfig(multiTenantRegistry()).currentTenant()
                        .map(TenantSettings::tenant)
                        .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, "dome-dev2")))
                .expectNext("dome-dev2")
                .verifyComplete();
    }

    @Test
    void multiTenant_withoutTenantInContext_fails() {
        StepVerifier.create(appConfig(multiTenantRegistry()).currentTenant())
                .expectError(IllegalStateException.class)
                .verify();
    }

    @Test
    void multiTenant_unknownTenantInContext_fails() {
        StepVerifier.create(appConfig(multiTenantRegistry()).currentTenant()
                        .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, "sandbox")))
                .expectError(IllegalStateException.class)
                .verify();
    }

    @Test
    void legacy_withoutTenantInContext_returnsTheOnlyTenant() {
        StepVerifier.create(appConfig(legacyRegistry()).currentTenant().map(TenantSettings::tenant))
                .expectNext("dome")
                .verifyComplete();
    }
}
