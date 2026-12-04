package es.altia.domeadapter.backend.shared.infrastructure.tenancy;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.altia.domeadapter.backend.shared.domain.exception.InvalidTenantException;
import es.altia.domeadapter.backend.shared.domain.exception.TenantNotFoundException;
import es.altia.domeadapter.backend.shared.domain.util.GlobalErrorTypes;
import es.altia.domeadapter.backend.shared.infrastructure.config.TenantSettingsRegistry;
import es.altia.domeadapter.backend.shared.infrastructure.controller.error.ErrorResponseFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

import static es.altia.domeadapter.backend.shared.domain.util.EndpointsConstants.HEALTH_PATH;
import static es.altia.domeadapter.backend.shared.domain.util.EndpointsConstants.PROMETHEUS_PATH;
import static es.altia.domeadapter.backend.shared.domain.util.EndpointsConstants.SPRINGDOC_BASE_PATH;
import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_CONTEXT_KEY;
import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_HEADER;
import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_PATTERN;

/**
 * Resolves the tenant of each request from {@code X-Tenant} (EUD-392 P-12).
 *
 * <p>The header is set by the CloudFront distribution of each tenant; the Host is never used,
 * because DOME reaches the adapter through {@code issuer.dome-marketplace-*.org}. Runs before
 * Spring Security (order -100): authentication needs the tenant to pick its Verifier and Issuer.
 *
 * <p>Multi-tenant mode: missing or malformed header, 400; tenant not configured in this adapter,
 * 404. Legacy single-tenant mode: nothing is rejected and the request runs as the only tenant,
 * as before this change.
 */
@Slf4j
@Component
@Order(-200)
@RequiredArgsConstructor
public class TenantWebFilter implements WebFilter {

    private final TenantSettingsRegistry registry;
    private final ErrorResponseFactory errors;
    private final ObjectMapper objectMapper;

    @Override
    @NonNull
    public Mono<Void> filter(@NonNull ServerWebExchange exchange, @NonNull WebFilterChain chain) {
        if (isExcluded(exchange)) {
            return chain.filter(exchange);
        }
        if (!registry.isMultiTenant()) {
            return proceed(exchange, chain, registry.legacyTenant());
        }

        String tenant = exchange.getRequest().getHeaders().getFirst(TENANT_HEADER);
        if (tenant == null || tenant.isBlank()) {
            return reject(exchange, new InvalidTenantException("Missing " + TENANT_HEADER + " header"),
                    GlobalErrorTypes.INVALID_TENANT, "Invalid tenant", HttpStatus.BAD_REQUEST);
        }
        if (!TENANT_PATTERN.matcher(tenant).matches()) {
            return reject(exchange, new InvalidTenantException("Malformed " + TENANT_HEADER + " header"),
                    GlobalErrorTypes.INVALID_TENANT, "Invalid tenant", HttpStatus.BAD_REQUEST);
        }
        if (registry.find(tenant).isEmpty()) {
            return reject(exchange, new TenantNotFoundException("Tenant not served by this adapter: " + tenant),
                    GlobalErrorTypes.TENANT_NOT_FOUND, "Tenant not found", HttpStatus.NOT_FOUND);
        }
        return proceed(exchange, chain, tenant);
    }

    private Mono<Void> proceed(ServerWebExchange exchange, WebFilterChain chain, String tenant) {
        exchange.getAttributes().put(TENANT_CONTEXT_KEY, tenant);
        return chain.filter(exchange)
                .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, tenant));
    }

    private static boolean isExcluded(ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        return path.equals(HEALTH_PATH) || path.startsWith(HEALTH_PATH + "/")
                || path.equals(PROMETHEUS_PATH)
                || path.startsWith(SPRINGDOC_BASE_PATH + "/");
    }

    private Mono<Void> reject(
            ServerWebExchange exchange, RuntimeException ex, GlobalErrorTypes type, String title, HttpStatus status
    ) {
        log.warn("[TENANCY] {} {} -> {}: {}", exchange.getRequest().getMethod(),
                exchange.getRequest().getPath().value(), status.value(), ex.getMessage());
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.valueOf("application/problem+json"));
        byte[] body;
        try {
            body = objectMapper.writeValueAsBytes(
                    errors.handleWithNow(ex, exchange.getRequest(), type.getCode(), title, status, ex.getMessage()));
        } catch (Exception e) {
            body = ("{\"title\":\"" + title + "\",\"status\":" + status.value() + "}").getBytes(StandardCharsets.UTF_8);
        }
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }
}
