package es.altia.domeadapter.backend.shared.infrastructure.crypto;


import com.nimbusds.jose.crypto.bc.BouncyCastleProviderSingleton;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import es.altia.domeadapter.backend.shared.domain.util.UVarInt;
import org.bitcoinj.base.Base58;
import org.junit.jupiter.api.Test;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;

import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.legacyRegistry;
import static es.altia.domeadapter.backend.shared.infrastructure.config.TenantTestFixtures.multiTenantRegistry;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class CryptoComponentTest {

    @Test
    void buildsTheSameKeyAndDidKeyFromThePrivateKey() throws Exception {
        ECKey originalECKey = generateECKeyAndDidKey();
        String privateKeyHex = originalECKey.toECPrivateKey().getS().toString(16);

        ECKey ecKey = new CryptoComponent(legacyRegistry()).buildEcKeyFromPrivateKey(privateKeyHex);

        assertNotNull(ecKey);
        assertEquals(originalECKey.getCurve(), ecKey.getCurve());
        assertEquals(originalECKey.getD(), ecKey.getD());
        assertEquals(originalECKey.getX(), ecKey.getX());
        assertEquals(originalECKey.getY(), ecKey.getY());
        assertEquals(originalECKey.getKeyID(), ecKey.getKeyID());
    }

    @Test
    void acceptsAPrivateKeyWithThe0xPrefix() throws Exception {
        ECKey originalECKey = generateECKeyAndDidKey();
        String privateKeyHex = "0x" + originalECKey.toECPrivateKey().getS().toString(16);

        ECKey ecKey = new CryptoComponent(legacyRegistry()).buildEcKeyFromPrivateKey(privateKeyHex);

        assertEquals(originalECKey.getKeyID(), ecKey.getKeyID());
    }

    @Test
    void eachTenantHasItsOwnSigningKey() {
        CryptoComponent crypto = new CryptoComponent(multiTenantRegistry());

        assertNotEquals(crypto.signingKey("dome").getKeyID(), crypto.signingKey("dome-dev2").getKeyID());
        assertThrows(IllegalStateException.class, () -> crypto.signingKey("sandbox"));
    }

    private ECKey generateECKeyAndDidKey() throws NoSuchAlgorithmException, InvalidKeySpecException {
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("EC");
        keyPairGenerator.initialize(256);
        KeyPair keyPair = keyPairGenerator.generateKeyPair();
        ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        ECPrivateKey privateKey = (ECPrivateKey) keyPair.getPrivate();
        byte[] encodedKey = publicKey.getEncoded();
        KeyFactory keyFactory = KeyFactory.getInstance("EC", BouncyCastleProviderSingleton.getInstance());
        X509EncodedKeySpec keySpec = new X509EncodedKeySpec(encodedKey);
        org.bouncycastle.jcajce.provider.asymmetric.ec.BCECPublicKey bcPublicKey = (org.bouncycastle.jcajce.provider.asymmetric.ec.BCECPublicKey) keyFactory.generatePublic(keySpec);
        byte[] pubKeyBytes = bcPublicKey.getQ().getEncoded(true);
        int multiCodecKeyCodeForSecp256r1 = 0x1200;
        UVarInt codeVarInt = new UVarInt(multiCodecKeyCodeForSecp256r1);
        int totalLength = pubKeyBytes.length + codeVarInt.getLength();
        byte[] multicodecAndRawKey = new byte[totalLength];
        System.arraycopy(codeVarInt.getBytes(), 0, multicodecAndRawKey, 0, codeVarInt.getLength());
        System.arraycopy(pubKeyBytes, 0, multicodecAndRawKey, codeVarInt.getLength(), pubKeyBytes.length);
        String multiBase58Btc = Base58.encode(multicodecAndRawKey);
        String didKey = "did:key:z" + multiBase58Btc;
        
        return new ECKey.Builder(Curve.P_256, publicKey)
                .privateKey(privateKey)
                .keyID(didKey)
                .build();
    }
}


