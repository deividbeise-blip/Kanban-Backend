package br.com.devbeise.spring_boot_kanban.functional.support;

import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.awaitility.Awaitility.await;

/**
 * In-memory replacement for the SMTP sender. The application keeps building and "sending" its real
 * emails; they are stored here instead of leaving the machine, so steps can read the 2FA code or the
 * password reset link.
 */
public class CapturingMailSender extends JavaMailSenderImpl {

    private static final Duration EMAIL_TIMEOUT = Duration.ofSeconds(5);
    private static final String RESET_LINK_MARKER = "/reset-password?token=";
    private static final Pattern VERIFICATION_CODE = Pattern.compile("\\b(\\d{6})\\b");
    private static final Pattern RESET_TOKEN = Pattern.compile(Pattern.quote(RESET_LINK_MARKER) + "([A-Za-z0-9_-]+)");

    private final List<SimpleMailMessage> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(SimpleMailMessage simpleMessage) {
        sent.add(new SimpleMailMessage(simpleMessage));
    }

    @Override
    public void send(SimpleMailMessage... simpleMessages) {
        Arrays.stream(simpleMessages).forEach(this::send);
    }

    @Override
    protected void doSend(MimeMessage[] mimeMessages, Object[] originalMessages) {
        throw new UnsupportedOperationException("The application only sends plain text emails.");
    }

    public void clear() {
        sent.clear();
    }

    public List<SimpleMailMessage> sentTo(String email) {
        return sent.stream()
                .filter(message -> message.getTo() != null && Arrays.asList(message.getTo()).contains(email))
                .toList();
    }

    /** The 6-digit code of the most recent verification email sent to this address. */
    public String latestVerificationCode(String email) {
        SimpleMailMessage message = await().atMost(EMAIL_TIMEOUT)
                .until(() -> latest(email, false), Optional::isPresent)
                .orElseThrow();
        return extract(VERIFICATION_CODE, message, "verification code");
    }

    /** The token in the most recent password reset link. The reset email is sent asynchronously. */
    public String awaitPasswordResetToken(String email) {
        SimpleMailMessage message = await().atMost(EMAIL_TIMEOUT)
                .until(() -> latest(email, true), Optional::isPresent)
                .orElseThrow();
        return extract(RESET_TOKEN, message, "password reset token");
    }

    private Optional<SimpleMailMessage> latest(String email, boolean resetLink) {
        List<SimpleMailMessage> messages = sentTo(email).stream()
                .filter(message -> message.getText() != null
                        && message.getText().contains(RESET_LINK_MARKER) == resetLink)
                .toList();
        return messages.isEmpty() ? Optional.empty() : Optional.of(messages.getLast());
    }

    private static String extract(Pattern pattern, SimpleMailMessage message, String what) {
        Matcher matcher = pattern.matcher(message.getText());
        if (!matcher.find()) {
            throw new AssertionError("No " + what + " in the email: " + message.getText());
        }
        return matcher.group(1);
    }
}
