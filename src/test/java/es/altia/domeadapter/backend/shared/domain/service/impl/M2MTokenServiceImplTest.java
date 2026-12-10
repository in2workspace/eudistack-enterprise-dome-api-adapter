package es.altia.domeadapter.backend.shared.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.ECKey;
import es.altia.domeadapter.backend.shared.domain.model.dto.VerifierOauth2AccessToken;
import es.altia.domeadapter.backend.shared.domain.service.JWTService;
import es.altia.domeadapter.backend.shared.domain.service.VerifierService;
import es.altia.domeadapter.backend.shared.infrastructure.config.TenantSettingsRegistry;
import es.altia.domeadapter.backend.shared.infrastructure.crypto.CryptoComponent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import static es.altia.domeadapter.backend.shared.domain.util.Constants.CLIENT_ASSERTION_TYPE_VALUE;
import static es.altia.domeadapter.backend.shared.domain.util.TenantConstants.TENANT_CONTEXT_KEY;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.appConfig;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.legacyRegistry;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.multiTenantRegistry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class M2MTokenServiceImplTest {

    private final JWTService jwtService = mock(JWTService.class);
    private final VerifierService verifierService = mock(VerifierService.class);

    private M2MTokenServiceImpl service(TenantSettingsRegistry registry, CryptoComponent crypto) {
        when(jwtService.generateJWT(anyString(), any(ECKey.class))).thenReturn("signed-jwt-token");
        when(verifierService.performTokenRequest(anyString())).thenReturn(Mono.just(
                VerifierOauth2AccessToken.builder().accessToken("token").build()));
        return new M2MTokenServiceImpl(jwtService, appConfig(registry), verifierService, crypto);
    }

    private static Map<String, String> form(String body) {
        return Arrays.stream(body.split("&"))
                .map(param -> param.split("=", 2))
                .collect(Collectors.toMap(
                        param -> URLDecoder.decode(param[0], StandardCharsets.UTF_8),
                        param -> URLDecoder.decode(param[1], StandardCharsets.UTF_8)));
    }

    @Test
    void getM2MToken_happyPath_returnsAccessToken() {
        TenantSettingsRegistry registry = legacyRegistry();
        M2MTokenServiceImpl m2m = service(registry, new CryptoComponent(registry));

        StepVerifier.create(m2m.getM2MToken())
                .assertNext(t -> assertThat(t.accessToken()).isEqualTo("token"))
                .verifyComplete();
    }

    @Test
    void getM2MToken_buildsTwoJwts_vpTokenAndClientAssertion() {
        TenantSettingsRegistry registry = legacyRegistry();
        service(registry, new CryptoComponent(registry)).getM2MToken().block();

        verify(jwtService, times(2)).generateJWT(anyString(), any(ECKey.class));
    }

    @Test
    void getM2MToken_formBodyContainsRequiredParams() {
        TenantSettingsRegistry registry = legacyRegistry();
        service(registry, new CryptoComponent(registry)).getM2MToken().block();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(verifierService).performTokenRequest(bodyCaptor.capture());
        assertThat(form(bodyCaptor.getValue()))
                .containsEntry("grant_type", "client_credentials")
                .containsEntry("client_id", "did:key:zlegacy")
                .containsEntry("client_assertion_type", CLIENT_ASSERTION_TYPE_VALUE)
                .containsEntry("client_assertion", "signed-jwt-token");
    }

    @Test
    void getM2MToken_multiTenant_usesTheIdentityOfTheRequestTenant() {
        TenantSettingsRegistry registry = multiTenantRegistry();
        CryptoComponent crypto = new CryptoComponent(registry);

        service(registry, crypto).getM2MToken()
                .contextWrite(ctx -> ctx.put(TENANT_CONTEXT_KEY, "dome-dev2"))
                .block();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(verifierService).performTokenRequest(bodyCaptor.capture());
        assertThat(form(bodyCaptor.getValue())).containsEntry("client_id", "did:key:zdev2");

        ArgumentCaptor<String> payloads = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<ECKey> keys = ArgumentCaptor.forClass(ECKey.class);
        verify(jwtService, times(2)).generateJWT(payloads.capture(), keys.capture());
        assertThat(keys.getAllValues()).allMatch(k -> k.equals(crypto.signingKey("dome-dev2")));
        assertThat(payloads.getAllValues())
                .anyMatch(p -> p.contains("https://verifier.dome-marketplace-dev2.org/verifier"))
                .noneMatch(p -> p.contains("dome-marketplace-sbx"));
    }

    @Test
    void getM2MToken_timeClaimsAreInSecondsWithATwoMinuteLifetime() throws Exception {
        TenantSettingsRegistry registry = legacyRegistry();
        long before = Instant.now().getEpochSecond();
        service(registry, new CryptoComponent(registry)).getM2MToken().block();
        long after = Instant.now().getEpochSecond();

        ArgumentCaptor<String> payloads = ArgumentCaptor.forClass(String.class);
        verify(jwtService, times(2)).generateJWT(payloads.capture(), any(ECKey.class));
        ObjectMapper mapper = new ObjectMapper();
        for (String payload : payloads.getAllValues()) {
            JsonNode claims = mapper.readTree(payload);
            long iat = claims.get("iat").asLong();
            assertThat(iat).isBetween(before, after);
            assertThat(claims.get("exp").asLong() - iat).isEqualTo(120);
        }
    }

    @Test
    void getM2MToken_multiTenant_withoutTenant_fails() {
        TenantSettingsRegistry registry = multiTenantRegistry();

        StepVerifier.create(service(registry, new CryptoComponent(registry)).getM2MToken())
                .expectError(IllegalStateException.class)
                .verify();
    }

    @Test
    void getM2MToken_whenVerifierFails_propagatesError() {
        TenantSettingsRegistry registry = legacyRegistry();
        M2MTokenServiceImpl m2m = service(registry, new CryptoComponent(registry));
        when(verifierService.performTokenRequest(anyString()))
                .thenReturn(Mono.error(new RuntimeException("verifier unavailable")));

        StepVerifier.create(m2m.getM2MToken())
                .expectError(RuntimeException.class)
                .verify();
    }
}
