package br.com.devbeise.spring_boot_kanban.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailServiceTest {

    private final BrevoEmailClient brevo = mock(BrevoEmailClient.class);
    private final JavaMailSender smtp = mock(JavaMailSender.class);

    @Test
    void usesBrevoWhenClientIsConfigured() {
        EmailService service = new EmailService(provider(brevo), provider(smtp));

        service.sendVerificationCode("user@example.com", "123456");

        verify(brevo).send(eq("user@example.com"), anyString(), contains("123456"));
        verify(smtp, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void fallsBackToSmtpWithoutBrevo() {
        EmailService service = new EmailService(provider(null), provider(smtp));

        service.sendVerificationCode("user@example.com", "123456");

        verify(smtp).send(any(SimpleMailMessage.class));
    }

    @Test
    void verificationCodeFailurePropagatesMailException() {
        doThrow(new MailSendException("Brevo respondeu 401")).when(brevo).send(anyString(), anyString(), anyString());
        EmailService service = new EmailService(provider(brevo), provider(smtp));

        assertThrows(MailSendException.class, () -> service.sendVerificationCode("user@example.com", "123456"));
    }

    @Test
    void passwordResetFailureIsLoggedNotThrown() {
        doThrow(new MailSendException("Brevo respondeu 401")).when(brevo).send(anyString(), anyString(), anyString());
        EmailService service = new EmailService(provider(brevo), provider(smtp));

        service.sendPasswordResetLink("user@example.com", "http://localhost:5173/reset-password?token=x");
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(bean);
        return provider;
    }
}
