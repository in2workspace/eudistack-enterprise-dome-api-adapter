package es.altia.domeadapter.backend.shared.infrastructure.config.properties;

/**
 * One entry of {@code app.tenants.<slug>} (EUD-392 P-13). Lives in the EFS YAML: environment
 * variables cannot carry map keys with a hyphen such as {@code dome-dev2}. The private key is
 * referenced as a placeholder resolved from SSM, never written in the file.
 */
public record TenantProperties(
        String issuerUrl,
        String verifierUrl,
        String defaultLang,
        String credentialSubjectDidKey,
        String jwtCredential,
        String privateKey,
        String labelUploadCertifierEmail,
        String labelUploadMarketplaceEmail
) {
    @Override
    public String toString() {
        return "TenantProperties[issuerUrl=" + issuerUrl + ", verifierUrl=" + verifierUrl + "]";
    }
}
