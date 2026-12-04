package es.altia.domeadapter.backend.shared.infrastructure.config;

import es.altia.domeadapter.backend.shared.infrastructure.config.adapter.ConfigAdapter;
import es.altia.domeadapter.backend.shared.infrastructure.config.adapter.factory.ConfigAdapterFactory;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.AppProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.CorsProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.AdapterIdentityProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.RetryProperties;
import es.altia.domeadapter.backend.shared.domain.model.tenant.TenantSettings;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;

import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_CONTEXT_KEY;

@Configuration
public class AppConfig {

    private final ConfigAdapter configAdapter;
    private final AppProperties appProperties;
    private final AdapterIdentityProperties adapterIdentityProperties;
    private final RetryProperties retryProperties;
    private final CorsProperties corsProperties;
    private final TenantSettingsRegistry tenantSettingsRegistry;

    public AppConfig(
            ConfigAdapterFactory configAdapterFactory,
            AppProperties appProperties,
            AdapterIdentityProperties adapterIdentityProperties,
            RetryProperties retryProperties,
            CorsProperties corsProperties,
            TenantSettingsRegistry tenantSettingsRegistry
    ) {
        this.configAdapter              = configAdapterFactory.getAdapter();
        this.appProperties              = appProperties;
        this.adapterIdentityProperties   = adapterIdentityProperties;
        this.retryProperties            = retryProperties;
        this.corsProperties             = corsProperties;
        this.tenantSettingsRegistry     = tenantSettingsRegistry;
    }

    /**
     * Settings of the tenant of the current request or scheduled run, read from the Reactor
     * Context (EUD-392 P-12). In legacy single-tenant mode a missing tenant means the only one;
     * in multi-tenant mode it is an error, so nothing runs with another tenant's settings.
     */
    public Mono<TenantSettings> currentTenant() {
        return Mono.deferContextual(ctx -> {
            Optional<String> tenant = ctx.getOrEmpty(TENANT_CONTEXT_KEY);
            if (tenant.isEmpty()) {
                return tenantSettingsRegistry.isMultiTenant()
                        ? Mono.error(new IllegalStateException("No tenant in the Reactor Context"))
                        : Mono.just(tenantSettingsRegistry.legacy());
            }
            return Mono.justOrEmpty(tenantSettingsRegistry.find(tenant.get()))
                    .switchIfEmpty(Mono.error(new IllegalStateException("Tenant not configured: " + tenant.get())));
        });
    }

    public TenantSettingsRegistry getTenantSettingsRegistry() {
        return tenantSettingsRegistry;
    }

    public String getVerifierUrl() {
        return configAdapter.getConfiguration(appProperties.verifierUrl());
    }

    public String getMailFrom() {
        return configAdapter.getConfiguration(appProperties.mail().from());
    }

    /** URL of the external issuer — used to forward requests and to validate issuer-signed tokens. */
    public String getIssuerUrl() {
        return configAdapter.getConfiguration(appProperties.issuerUrl());
    }

    public String getDefaultLang() {
        return configAdapter.getConfiguration(appProperties.defaultLang());
    }

    public String getConfigSource() {
        return configAdapter.getConfiguration(appProperties.configSource());
    }

    public String getCredentialSubjectDidKey() {
        return adapterIdentityProperties.credentialSubjectDidKey();
    }

    public String getJwtCredential() {
        return adapterIdentityProperties.jwtCredential();
    }

    public String getCryptoPrivateKey() {
        return adapterIdentityProperties.crypto().privateKey();
    }

    public String getLabelUploadCertifierEmail() {
        return retryProperties.labelUpload().certifierEmail();
    }

    public String getLabelUploadMarketplaceEmail() {
        return retryProperties.labelUpload().marketplaceEmail();
    }

    public boolean isDomeAdapterEnabled() {
        return appProperties.domeAdapterEnabled();
    }

    public List<String> getExternalCorsAllowedOrigins() {
        return corsProperties.externalAllowedOrigins();
    }
}
