package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.database.model.PersonalAccessToken;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.PersonalAccessTokenRepository;
import br.com.devbeise.spring_boot_kanban.dto.CreatedPersonalAccessTokenDto;
import br.com.devbeise.spring_boot_kanban.dto.PersonalAccessTokenDto;
import br.com.devbeise.spring_boot_kanban.exception.BusinessRuleException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Personal access tokens (PAT) for the MCP endpoint.
 *
 * <ul>
 *   <li>Raw token: "kbn_" + 32 random bytes (SecureRandom, base64url). Returned only by {@link #create}.</li>
 *   <li>Stored: the SHA-256 hash of the raw token and its first characters (prefix), never the raw value.
 *       A plain hash (no salt, no BCrypt) is enough because the token has 256 bits of entropy, and it
 *       lets {@link #authenticate} find the token with one indexed lookup.</li>
 *   <li>At most {@value #MAX_ACTIVE_TOKENS} active (not revoked) tokens per user.</li>
 *   <li>last_used_at is written at most once every {@link #LAST_USED_WRITE_INTERVAL}, not on every call.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class PersonalAccessTokenService {

    public static final String TOKEN_PREFIX = "kbn_";
    public static final int MAX_ACTIVE_TOKENS = 5;
    static final Duration LAST_USED_WRITE_INTERVAL = Duration.ofMinutes(5);

    private static final int RANDOM_BYTES = 32;
    private static final int DISPLAY_PREFIX_LENGTH = TOKEN_PREFIX.length() + 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final PersonalAccessTokenRepository tokenRepository;
    // Not a bean: replaced only by unit tests.
    Clock clock = Clock.systemUTC();

    /** The authenticated owner of a valid token, and which token was used. */
    public record AuthenticatedToken(Long tokenId, User user) {
    }

    @Transactional
    public CreatedPersonalAccessTokenDto create(User user, String name) {
        if (tokenRepository.countByUserIdAndRevokedAtIsNull(user.getId()) >= MAX_ACTIVE_TOKENS) {
            throw new BusinessRuleException("You already have " + MAX_ACTIVE_TOKENS
                    + " active tokens. Revoke one before creating another.");
        }

        String rawToken = generateRawToken();
        PersonalAccessToken saved = tokenRepository.save(PersonalAccessToken.builder()
                .user(user)
                .name(name.trim())
                .tokenHash(hash(rawToken))
                .tokenPrefix(rawToken.substring(0, DISPLAY_PREFIX_LENGTH))
                .createdAt(Instant.now(clock))
                .build());

        return CreatedPersonalAccessTokenDto.builder()
                .id(saved.getId())
                .name(saved.getName())
                .tokenPrefix(saved.getTokenPrefix())
                .createdAt(saved.getCreatedAt())
                .token(rawToken)
                .build();
    }

    /** Active tokens of the user, newest first. */
    @Transactional(readOnly = true)
    public List<PersonalAccessTokenDto> listActive(User user) {
        return tokenRepository.findAllByUserIdAndRevokedAtIsNullOrderByCreatedAtDesc(user.getId()).stream()
                .map(PersonalAccessTokenService::toDto)
                .toList();
    }

    /** Only the owner can revoke. Someone else's token gives 404, so ids of other users are not revealed. */
    @Transactional
    public void revoke(User user, Long tokenId) {
        PersonalAccessToken token = tokenRepository.findByIdAndUserId(tokenId, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Token not found."));
        if (!token.isRevoked()) {
            token.setRevokedAt(Instant.now(clock));
            tokenRepository.save(token);
        }
    }

    /**
     * Checks a raw token from the Authorization header. Empty when it is malformed, unknown or revoked.
     * One SELECT (token + owner) and, at most once per write interval, one UPDATE of last_used_at.
     */
    @Transactional
    public Optional<AuthenticatedToken> authenticate(String rawToken) {
        if (rawToken == null || !rawToken.startsWith(TOKEN_PREFIX) || rawToken.length() <= DISPLAY_PREFIX_LENGTH) {
            return Optional.empty();
        }

        Optional<PersonalAccessToken> found = tokenRepository.findByTokenHashWithUser(hash(rawToken));
        if (found.isEmpty() || found.get().isRevoked()) {
            return Optional.empty();
        }

        PersonalAccessToken token = found.get();
        Instant now = Instant.now(clock);
        Instant olderThan = now.minus(LAST_USED_WRITE_INTERVAL);
        if (token.getLastUsedAt() == null || token.getLastUsedAt().isBefore(olderThan)) {
            tokenRepository.touchLastUsedAt(token.getId(), now, olderThan);
        }
        return Optional.of(new AuthenticatedToken(token.getId(), token.getUser()));
    }

    static String generateRawToken() {
        byte[] bytes = new byte[RANDOM_BYTES];
        RANDOM.nextBytes(bytes);
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static PersonalAccessTokenDto toDto(PersonalAccessToken token) {
        return PersonalAccessTokenDto.builder()
                .id(token.getId())
                .name(token.getName())
                .tokenPrefix(token.getTokenPrefix())
                .createdAt(token.getCreatedAt())
                .lastUsedAt(token.getLastUsedAt())
                .build();
    }
}
