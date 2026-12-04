package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.dto.GoogleUserInfo;
import br.com.devbeise.spring_boot_kanban.exception.InvalidTokenException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Verifies Google ID tokens sent by the frontend (Google Identity Services).
 *
 * The signature is checked against Google's public JWK set (fetched and cached by Nimbus),
 * and the token must have a Google issuer, our client id as audience and a valid expiration.
 * The email_verified claim is returned to the caller, which decides how to handle it.
 */
@Slf4j
@Component
public class GoogleIdTokenVerifier {

    static final String GOOGLE_JWK_SET_URI = "https://www.googleapis.com/oauth2/v3/certs";
    static final List<String> GOOGLE_ISSUERS = List.of("accounts.google.com", "https://accounts.google.com");

    private static final String INVALID_GOOGLE_TOKEN_ERROR = "Token do Google inválido ou expirado.";
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_EMAIL_VERIFIED = "email_verified";
    private static final String CLAIM_NAME = "name";

    private final JwtDecoder jwtDecoder;

    @Autowired
    public GoogleIdTokenVerifier(@Value("${app.google.client-id:}") String clientId) {
        this(createGoogleDecoder(clientId));
        if (!StringUtils.hasText(clientId)) {
            log.warn("GOOGLE_CLIENT_ID is not set: Google sign-in will reject every token");
        }
    }

    GoogleIdTokenVerifier(JwtDecoder jwtDecoder) {
        this.jwtDecoder = jwtDecoder;
    }

    public GoogleUserInfo verify(String idToken) {
        Jwt jwt;
        try {
            jwt = jwtDecoder.decode(idToken);
        } catch (BadJwtException e) {
            // Malformed token, bad signature or failed claim validation.
            // Other JwtExceptions (e.g. Google's JWK set unreachable) propagate as server errors.
            log.debug("Rejected Google ID token: {}", e.getMessage());
            throw new InvalidTokenException(INVALID_GOOGLE_TOKEN_ERROR);
        }

        String email = jwt.getClaimAsString(CLAIM_EMAIL);
        if (!StringUtils.hasText(email)) {
            throw new InvalidTokenException(INVALID_GOOGLE_TOKEN_ERROR);
        }

        return new GoogleUserInfo(email, jwt.getClaimAsString(CLAIM_NAME), isEmailVerified(jwt));
    }

    static OAuth2TokenValidator<Jwt> googleTokenValidator(String clientId) {
        return new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                new JwtClaimValidator<Instant>(JwtClaimNames.EXP, Objects::nonNull),
                new JwtClaimValidator<Object>(JwtClaimNames.ISS,
                        issuer -> issuer != null && GOOGLE_ISSUERS.contains(issuer.toString())),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        audience -> StringUtils.hasText(clientId) && audience != null && audience.contains(clientId))
        );
    }

    private static JwtDecoder createGoogleDecoder(String clientId) {
        // The JWK set is fetched lazily on the first decode, never at startup.
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(GOOGLE_JWK_SET_URI).build();
        decoder.setJwtValidator(googleTokenValidator(clientId));
        return decoder;
    }

    // Google sends a boolean, but some older tokens carry the string "true".
    private static boolean isEmailVerified(Jwt jwt) {
        Object value = jwt.getClaims().get(CLAIM_EMAIL_VERIFIED);
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }
}
