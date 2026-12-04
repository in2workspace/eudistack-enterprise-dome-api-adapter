package es.altia.domeadapter.backend.shared.infrastructure.tenancy;

import es.altia.domeadapter.backend.shared.domain.exception.JWTVerificationException;
import es.altia.domeadapter.backend.shared.domain.service.VerifierService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_HEADER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * EUD-392 EC-05, EC-06 and AC-12 through the real filter chain (review round 3, W1): the tenant
 * filter answers before Spring Security validates any token, and a token of another tenant's
 * Verifier never reaches the Verifier.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.tenants.dome.issuer-url=https://issuer.dome-marketplace-sbx.org/issuer",
        "app.tenants.dome.verifier-url=https://verifier.dome-marketplace-sbx.org/verifier",
        "app.tenants.dome.credential-subject-did-key=did:key:zsbx",
        "app.tenants.dome.jwt-credential=dmMtc2J4",
        "app.tenants.dome.private-key=0000000000000000000000000000000000000000000000000000000000000001",
        "app.tenants.dome.label-upload-certifier-email=certifier-sbx@example.com",
        "app.tenants.dome.label-upload-marketplace-email=marketplace-sbx@example.com",
        "app.tenants.dome-dev2.issuer-url=https://issuer.dome-marketplace-dev2.org/issuer",
        "app.tenants.dome-dev2.verifier-url=https://verifier.dome-marketplace-dev2.org/verifier",
        "app.tenants.dome-dev2.credential-subject-did-key=did:key:zdev2",
        "app.tenants.dome-dev2.jwt-credential=dmMtZGV2Mg==",
        "app.tenants.dome-dev2.private-key=0000000000000000000000000000000000000000000000000000000000000002",
        "app.tenants.dome-dev2.label-upload-certifier-email=certifier-dev2@example.com",
        "app.tenants.dome-dev2.label-upload-marketplace-email=marketplace-dev2@example.com",
        "app.dome-adapter-enabled=true"
})
@AutoConfigureWebTestClient
class TenantSecurityChainTest {

    private static final String ISSUANCES = "/v1/issuances";
    private static final String SBX_VERIFIER = "https://verifier.dome-marketplace-sbx.org/verifier";
    private static final String DEV2_VERIFIER = "https://verifier.dome-marketplace-dev2.org/verifier";

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private VerifierService verifierService;

    /** An unsigned token: enough to reach the iss check, never accepted by the Verifier mock. */
    private static String token(String issuer) {
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        String header = b64.encodeToString("{\"alg\":\"ES256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = b64.encodeToString(("{\"iss\":\"" + issuer + "\",\"sub\":\"did:example:machine\",\"exp\":"
                + Instant.now().plusSeconds(600).getEpochSecond() + "}").getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".c2ln";
    }

    private WebTestClient.ResponseSpec post(String tenant, String bearer) {
        var request = webTestClient.post().uri(ISSUANCES)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        if (tenant != null) {
            request = request.header(TENANT_HEADER, tenant);
        }
        return request.bodyValue("{}").exchange();
    }

    @Test
    void aTenantNotServed_is404BeforeAnyTokenCheck() {
        post("sandbox", token(SBX_VERIFIER))
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.type").isEqualTo("tenant_not_found");

        verify(verifierService, never()).verifyToken(anyString());
    }

    @Test
    void withoutXTenant_is400BeforeAnyTokenCheck() {
        post(null, token(SBX_VERIFIER))
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.type").isEqualTo("invalid_tenant");

        verify(verifierService, never()).verifyToken(anyString());
    }

    @Test
    void anSbxTokenForDomeDev2_is401WithoutAskingTheVerifier() {
        post("dome-dev2", token(SBX_VERIFIER)).expectStatus().isUnauthorized();

        verify(verifierService, never()).verifyToken(anyString());
    }

    @Test
    void aDev2TokenForDomeDev2_reachesTheVerifier() {
        when(verifierService.verifyToken(anyString())).thenReturn(Mono.error(new JWTVerificationException("test: invalid signature")));

        post("dome-dev2", token(DEV2_VERIFIER)).expectStatus().isUnauthorized();

        verify(verifierService, times(1)).verifyToken(anyString());
    }

    @Test
    void healthNeedsNoTenant() {
        // The health status itself depends on the test environment (no SMTP): only the tenant filter matters here.
        webTestClient.get().uri("/health").exchange()
                .expectStatus().value(status -> assertThat(status).isNotIn(400, 404));
    }
}
