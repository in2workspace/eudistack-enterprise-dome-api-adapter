package es.altia.domeadapter.backend.shared.infrastructure.config;

import es.altia.domeadapter.backend.shared.domain.model.tenant.TenantSettings;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.AdapterIdentityProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.AppProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.RetryProperties;
import es.altia.domeadapter.backend.shared.infrastructure.config.properties.TenantProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_PATTERN;

/**
 * The DOME environments this instance serves (EUD-392 P-12, P-13).
 *
 * <p>With {@code app.tenants} set, each entry is one tenant and a request is served only for a
 * tenant listed here. Without it, the adapter runs as before: a single tenant, named by
 * {@code app.legacy-tenant}, built from {@code app.*}, {@code adapter-identity.*} and
 * {@code retry.*}. Every value but the retry notice recipients is checked at startup, so a missing
 * setting stops the service instead of failing on the first request.
 */
@Slf4j
@Component
public class TenantSettingsRegistry {

    static final String DEFAULT_LEGACY_TENANT = "dome";

    private final boolean multiTenant;
    private final String legacyTenant;
    private final Map<String, TenantSettings> tenants;

    public TenantSettingsRegistry(
            AppProperties appProperties,
            AdapterIdentityProperties adapterIdentityProperties,
            RetryProperties retryProperties
    ) {
        this.legacyTenant = isBlank(appProperties.legacyTenant())
                ? DEFAULT_LEGACY_TENANT
                : appProperties.legacyTenant();
        requireValidSlug(this.legacyTenant, "app.legacy-tenant");

        Map<String, TenantProperties> configured = appProperties.tenants();
        this.multiTenant = configured != null && !configured.isEmpty();

        Map<String, TenantSettings> built = new LinkedHashMap<>();
        if (multiTenant) {
            configured.forEach((slug, props) ->
                    built.put(slug, fromTenantProperties(slug, props)));
            // The retry rows written before EUD-392 carry tenant_id = legacy tenant (V3): if it is not
            // served, nothing retries them any more (AC-14).
            if (!built.containsKey(legacyTenant)) {
                throw new IllegalStateException("app.tenants must include app.legacy-tenant '" + legacyTenant
                        + "': its existing retries would never be processed");
            }
        } else {
            built.put(legacyTenant, fromLegacyProperties(appProperties, adapterIdentityProperties, retryProperties));
        }
        this.tenants = Collections.unmodifiableMap(built);

        log.info("[TENANCY] Mode={} tenants={}", multiTenant ? "multi-tenant" : "legacy single-tenant", tenants.keySet());
    }

    public boolean isMultiTenant() {
        return multiTenant;
    }

    /** Tenant used in legacy mode and as the default value of existing retry rows. */
    public String legacyTenant() {
        return legacyTenant;
    }

    public Set<String> tenantIds() {
        return tenants.keySet();
    }

    public Optional<TenantSettings> find(String tenant) {
        return Optional.ofNullable(tenant).map(tenants::get);
    }

    /** The only tenant in legacy mode. */
    public TenantSettings legacy() {
        return tenants.get(legacyTenant);
    }

    private TenantSettings fromTenantProperties(String slug, TenantProperties props) {
        String prefix = "app.tenants." + slug;
        requireValidSlug(slug, prefix);
        if (props == null) {
            throw new IllegalStateException(prefix + " is empty");
        }
        TenantSettings settings = new TenantSettings(
                slug,
                props.issuerUrl(),
                props.verifierUrl(),
                props.credentialSubjectDidKey(),
                props.jwtCredential(),
                props.privateKey(),
                props.labelUploadCertifierEmail(),
                props.labelUploadMarketplaceEmail()
        );
        requireComplete(settings, prefix);
        return settings;
    }

    private TenantSettings fromLegacyProperties(
            AppProperties app, AdapterIdentityProperties identity, RetryProperties retry
    ) {
        AdapterIdentityProperties.Crypto crypto = identity == null ? null : identity.crypto();
        RetryProperties.LabelUpload labelUpload = retry == null ? null : retry.labelUpload();
        TenantSettings settings = new TenantSettings(
                legacyTenant,
                app.issuerUrl(),
                app.verifierUrl(),
                identity == null ? null : identity.credentialSubjectDidKey(),
                identity == null ? null : identity.jwtCredential(),
                crypto == null ? null : crypto.privateKey(),
                labelUpload == null ? null : labelUpload.certifierEmail(),
                labelUpload == null ? null : labelUpload.marketplaceEmail()
        );
        requireComplete(settings, "legacy single-tenant configuration (app.*, adapter-identity.*, retry.*)");
        return settings;
    }

    private static void requireComplete(TenantSettings s, String where) {
        List<String> missing = new ArrayList<>();
        if (isBlank(s.issuerUrl())) missing.add("issuer-url");
        if (isBlank(s.verifierUrl())) missing.add("verifier-url");
        if (isBlank(s.credentialSubjectDidKey())) missing.add("credential-subject-did-key");
        if (isBlank(s.jwtCredential())) missing.add("jwt-credential");
        if (isBlank(s.privateKey())) missing.add("private-key");
        // The retry notice recipients stay optional, as before EUD-392: the retry service skips a blank
        // recipient (ProcedureRetryServiceImpl), and a deployment without them must still start.
        if (!missing.isEmpty()) {
            throw new IllegalStateException(where + " is missing " + String.join(", ", missing));
        }
    }

    private static void requireValidSlug(String slug, String where) {
        if (slug == null || !TENANT_PATTERN.matcher(slug).matches()) {
            throw new IllegalStateException(where + ": invalid tenant name '" + slug + "'");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
