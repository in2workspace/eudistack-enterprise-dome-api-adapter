package es.altia.domeadapter.backend.shared.infrastructure.config;

import es.altia.domeadapter.backend.shared.domain.model.tenant.TenantSettings;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.AdapterIdentityProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.RetryProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.TenantProperties;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantSettingsRegistryTest {

    @Test
    void legacyMode_buildsTheOnlyTenantFromTheCurrentProperties() {
        TenantSettingsRegistry registry = legacyRegistry();

        assertThat(registry.isMultiTenant()).isFalse();
        assertThat(registry.legacyTenant()).isEqualTo("dome");
        assertThat(registry.tenantIds()).containsExactly("dome");
        TenantSettings legacy = registry.legacy();
        assertThat(legacy.issuerUrl()).isEqualTo("https://issuer.example.com");
        assertThat(legacy.verifierUrl()).isEqualTo("https://verifier.example.com");
        assertThat(legacy.credentialSubjectDidKey()).isEqualTo("did:key:zlegacy");
        assertThat(legacy.labelUploadCertifierEmail()).isEqualTo("certifier@example.com");
    }

    @Test
    void legacyMode_usesTheConfiguredLegacyTenantName() {
        TenantSettingsRegistry registry =
                new TenantSettingsRegistry(appProperties("dome-pro", null), legacyIdentity(), legacyRetry());

        assertThat(registry.legacyTenant()).isEqualTo("dome-pro");
        assertThat(registry.find("dome-pro")).isPresent();
    }

    @Test
    void legacyMode_failsAtStartupWhenASettingIsMissing() {
        AdapterIdentityProperties noKey = new AdapterIdentityProperties("did:key:z", "eyJ", null);
        RetryProperties retry = legacyRetry();
        var app = appProperties(null, null);

        assertThatThrownBy(() -> new TenantSettingsRegistry(app, noKey, retry))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("private-key");
    }

    @Test
    void legacyMode_startsWithoutRetryNoticeRecipients() {
        // As before EUD-392: deployments without RETRY_LABEL_UPLOAD_* (e.g. the ZAP job) must start.
        TenantSettingsRegistry registry = new TenantSettingsRegistry(
                appProperties(null, null), legacyIdentity(), new RetryProperties(null));

        assertThat(registry.legacy().labelUploadCertifierEmail()).isNull();
        assertThat(registry.legacy().labelUploadMarketplaceEmail()).isNull();
    }

    @Test
    void multiTenantMode_servesOnlyTheConfiguredTenants() {
        TenantSettingsRegistry registry = multiTenantRegistry();

        assertThat(registry.isMultiTenant()).isTrue();
        assertThat(registry.tenantIds()).containsExactlyInAnyOrder("dome", "dome-dev2");
        assertThat(registry.find("dome-dev2")).get()
                .extracting(TenantSettings::issuerUrl)
                .isEqualTo("https://issuer.dome-marketplace-dev2.org/issuer");
        assertThat(registry.find("sandbox")).isEmpty();
        assertThat(registry.find(null)).isEmpty();
    }

    @Test
    void multiTenantMode_failsAtStartupWhenATenantIsIncomplete() {
        TenantProperties incomplete = new TenantProperties("https://issuer", null, "did:key:z", "eyJ", "01",
                "a@example.com", "b@example.com");
        var app = appProperties(null, Map.of("dome-dev2", incomplete));
        var identity = legacyIdentity();
        var retry = legacyRetry();

        assertThatThrownBy(() -> new TenantSettingsRegistry(app, identity, retry))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.tenants.dome-dev2")
                .hasMessageContaining("verifier-url");
    }

    @Test
    void multiTenantMode_failsAtStartupWhenTheLegacyTenantIsNotServed() {
        var app = appProperties(null, Map.of("dome-dev2", tenantProperties("dev2")));
        var identity = legacyIdentity();
        var retry = legacyRetry();

        assertThatThrownBy(() -> new TenantSettingsRegistry(app, identity, retry))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.legacy-tenant 'dome'");
    }

    @Test
    void legacyIdentityProperties_toStringNeverPrintsTheKeyOrTheCredential() {
        var identity = legacyIdentity();

        assertThat(identity.toString())
                .doesNotContain(identity.crypto().privateKey())
                .doesNotContain(identity.jwtCredential())
                .contains(identity.credentialSubjectDidKey());
        assertThat(identity.crypto().toString()).doesNotContain(identity.crypto().privateKey());
    }

    @Test
    void multiTenantMode_rejectsAnInvalidTenantName() {
        var app = appProperties(null, Map.of("Dome_DEV2!", tenantProperties("dev2")));
        var identity = legacyIdentity();
        var retry = legacyRetry();

        assertThatThrownBy(() -> new TenantSettingsRegistry(app, identity, retry))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("invalid tenant name");
    }

    @Test
    void toString_neverPrintsThePrivateKeyOrTheCredential() {
        TenantSettings settings = multiTenantRegistry().find("dome").orElseThrow();

        assertThat(settings.toString()).doesNotContain(settings.privateKey()).doesNotContain(settings.jwtCredential());
    }
}
