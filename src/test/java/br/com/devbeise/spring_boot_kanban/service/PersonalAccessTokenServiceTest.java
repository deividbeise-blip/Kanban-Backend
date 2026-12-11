package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.database.model.PersonalAccessToken;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.PersonalAccessTokenRepository;
import br.com.devbeise.spring_boot_kanban.dto.CreatedPersonalAccessTokenDto;
import br.com.devbeise.spring_boot_kanban.dto.PersonalAccessTokenDto;
import br.com.devbeise.spring_boot_kanban.exception.BusinessRuleException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import br.com.devbeise.spring_boot_kanban.service.PersonalAccessTokenService.AuthenticatedToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PersonalAccessTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    @Mock private PersonalAccessTokenRepository tokenRepository;

    @InjectMocks private PersonalAccessTokenService tokenService;

    private User user;

    @BeforeEach
    void setUp() {
        tokenService.clock = Clock.fixed(NOW, ZoneOffset.UTC);
        user = User.builder().id(1L).name("Ana").email("ana@example.com").build();
    }

    // ---------- create ----------

    @Test
    void createReturnsRawTokenOnceAndStoresOnlyItsHash() {
        when(tokenRepository.countByUserIdAndRevokedAtIsNull(user.getId())).thenReturn(0L);
        when(tokenRepository.save(any(PersonalAccessToken.class))).thenAnswer(inv -> {
            PersonalAccessToken token = inv.getArgument(0);
            token.setId(7L);
            return token;
        });

        CreatedPersonalAccessTokenDto created = tokenService.create(user, "  Claude Code  ");

        String raw = created.getToken();
        assertTrue(raw.startsWith("kbn_"));
        assertTrue(raw.length() >= 40, "token must carry enough random characters");

        ArgumentCaptor<PersonalAccessToken> saved = ArgumentCaptor.forClass(PersonalAccessToken.class);
        verify(tokenRepository).save(saved.capture());
        PersonalAccessToken stored = saved.getValue();
        assertEquals(PersonalAccessTokenService.hash(raw), stored.getTokenHash());
        assertEquals(64, stored.getTokenHash().length());
        assertNotEquals(raw, stored.getTokenHash());
        assertFalse(stored.getTokenHash().contains(raw.substring(4)));
        assertEquals(raw.substring(0, 12), stored.getTokenPrefix());
        assertEquals("Claude Code", stored.getName());
        assertEquals(NOW, stored.getCreatedAt());
        assertEquals(7L, created.getId());
    }

    @Test
    void everyTokenIsDifferent() {
        assertNotEquals(PersonalAccessTokenService.generateRawToken(), PersonalAccessTokenService.generateRawToken());
    }

    @Test
    void createRefusesSixthActiveToken() {
        when(tokenRepository.countByUserIdAndRevokedAtIsNull(user.getId()))
                .thenReturn((long) PersonalAccessTokenService.MAX_ACTIVE_TOKENS);

        BusinessRuleException error = assertThrows(BusinessRuleException.class,
                () -> tokenService.create(user, "Sixth"));
        assertTrue(error.getMessage().contains("5 active tokens"));
        verify(tokenRepository, never()).save(any());
    }

    // ---------- list and revoke ----------

    @Test
    void listReturnsMetadataOnly() {
        when(tokenRepository.findAllByUserIdAndRevokedAtIsNullOrderByCreatedAtDesc(user.getId()))
                .thenReturn(List.of(token(3L, null, null)));

        List<PersonalAccessTokenDto> tokens = tokenService.listActive(user);

        assertEquals(1, tokens.size());
        assertEquals("kbn_abcd1234", tokens.getFirst().getTokenPrefix());
        // The DTO has no field for the raw token or the hash.
        assertTrue(java.util.Arrays.stream(PersonalAccessTokenDto.class.getDeclaredFields())
                .noneMatch(field -> field.getName().equals("token") || field.getName().equals("tokenHash")));
    }

    @Test
    void revokeSetsRevokedAt() {
        PersonalAccessToken token = token(3L, null, null);
        when(tokenRepository.findByIdAndUserId(3L, user.getId())).thenReturn(Optional.of(token));

        tokenService.revoke(user, 3L);

        assertEquals(NOW, token.getRevokedAt());
        verify(tokenRepository).save(token);
    }

    @Test
    void revokeOfSomeoneElsesTokenIsNotFound() {
        when(tokenRepository.findByIdAndUserId(3L, user.getId())).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> tokenService.revoke(user, 3L));
    }

    // ---------- authenticate ----------

    @Test
    void authenticateRejectsValuesThatAreNotPersonalAccessTokens() {
        assertTrue(tokenService.authenticate(null).isEmpty());
        assertTrue(tokenService.authenticate("eyJhbGciOiJIUzI1NiJ9.payload.signature").isEmpty());
        assertTrue(tokenService.authenticate("kbn_").isEmpty());
        verifyNoInteractions(tokenRepository);
    }

    @Test
    void authenticateRejectsUnknownToken() {
        when(tokenRepository.findByTokenHashWithUser(any())).thenReturn(Optional.empty());

        assertTrue(tokenService.authenticate("kbn_unknown-token-value-1234567890").isEmpty());
    }

    @Test
    void authenticateRejectsRevokedToken() {
        String raw = PersonalAccessTokenService.generateRawToken();
        when(tokenRepository.findByTokenHashWithUser(PersonalAccessTokenService.hash(raw)))
                .thenReturn(Optional.of(token(3L, null, NOW.minusSeconds(1))));

        assertTrue(tokenService.authenticate(raw).isEmpty());
        verify(tokenRepository, never()).touchLastUsedAt(anyLong(), any(), any());
    }

    @Test
    void authenticateAcceptsActiveTokenAndRecordsFirstUse() {
        String raw = PersonalAccessTokenService.generateRawToken();
        when(tokenRepository.findByTokenHashWithUser(PersonalAccessTokenService.hash(raw)))
                .thenReturn(Optional.of(token(3L, null, null)));

        Optional<AuthenticatedToken> result = tokenService.authenticate(raw);

        assertTrue(result.isPresent());
        assertEquals(3L, result.get().tokenId());
        assertEquals(user, result.get().user());
        verify(tokenRepository).touchLastUsedAt(3L, NOW, NOW.minus(PersonalAccessTokenService.LAST_USED_WRITE_INTERVAL));
    }

    @Test
    void lastUsedAtIsNotWrittenAgainWithinTheThrottleInterval() {
        String raw = PersonalAccessTokenService.generateRawToken();
        when(tokenRepository.findByTokenHashWithUser(PersonalAccessTokenService.hash(raw)))
                .thenReturn(Optional.of(token(3L, NOW.minus(Duration.ofMinutes(1)), null)));

        assertTrue(tokenService.authenticate(raw).isPresent());
        verify(tokenRepository, never()).touchLastUsedAt(anyLong(), any(), any());
    }

    @Test
    void lastUsedAtIsWrittenAgainAfterTheThrottleInterval() {
        String raw = PersonalAccessTokenService.generateRawToken();
        when(tokenRepository.findByTokenHashWithUser(PersonalAccessTokenService.hash(raw)))
                .thenReturn(Optional.of(token(3L, NOW.minus(Duration.ofMinutes(6)), null)));

        assertTrue(tokenService.authenticate(raw).isPresent());
        verify(tokenRepository).touchLastUsedAt(anyLong(), any(), any());
    }

    private PersonalAccessToken token(Long id, Instant lastUsedAt, Instant revokedAt) {
        return PersonalAccessToken.builder()
                .id(id).user(user).name("Laptop").tokenHash("h".repeat(64)).tokenPrefix("kbn_abcd1234")
                .createdAt(NOW.minus(Duration.ofDays(1))).lastUsedAt(lastUsedAt).revokedAt(revokedAt)
                .build();
    }
}
