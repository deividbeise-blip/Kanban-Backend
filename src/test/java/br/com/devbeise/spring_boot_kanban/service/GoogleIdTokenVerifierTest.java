package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.dto.GoogleUserInfo;
import br.com.devbeise.spring_boot_kanban.exception.InvalidTokenException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the real decoder and validators with tokens signed by a local RSA key
 * standing in for Google's JWK set, so no request is made to Google.
 */
class GoogleIdTokenVerifierTest {

    private static final String CLIENT_ID = "test-client-id.apps.googleusercontent.com";
    private static final String ISSUER = "https://accounts.google.com";
    private static final String EMAIL = "ana@example.com";

    private static KeyPair googleKeys;
    private static KeyPair otherKeys;

    private GoogleIdTokenVerifier verifier;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        googleKeys = generator.generateKeyPair();
        otherKeys = generator.generateKeyPair();
    }

    @BeforeEach
    void setUp() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) googleKeys.getPublic()).build();
        decoder.setJwtValidator(GoogleIdTokenVerifier.googleTokenValidator(CLIENT_ID));
        verifier = new GoogleIdTokenVerifier(decoder);
    }

    @Test
    void acceptsValidTokenAndExtractsUserInfo() throws Exception {
        GoogleUserInfo info = verifier.verify(sign(validClaims().build(), googleKeys));

        assertEquals(EMAIL, info.email());
        assertEquals("Ana Souza", info.name());
        assertTrue(info.emailVerified());
    }

    @Test
    void acceptsIssuerWithoutScheme() throws Exception {
        String token = sign(validClaims().issuer("accounts.google.com").build(), googleKeys);

        assertEquals(EMAIL, verifier.verify(token).email());
    }

    @Test
    void reportsUnverifiedEmail() throws Exception {
        String token = sign(validClaims().claim("email_verified", false).build(), googleKeys);

        assertFalse(verifier.verify(token).emailVerified());
    }

    @Test
    void rejectsWrongAudience() throws Exception {
        String token = sign(validClaims().audience("another-client-id").build(), googleKeys);

        assertThrows(InvalidTokenException.class, () -> verifier.verify(token));
    }

    @Test
    void rejectsWrongIssuer() throws Exception {
        String token = sign(validClaims().issuer("https://evil.example.com").build(), googleKeys);

        assertThrows(InvalidTokenException.class, () -> verifier.verify(token));
    }

    @Test
    void rejectsExpiredToken() throws Exception {
        Instant past = Instant.now().minusSeconds(3600);
        String token = sign(validClaims()
                .issueTime(Date.from(past.minusSeconds(3600)))
                .expirationTime(Date.from(past))
                .build(), googleKeys);

        assertThrows(InvalidTokenException.class, () -> verifier.verify(token));
    }

    @Test
    void rejectsTokenWithoutExpiration() throws Exception {
        String token = sign(validClaims().expirationTime(null).build(), googleKeys);

        assertThrows(InvalidTokenException.class, () -> verifier.verify(token));
    }

    @Test
    void rejectsTokenSignedByAnotherKey() throws Exception {
        String token = sign(validClaims().build(), otherKeys);

        assertThrows(InvalidTokenException.class, () -> verifier.verify(token));
    }

    @Test
    void rejectsTokenWithoutEmail() throws Exception {
        String token = sign(validClaims().claim("email", null).build(), googleKeys);

        assertThrows(InvalidTokenException.class, () -> verifier.verify(token));
    }

    @Test
    void rejectsMalformedToken() {
        assertThrows(InvalidTokenException.class, () -> verifier.verify("not-a-jwt"));
    }

    @Test
    void rejectsEveryTokenWhenClientIdIsNotConfigured() throws Exception {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) googleKeys.getPublic()).build();
        decoder.setJwtValidator(GoogleIdTokenVerifier.googleTokenValidator(""));
        GoogleIdTokenVerifier unconfigured = new GoogleIdTokenVerifier(decoder);
        String token = sign(validClaims().build(), googleKeys);

        assertThrows(InvalidTokenException.class, () -> unconfigured.verify(token));
    }

    private static JWTClaimsSet.Builder validClaims() {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(CLIENT_ID)
                .subject("1234567890")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(3600)))
                .claim("email", EMAIL)
                .claim("email_verified", true)
                .claim("name", "Ana Souza");
    }

    private static String sign(JWTClaimsSet claims, KeyPair keys) throws Exception {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).build();
        SignedJWT jwt = new SignedJWT(header, claims);
        jwt.sign(new RSASSASigner(keys.getPrivate()));
        return jwt.serialize();
    }
}
