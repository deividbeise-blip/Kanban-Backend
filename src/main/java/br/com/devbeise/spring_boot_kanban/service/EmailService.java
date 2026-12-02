package br.com.devbeise.spring_boot_kanban.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Envia os e-mails da aplicação.
 * - Com BREVO_API_KEY: API HTTP do Brevo (produção, onde SMTP é bloqueado).
 * - Sem ela: SMTP via JavaMailSender (desenvolvimento local com Gmail).
 * Nos dois modos, falhas aparecem como {@link MailException}.
 */
@Slf4j
@Service
public class EmailService {

    private final BrevoEmailClient brevoClient;
    private final JavaMailSender mailSender;

    public EmailService(ObjectProvider<BrevoEmailClient> brevoClient, ObjectProvider<JavaMailSender> mailSender) {
        this.brevoClient = brevoClient.getIfAvailable();
        this.mailSender = mailSender.getIfAvailable();
        log.info("Envio de e-mail configurado via {}", this.brevoClient != null ? "API do Brevo" : "SMTP");
    }

    public void sendVerificationCode(String to, String code) {
        send(to,
                "Seu código de verificação - Kanban",
                "Seu código de verificação é: " + code + "\n\nEle expira em 15 minutos.");
    }

    // Assíncrono para a resposta de /forgot-password levar o mesmo tempo
    // exista ou não o e-mail (o envio denunciaria o cadastro pelo tempo).
    @Async
    public void sendPasswordResetLink(String to, String link) {
        try {
            send(to,
                    "Redefinição de senha - Kanban",
                    "Recebemos um pedido para redefinir sua senha.\n\n"
                            + "Acesse o link abaixo para criar uma nova senha:\n" + link
                            + "\n\nO link expira em 30 minutos e só pode ser usado uma vez."
                            + "\nSe você não fez esse pedido, ignore este e-mail.");
        } catch (MailException e) {
            log.error("Falha ao enviar e-mail de redefinição de senha", e);
        }
    }

    private void send(String to, String subject, String text) {
        if (brevoClient != null) {
            brevoClient.send(to, subject, text);
            return;
        }
        if (mailSender == null) {
            throw new MailSendException("Nenhum envio de e-mail configurado (defina BREVO_API_KEY ou o SMTP).");
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        mailSender.send(message);
    }
}
