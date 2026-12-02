package br.com.devbeise.spring_boot_kanban.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Envio de e-mail transacional pela API HTTP do Brevo (POST /v3/smtp/email).
 * Usa HTTPS, então funciona onde as portas SMTP são bloqueadas (ex.: Render gratuito).
 *
 * Qualquer falha vira {@link MailSendException}, a mesma família de exceção
 * ({@code MailException}) que o JavaMailSender lança no modo SMTP.
 */
@Slf4j
public class BrevoEmailClient {

    static final String SEND_PATH = "/v3/smtp/email";
    private static final int MAX_ERROR_BODY_CHARS = 500;

    private final RestClient restClient;
    private final Sender sender;

    /**
     * @param builder builder já configurado com base URL e timeouts (o teste injeta um servidor falso)
     */
    public BrevoEmailClient(RestClient.Builder builder, String apiKey, String fromEmail, String fromName) {
        this.restClient = builder
                .defaultHeader("api-key", apiKey)
                .defaultHeader("accept", MediaType.APPLICATION_JSON_VALUE)
                .build();
        this.sender = new Sender(fromName, fromEmail);
    }

    public void send(String to, String subject, String textContent) {
        SendEmailRequest body = new SendEmailRequest(sender, List.of(new Recipient(to)), subject, textContent);
        try {
            restClient.post()
                    .uri(SEND_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (request, response) -> {
                        String error = readLimited(response.getBody());
                        log.error("Brevo recusou o envio de e-mail: status={} resposta={}",
                                response.getStatusCode().value(), error);
                        throw new MailSendException(
                                "Brevo respondeu " + response.getStatusCode().value() + ": " + error);
                    })
                    .toBodilessEntity();
        } catch (MailSendException e) {
            throw e;
        } catch (RestClientException e) {
            // Timeout, DNS, conexão recusada etc.
            log.error("Falha de comunicação com a API do Brevo: {}", e.getMessage());
            throw new MailSendException("Falha de comunicação com a API do Brevo", e);
        }
    }

    private static String readLimited(InputStream body) throws IOException {
        String text = new String(body.readAllBytes(), StandardCharsets.UTF_8);
        return text.length() > MAX_ERROR_BODY_CHARS ? text.substring(0, MAX_ERROR_BODY_CHARS) + "..." : text;
    }

    record Sender(String name, String email) {
    }

    record Recipient(String email) {
    }

    record SendEmailRequest(Sender sender, List<Recipient> to, String subject, String textContent) {
    }
}
