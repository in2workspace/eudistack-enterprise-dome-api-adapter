package es.altia.domeadapter.backend.shared.domain.service.impl;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import es.altia.domeadapter.backend.shared.domain.exception.JWTVerificationException;
import es.altia.domeadapter.backend.shared.domain.model.dto.OpenIDProviderMetadata;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Date;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static es.altia.domeadapter.backend.shared.domain.util.Constants.CONTENT_TYPE;
import static es.altia.domeadapter.backend.shared.domain.util.Constants.CONTENT_TYPE_APPLICATION_JSON;
import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_CONTEXT_KEY;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.appConfig;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.legacyRegistry;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.multiTenantRegistry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VerifierServiceImplTest {

    private static final String SBX_VERIFIER = "https://verifier.dome-marketplace-sbx.org/verifier";
    private static final String DEV2_VERIFIER = "https://verifier.dome-marketplace-dev2.org/verifier";

    @Test
    void getWellKnownInfo_shouldReturnOpenIDProviderMetadata() {
        String wellKnownInfoEndpoint = "https://verifier.example.com/.well-known/openid-configuration";

        OpenIDProviderMetadata metadata = OpenIDProviderMetadata.builder()
                .issuer("https://verifier.example.com")
                .authorizationEndpoint("https://verifier.example.com/authorize")
                .tokenEndpoint("https://verifier.example.com/token")
                .build();

        ExchangeFunction exchangeFunction = mock(ExchangeFunction.class);
        ClientResponse clientResponse = ClientResponse.create(HttpStatus.OK)
                .header(CONTENT_TYPE, CONTENT_TYPE_APPLICATION_JSON)
                .body("{\"issuer\":\"https://verifier.example.com\",\"authorization_endpoint\":\"https://verifier.example.com/authorize\",\"token_endpoint\":\"https://verifier.example.com/token\"}")
                .build();
        when(exchangeFunction.exchange(any())).thenReturn(Mono.just(clientResponse));

        VerifierServiceImpl verifierService = new VerifierServiceImpl(
                appConfig(legacyRegistry()), WebClient.builder().exchangeFunction(exchangeFunction).build());

        StepVerifier.create(verifierService.getWellKnownInfo())
                .expectNext(metadata)
                .verifyComplete();

        ArgumentCaptor<ClientRequest> requestCaptor = ArgumentCaptor.forClass(ClientRequest.class);
        verify(exchangeFunction).exchange(requestCaptor.capture());
        ClientRequest capturedRequest = requestCaptor.getValue();
        assertEquals(wellKnownInfoEndpoint, capturedRequest.url().toString());
        assertEquals(HttpMethod.GET, capturedRequest.method());
    }

    @Test
    void getWellKnownInfo_multiTenant_asksTheVerifierOfTheRequestTenant() {
        FakeVerifiers verifiers = new FakeVerifiers();
        VerifierServiceImpl verifierService = verifiers.service();

        StepVerifier.create(verifierService.getWellKnownInfo()
                        .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, "dome-dev2")))
                .assertNext(m -> assertThat(m.issuer()).isEqualTo(DEV2_VERIFIER))
                .verifyComplete();
        assertThat(verifiers.urls).containsExactly(DEV2_VERIFIER + "/.well-known/openid-configuration");
    }

    @Test
    void verifyToken_eachTenantUsesItsOwnVerifierKeys() throws JOSEException {
        FakeVerifiers verifiers = new FakeVerifiers();
        VerifierServiceImpl verifierService = verifiers.service();
        String sbxToken = token(verifiers.sbxKey, SBX_VERIFIER);
        String dev2Token = token(verifiers.dev2Key, DEV2_VERIFIER);

        StepVerifier.create(verifierService.verifyToken(sbxToken)
                        .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, "dome")))
                .verifyComplete();
        StepVerifier.create(verifierService.verifyToken(dev2Token)
                        .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, "dome-dev2")))
                .verifyComplete();

        assertThat(verifiers.urls).contains(SBX_VERIFIER + "/jwks", DEV2_VERIFIER + "/jwks");
    }

    @Test
    void verifyToken_aTokenOfAnotherTenantVerifierIsRejected() throws JOSEException {
        FakeVerifiers verifiers = new FakeVerifiers();
        VerifierServiceImpl verifierService = verifiers.service();
        // Prime the SBX JWKS cache first: it must not be reused for dome-dev2.
        StepVerifier.create(verifierService.verifyToken(token(verifiers.sbxKey, SBX_VERIFIER))
                        .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, "dome")))
                .verifyComplete();

        StepVerifier.create(verifierService.verifyToken(token(verifiers.sbxKey, SBX_VERIFIER))
                        .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, "dome-dev2")))
                .expectError(JWTVerificationException.class)
                .verify();
    }

    @Test
    void verifyToken_theJwksOfATenantIsFetchedOnce() throws JOSEException {
        FakeVerifiers verifiers = new FakeVerifiers();
        VerifierServiceImpl verifierService = verifiers.service();
        String dev2Token = token(verifiers.dev2Key, DEV2_VERIFIER);

        for (int i = 0; i < 2; i++) {
            StepVerifier.create(verifierService.verifyToken(dev2Token)
                            .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, "dome-dev2")))
                    .verifyComplete();
        }

        assertThat(verifiers.urls.stream().filter(u -> u.endsWith("/jwks"))).hasSize(1);
    }

    private static String token(ECKey key, String issuer) throws JOSEException {
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(key.getKeyID()).build(),
                new JWTClaimsSet.Builder()
                        .issuer(issuer)
                        .expirationTime(new Date(System.currentTimeMillis() + 60_000))
                        .build());
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    /** Two Verifiers (SBX and DEV2), each with its own metadata and its own signing key. */
    private static final class FakeVerifiers {
        final ECKey sbxKey;
        final ECKey dev2Key;
        final List<String> urls = new CopyOnWriteArrayList<>();

        FakeVerifiers() {
            try {
                sbxKey = new ECKeyGenerator(Curve.P_256).keyID("verifier-key").generate();
                dev2Key = new ECKeyGenerator(Curve.P_256).keyID("verifier-key").generate();
            } catch (JOSEException e) {
                throw new IllegalStateException(e);
            }
        }

        VerifierServiceImpl service() {
            ExchangeFunction exchange = request -> {
                String url = request.url().toString();
                urls.add(url);
                String base = url.startsWith(DEV2_VERIFIER) ? DEV2_VERIFIER : SBX_VERIFIER;
                ECKey key = base.equals(DEV2_VERIFIER) ? dev2Key : sbxKey;
                String body = url.endsWith("/jwks")
                        ? new JWKSet(key.toPublicJWK()).toString()
                        : "{\"issuer\":\"" + base + "\",\"jwks_uri\":\"" + base + "/jwks\"}";
                return Mono.just(ClientResponse.create(HttpStatus.OK)
                        .header(CONTENT_TYPE, CONTENT_TYPE_APPLICATION_JSON)
                        .body(body)
                        .build());
            };
            return new VerifierServiceImpl(appConfig(multiTenantRegistry()),
                    WebClient.builder().exchangeFunction(exchange).build());
        }
    }
}
