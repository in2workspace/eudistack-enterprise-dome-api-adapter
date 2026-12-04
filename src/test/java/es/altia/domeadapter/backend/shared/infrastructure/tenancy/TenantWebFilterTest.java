package es.altia.domeadapter.backend.shared.infrastructure.tenancy;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.altia.domeadapter.backend.shared.infrastructure.config.TenantSettingsRegistry;
import es.altia.domeadapter.backend.shared.infrastructure.controller.error.ErrorResponseFactory;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.concurrent.atomic.AtomicReference;

import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_CONTEXT_KEY;
import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_HEADER;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.legacyRegistry;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.multiTenantRegistry;
import static org.assertj.core.api.Assertions.assertThat;

class TenantWebFilterTest {

    private static final String ISSUANCES = "/vci/v1/issuances";

    private final AtomicReference<String> tenantSeen = new AtomicReference<>();
    private final AtomicReference<Boolean> chainCalled = new AtomicReference<>(false);

    private final WebFilterChain chain = exchange -> Mono.deferContextual(ctx -> {
        chainCalled.set(true);
        tenantSeen.set(ctx.getOrDefault(TENANT_CONTEXT_KEY, null));
        return Mono.empty();
    });

    private TenantWebFilter filter(TenantSettingsRegistry registry) {
        return new TenantWebFilter(registry, new ErrorResponseFactory(), new ObjectMapper());
    }

    private static MockServerWebExchange post(String path, String tenant) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.post(path).contextPath("/vci");
        if (tenant != null) {
            builder.header(TENANT_HEADER, tenant);
        }
        return MockServerWebExchange.from(builder);
    }

    @Test
    void multiTenant_putsTheTenantOfTheHeaderInTheContext() {
        MockServerWebExchange exchange = post(ISSUANCES, "dome-dev2");

        StepVerifier.create(filter(multiTenantRegistry()).filter(exchange, chain)).verifyComplete();

        assertThat(tenantSeen.get()).isEqualTo("dome-dev2");
        assertThat((String) exchange.getAttribute(TENANT_CONTEXT_KEY)).isEqualTo("dome-dev2");
    }

    @Test
    void multiTenant_missingHeader_is400() {
        MockServerWebExchange exchange = post(ISSUANCES, null);

        StepVerifier.create(filter(multiTenantRegistry()).filter(exchange, chain)).verifyComplete();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("invalid_tenant");
        assertThat(chainCalled.get()).isFalse();
    }

    @Test
    void multiTenant_malformedHeader_is400() {
        MockServerWebExchange exchange = post(ISSUANCES, "DOME;drop");

        StepVerifier.create(filter(multiTenantRegistry()).filter(exchange, chain)).verifyComplete();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(chainCalled.get()).isFalse();
    }

    @Test
    void multiTenant_tenantNotServed_is404() {
        MockServerWebExchange exchange = post(ISSUANCES, "sandbox");

        StepVerifier.create(filter(multiTenantRegistry()).filter(exchange, chain)).verifyComplete();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exchange.getResponse().getBodyAsString().block()).contains("tenant_not_found");
        assertThat(chainCalled.get()).isFalse();
    }

    @Test
    void multiTenant_healthNeedsNoTenant() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/vci/health").contextPath("/vci"));

        StepVerifier.create(filter(multiTenantRegistry()).filter(exchange, chain)).verifyComplete();

        assertThat(chainCalled.get()).isTrue();
        assertThat(tenantSeen.get()).isNull();
    }

    @Test
    void legacyMode_rejectsNothingAndUsesTheOnlyTenant() {
        MockServerWebExchange exchange = post(ISSUANCES, null);

        StepVerifier.create(filter(legacyRegistry()).filter(exchange, chain)).verifyComplete();

        assertThat(chainCalled.get()).isTrue();
        assertThat(tenantSeen.get()).isEqualTo("dome");
    }

    @Test
    void legacyMode_ignoresTheHeaderValue() {
        MockServerWebExchange exchange = post(ISSUANCES, "sandbox");

        StepVerifier.create(filter(legacyRegistry()).filter(exchange, chain)).verifyComplete();

        assertThat(tenantSeen.get()).isEqualTo("dome");
    }
}
