package br.com.devbeise.spring_boot_kanban.config;

import br.com.devbeise.spring_boot_kanban.service.BrevoEmailClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Com BREVO_API_KEY definida, os e-mails saem pela API HTTP do Brevo.
 * Sem ela, o EmailService usa o JavaMailSender (SMTP), como no desenvolvimento local.
 */
@Configuration
public class EmailConfig {

    @Bean
    @Conditional(BrevoApiKeyPresent.class)
    public BrevoEmailClient brevoEmailClient(
            @Value("${app.mail.brevo.api-key}") String apiKey,
            @Value("${app.mail.brevo.base-url}") String baseUrl,
            @Value("${app.mail.from}") String fromEmail,
            @Value("${app.mail.from-name}") String fromName,
            @Value("${app.mail.timeout-ms}") long timeoutMs) {

        if (!StringUtils.hasText(fromEmail)) {
            throw new IllegalStateException("MAIL_FROM é obrigatório quando BREVO_API_KEY está definida.");
        }

        Duration timeout = Duration.ofMillis(timeoutMs);
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(timeout);

        // Buffering: envia Content-Length em vez de corpo "chunked" (mais compatível com APIs e proxies).
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(new BufferingClientHttpRequestFactory(requestFactory));

        return new BrevoEmailClient(builder, apiKey.trim(), fromEmail.trim(), fromName);
    }

    /** Ativa o Brevo só quando a chave tem conteúdo (variável vazia conta como ausente). */
    static class BrevoApiKeyPresent implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return StringUtils.hasText(context.getEnvironment().getProperty("app.mail.brevo.api-key"));
        }
    }
}
