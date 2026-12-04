package es.altia.domeadapter.backend.shared.infrastructure.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "adapter-identity")
@Validated
public record AdapterIdentityProperties(
        String credentialSubjectDidKey,
        String jwtCredential,
        Crypto crypto
) {
    @ConstructorBinding
    public AdapterIdentityProperties(String credentialSubjectDidKey, String jwtCredential, Crypto crypto) {
        this.credentialSubjectDidKey = credentialSubjectDidKey;
        this.jwtCredential           = jwtCredential;
        this.crypto                  = crypto;
    }

    @Validated
    public record Crypto(String privateKey) {
        @Override
        public String toString() {
            return "Crypto[privateKey=***]";
        }
    }

    @Override
    public String toString() {
        // Never print the private key or the machine credential.
        return "AdapterIdentityProperties[credentialSubjectDidKey=" + credentialSubjectDidKey + "]";
    }
}
