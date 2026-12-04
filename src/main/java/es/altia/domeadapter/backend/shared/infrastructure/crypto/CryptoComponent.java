package es.altia.domeadapter.backend.shared.infrastructure.crypto;

import com.nimbusds.jose.crypto.bc.BouncyCastleProviderSingleton;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import es.altia.domeadapter.backend.shared.domain.util.UVarInt;
import es.altia.domeadapter.backend.shared.infrastructure.config.TenantSettingsRegistry;
import lombok.extern.slf4j.Slf4j;
import org.bitcoinj.base.Base58;
import org.bouncycastle.jcajce.provider.asymmetric.ec.BCECPublicKey;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.spec.ECParameterSpec;
import org.bouncycastle.jce.spec.ECPrivateKeySpec;
import org.bouncycastle.jce.spec.ECPublicKeySpec;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Machine-identity signing keys, one per tenant, built at startup from the tenant settings
 * (EUD-392 P-13). The key id is the did:key derived from the public key.
 */
@Slf4j
@Component
public class CryptoComponent {

    private final Map<String, ECKey> signingKeys;

    public CryptoComponent(TenantSettingsRegistry registry) {
        Map<String, ECKey> keys = new LinkedHashMap<>();
        for (String tenant : registry.tenantIds()) {
            var settings = registry.find(tenant).orElseThrow();
            ECKey key = buildEcKeyFromPrivateKey(settings.privateKey());
            if (!key.getKeyID().equals(settings.credentialSubjectDidKey())) {
                log.warn("[TENANCY] Tenant {}: the configured did:key does not match the one derived from its private key", tenant);
            }
            keys.put(tenant, key);
        }
        this.signingKeys = Collections.unmodifiableMap(keys);
    }

    /** Signing key of the tenant; fails if the tenant is not served by this adapter. */
    public ECKey signingKey(String tenant) {
        ECKey key = signingKeys.get(tenant);
        if (key == null) {
            throw new IllegalStateException("No signing key for tenant " + tenant);
        }
        return key;
    }

    ECKey buildEcKeyFromPrivateKey(String privateKeyHex) {
        try {
            String hex = privateKeyHex.startsWith("0x") ? privateKeyHex.substring(2) : privateKeyHex;
            BigInteger privateKeyInt = new BigInteger(hex, 16);
            ECParameterSpec ecSpec   = ECNamedCurveTable.getParameterSpec("secp256r1");
            KeyFactory keyFactory    = KeyFactory.getInstance("EC", BouncyCastleProviderSingleton.getInstance());

            ECPrivateKeySpec privateKeySpec = new ECPrivateKeySpec(privateKeyInt, ecSpec);
            ECPrivateKey privateKey         = (ECPrivateKey) keyFactory.generatePrivate(privateKeySpec);

            ECPublicKeySpec publicKeySpec = new ECPublicKeySpec(ecSpec.getG().multiply(privateKeyInt), ecSpec);
            ECPublicKey publicKey         = (ECPublicKey) keyFactory.generatePublic(publicKeySpec);

            return new ECKey.Builder(Curve.P_256, publicKey)
                    .privateKey(privateKey)
                    .keyID(generateDidKey(publicKey))
                    .build();
        } catch (Exception e) {
            // Never include the key material in the message.
            throw new IllegalStateException("Error creating ECKey from private key", e);
        }
    }

    private String generateDidKey(ECPublicKey ecPublicKey) {
        try {
            byte[] encodedKey    = ecPublicKey.getEncoded();
            KeyFactory keyFactory = KeyFactory.getInstance("EC", BouncyCastleProviderSingleton.getInstance());

            X509EncodedKeySpec keySpec  = new X509EncodedKeySpec(encodedKey);
            BCECPublicKey bcPublicKey   = (BCECPublicKey) keyFactory.generatePublic(keySpec);
            byte[] pubKeyBytes          = bcPublicKey.getQ().getEncoded(true);

            String multiBase58Btc = convertRawKeyToMultiBase58Btc(pubKeyBytes, 0x1200);
            return "did:key:z" + multiBase58Btc;
        } catch (Exception e) {
            throw new IllegalStateException("Error converting public key to did:key: " + e.getMessage(), e);
        }
    }

    private String convertRawKeyToMultiBase58Btc(byte[] publicKey, int code) {
        UVarInt codeVarInt = new UVarInt(code);
        int totalLength    = publicKey.length + codeVarInt.getLength();
        byte[] combined    = new byte[totalLength];

        System.arraycopy(codeVarInt.getBytes(), 0, combined, 0, codeVarInt.getLength());
        System.arraycopy(publicKey, 0, combined, codeVarInt.getLength(), publicKey.length);

        return Base58.encode(combined);
    }
}
