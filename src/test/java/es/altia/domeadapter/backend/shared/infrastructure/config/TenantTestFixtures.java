package es.altia.domeadapter.backend.shared.infrastructure.config;

import es.altia.domeadapter.backend.shared.infrastructure.config.adapter.factory.ConfigAdapterFactory;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.AdapterIdentityProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.CorsProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.AppProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.RetryProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.TenantProperties;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;

/** Builders for the tenancy tests (EUD-392). */
public final class TenantTestFixtures {

    private TenantTestFixtures() {
    }

    public static TenantProperties tenantProperties(String env) {
        return new TenantProperties(
                "https://issuer.dome-marketplace-" + env + ".org/issuer",
                "https://verifier.dome-marketplace-" + env + ".org/verifier",
                null,
                "did:key:z" + env,
                base64("vc-" + env),
                "00000000000000000000000000000000000000000000000000000000000000" + (env.equals("sbx") ? "01" : "02"),
                "certifier-" + env + "@example.com",
                "marketplace-" + env + "@example.com"
        );
    }

    public static AppProperties appProperties(String legacyTenant, Map<String, TenantProperties> tenants) {
        return new AppProperties(
                "https://verifier.example.com",
                "https://issuer.example.com",
                "en",
                "yaml",
                true,
                new AppProperties.Mail("noreply@example.com"),
                legacyTenant,
                tenants
        );
    }

    public static AdapterIdentityProperties legacyIdentity() {
        return new AdapterIdentityProperties("did:key:zlegacy", base64("legacy-vc"),
                new AdapterIdentityProperties.Crypto("0000000000000000000000000000000000000000000000000000000000000001"));
    }

    public static RetryProperties legacyRetry() {
        return new RetryProperties(new RetryProperties.LabelUpload("certifier@example.com", "marketplace@example.com"));
    }

    /** dome (SBX) and dome-dev2 (DEV2). */
    public static TenantSettingsRegistry multiTenantRegistry() {
        return new TenantSettingsRegistry(
                appProperties(null, Map.of("dome", tenantProperties("sbx"), "dome-dev2", tenantProperties("dev2"))),
                new AdapterIdentityProperties(null, null, null),
                new RetryProperties(null));
    }

    public static TenantSettingsRegistry legacyRegistry() {
        return new TenantSettingsRegistry(appProperties(null, null), legacyIdentity(), legacyRetry());
    }

    /** A real AppConfig over the given registry, so tests exercise the tenant resolution. */
    public static AppConfig appConfig(TenantSettingsRegistry registry) {
        return new AppConfig(mock(ConfigAdapterFactory.class), appProperties(null, null), legacyIdentity(),
                legacyRetry(), new CorsProperties(List.of()), registry);
    }

    private static String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
