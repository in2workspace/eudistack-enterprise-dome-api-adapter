package es.altia.domeadapter.backend.shared.domain.service.impl;

import java.util.*;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.jwk.ECKey;
import es.altia.domeadapter.backend.shared.domain.model.dto.VerifierOauth2AccessToken;
import es.altia.domeadapter.backend.shared.domain.model.tenant.TenantSettings;
import es.altia.domeadapter.backend.shared.domain.service.JWTService;
import es.altia.domeadapter.backend.shared.domain.service.M2MTokenService;
import es.altia.domeadapter.backend.shared.domain.service.VerifierService;
import es.altia.domeadapter.backend.shared.infrastructure.config.AppConfig;
import es.altia.domeadapter.backend.shared.infrastructure.crypto.CryptoComponent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.stream.Collectors;

import static es.altia.domeadapter.backend.shared.domain.util.Constants.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class M2MTokenServiceImpl implements M2MTokenService {

    private final JWTService jwtService;
    private final AppConfig appConfig;
    private final VerifierService verifierService;
    private final CryptoComponent cryptoComponent;

    /** Token of the machine identity of the current tenant, from that tenant's Verifier (EUD-392). */
    @Override
    public Mono<VerifierOauth2AccessToken> getM2MToken() {
        return appConfig.currentTenant()
                .map(this::getM2MFormUrlEncodeBodyValue)
                .flatMap(verifierService::performTokenRequest);
    }

    private String getM2MFormUrlEncodeBodyValue(TenantSettings tenant) {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put(OAuth2ParameterNames.GRANT_TYPE, CLIENT_CREDENTIALS_GRANT_TYPE_VALUE);
        parameters.put(OAuth2ParameterNames.CLIENT_ID, tenant.credentialSubjectDidKey());
        parameters.put(OAuth2ParameterNames.CLIENT_ASSERTION_TYPE, CLIENT_ASSERTION_TYPE_VALUE);
        parameters.put(OAuth2ParameterNames.CLIENT_ASSERTION, createClientAssertion(tenant));

        return parameters.entrySet()
                .stream()
                .map(entry -> formEncode(entry.getKey()) + "=" + formEncode(entry.getValue()))
                .collect(Collectors.joining("&"));
    }

    private String formEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private String createClientAssertion(TenantSettings tenant) {
        var signingKey = cryptoComponent.signingKey(tenant.tenant());
        String vcMachineString = getVCinJWTDecodedFromBase64(tenant.jwtCredential());
        String clientId = tenant.credentialSubjectDidKey();

        Instant issueTime = Instant.now();
        long iat = issueTime.getEpochSecond();
        long exp = issueTime.plus(
                CLIENT_ASSERTION_EXPIRATION_TIME,
                ChronoUnit.valueOf(CLIENT_ASSERTION_EXPIRATION_TIME_UNIT)
        ).getEpochSecond();

        String vpTokenJWTString = createVPTokenJWT(vcMachineString, clientId, iat, exp, signingKey);

        String vpTokenJWTBase64 = Base64.getEncoder()
                .encodeToString(vpTokenJWTString.getBytes(StandardCharsets.UTF_8));

        Payload payload = new Payload(Map.of(
                "sub", clientId,
                "iss", clientId,
                "aud", tenant.verifierUrl(),
                "iat", iat,
                "exp", exp,
                "jti", UUID.randomUUID(),
                "vp_token", vpTokenJWTBase64
        ));

        return jwtService.generateJWT(payload.toString(), signingKey);
    }

    private String createVPTokenJWT(String vcMachineString, String clientId, long iat, long exp,
                                    ECKey signingKey) {
        Map<String, Object> vp = createVP(vcMachineString, clientId);

        Payload payload = new Payload(Map.of(
                "sub", clientId,
                "iss", clientId,
                "nbf", iat,
                "iat", iat,
                "exp", exp,
                "jti", UUID.randomUUID(),
                "vp", vp
        ));

        return jwtService.generateJWT(payload.toString(), signingKey);
    }

    private Map<String, Object> createVP(String vcMachineString, String clientId) {
        return Map.of(
                "@context", List.of("https://www.w3.org/2018/credentials/v1"),
                "holder", clientId,
                "id", "urn:uuid:" + UUID.randomUUID(),
                "type", List.of("VerifiablePresentation"),
                "verifiableCredential", List.of(vcMachineString)
        );
    }

    private String getVCinJWTDecodedFromBase64(String vcTokenBase64) {
        byte[] vcTokenDecoded = Base64.getDecoder().decode(vcTokenBase64);
        return new String(vcTokenDecoded);
    }
}
