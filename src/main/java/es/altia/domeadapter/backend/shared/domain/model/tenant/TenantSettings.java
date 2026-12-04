package es.altia.domeadapter.backend.shared.domain.model.tenant;

/**
 * Everything the adapter needs to serve one DOME environment (EUD-392 P-13): the Issuer and
 * Verifier it talks to, its machine identity towards the Verifier and the recipients of the
 * label-upload retry notices.
 */
public record TenantSettings(
        String tenant,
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
        // Never print the private key or the machine credential.
        return "TenantSettings[tenant=" + tenant + ", issuerUrl=" + issuerUrl + ", verifierUrl=" + verifierUrl + "]";
    }
}
