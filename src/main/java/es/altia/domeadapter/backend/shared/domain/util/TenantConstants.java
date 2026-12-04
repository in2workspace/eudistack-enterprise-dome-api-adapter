package es.altia.domeadapter.backend.shared.domain.util;

import java.util.regex.Pattern;

public final class TenantConstants {

    private TenantConstants() {
        throw new IllegalStateException("Utility class");
    }

    /** Header set by the CloudFront distribution (or local nginx) of each tenant. */
    public static final String TENANT_HEADER = "X-Tenant";

    /** Reactor Context and exchange attribute key; same key as the Issuer, the EBW and the platform SDK. */
    public static final String TENANT_CONTEXT_KEY = "tenantDomain";

    public static final Pattern TENANT_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_-]{0,62}$");
}
