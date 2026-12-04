package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.config.TokenProvider;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.dto.GoogleLoginRequestDto;
import br.com.devbeise.spring_boot_kanban.dto.GoogleUserInfo;
import br.com.devbeise.spring_boot_kanban.dto.LoginRequestDto;
import br.com.devbeise.spring_boot_kanban.dto.LoginResponseDto;
import br.com.devbeise.spring_boot_kanban.exception.InvalidCredentialsException;
import br.com.devbeise.spring_boot_kanban.exception.InvalidTokenException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String ID_TOKEN = "google-id-token";
    private static final String EMAIL = "ana@example.com";

    @Mock private AuthenticationManager authenticationManager;
    @Mock private TokenProvider tokenProvider;
    @Mock private UserRepository userRepository;
    @Mock private UserService userService;
    @Mock private VerificationTokenService verificationTokenService;
    @Mock private EmailService emailService;
    @Mock private GoogleIdTokenVerifier googleIdTokenVerifier;

    @InjectMocks private AuthService authService;

    @Test
    void googleLoginCreatesUserWithoutPasswordWhenEmailIsNew() {
        User created = User.builder().id(1L).name("Ana Souza").email(EMAIL).build();
        when(googleIdTokenVerifier.verify(ID_TOKEN)).thenReturn(new GoogleUserInfo(EMAIL, "Ana Souza", true));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(userService.registerGoogleUser("Ana Souza", EMAIL)).thenReturn(created);
        stubTokens();

        LoginResponseDto response = authService.loginWithGoogle(new GoogleLoginRequestDto(ID_TOKEN));

        assertTokensIssued(response);
        verify(userService).registerGoogleUser("Ana Souza", EMAIL);
        verify(userService).updateLoginTimestamp(created);
        verifyNoInteractions(verificationTokenService, emailService, authenticationManager);
    }

    @Test
    void googleLoginUsesEmailPrefixAsNameWhenGoogleSendsNoName() {
        User created = User.builder().id(1L).name("ana").email(EMAIL).build();
        when(googleIdTokenVerifier.verify(ID_TOKEN)).thenReturn(new GoogleUserInfo(EMAIL, null, true));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(userService.registerGoogleUser("ana", EMAIL)).thenReturn(created);
        stubTokens();

        authService.loginWithGoogle(new GoogleLoginRequestDto(ID_TOKEN));

        verify(userService).registerGoogleUser("ana", EMAIL);
    }

    @Test
    void googleLoginSignsInExistingUserWithoutTwoFactor() {
        // Last login long ago: a password login would require the email 2FA code.
        User existing = User.builder().id(2L).name("Ana").email(EMAIL).password("$2a$hash")
                .lastLoginAt(LocalDateTime.now().minusDays(30)).build();
        when(googleIdTokenVerifier.verify(ID_TOKEN)).thenReturn(new GoogleUserInfo(EMAIL, "Ana", true));
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(existing));
        stubTokens();

        LoginResponseDto response = authService.loginWithGoogle(new GoogleLoginRequestDto(ID_TOKEN));

        assertTokensIssued(response);
        verify(userService, never()).registerGoogleUser(anyString(), anyString());
        verify(userService).updateLoginTimestamp(existing);
        verifyNoInteractions(verificationTokenService, emailService);
    }

    @Test
    void googleLoginRejectsInvalidToken() {
        when(googleIdTokenVerifier.verify(ID_TOKEN))
                .thenThrow(new InvalidTokenException("Token do Google inválido ou expirado."));

        InvalidTokenException ex = assertThrows(InvalidTokenException.class,
                () -> authService.loginWithGoogle(new GoogleLoginRequestDto(ID_TOKEN)));

        assertEquals("Token do Google inválido ou expirado.", ex.getMessage());
        verifyNoInteractions(userRepository, userService, tokenProvider);
    }

    @Test
    void googleLoginRejectsUnverifiedEmail() {
        when(googleIdTokenVerifier.verify(ID_TOKEN)).thenReturn(new GoogleUserInfo(EMAIL, "Ana", false));

        InvalidTokenException ex = assertThrows(InvalidTokenException.class,
                () -> authService.loginWithGoogle(new GoogleLoginRequestDto(ID_TOKEN)));

        assertEquals("O e-mail da conta Google não foi verificado.", ex.getMessage());
        verifyNoInteractions(userRepository, userService, tokenProvider);
    }

    @Test
    void passwordLoginRejectsUserWithoutPassword() {
        User googleUser = User.builder().id(3L).name("Ana").email(EMAIL).build();
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(googleUser));

        InvalidCredentialsException ex = assertThrows(InvalidCredentialsException.class,
                () -> authService.login(new LoginRequestDto(EMAIL, "any-password")));

        assertTrue(ex.getMessage().contains("Google"));
        verifyNoInteractions(authenticationManager, tokenProvider, verificationTokenService, emailService);
    }

    @Test
    void passwordLoginStillWorksForUserWithPassword() {
        User user = User.builder().id(4L).name("Ana").email(EMAIL).password("$2a$hash")
                .lastLoginAt(LocalDateTime.now()).build();
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        stubTokens();

        LoginResponseDto response = authService.login(new LoginRequestDto(EMAIL, "correct-password"));

        assertTokensIssued(response);
        verify(authenticationManager).authenticate(any());
    }

    private void stubTokens() {
        when(tokenProvider.gerarToken(EMAIL)).thenReturn("access");
        when(tokenProvider.gerarRefreshToken(EMAIL)).thenReturn("refresh");
    }

    private static void assertTokensIssued(LoginResponseDto response) {
        assertFalse(response.getRequiresTwoFactor());
        assertEquals("access", response.getAccessToken());
        assertEquals("refresh", response.getRefreshToken());
    }
}
