package br.com.devbeise.spring_boot_kanban.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class BrevoEmailClientTest {

    private static final String BASE_URL = "https://api.brevo.test";
    private static final String FAKE_KEY = "fake-key-for-tests";

    private MockRestServiceServer server;
    private BrevoEmailClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new BrevoEmailClient(builder, FAKE_KEY, "no-reply@kanban.test", "Kanban");
    }

    @Test
    void sendPostsTransactionalEmailToBrevo() {
        server.expect(requestTo(BASE_URL + "/v3/smtp/email"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", FAKE_KEY))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.sender.email").value("no-reply@kanban.test"))
                .andExpect(jsonPath("$.sender.name").value("Kanban"))
                .andExpect(jsonPath("$.to[0].email").value("user@example.com"))
                .andExpect(jsonPath("$.subject").value("Assunto"))
                .andExpect(jsonPath("$.textContent").value("Corpo"))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"messageId\":\"<abc@smtp-relay.brevo.com>\"}"));

        client.send("user@example.com", "Assunto", "Corpo");

        server.verify();
    }

    @Test
    void sendThrowsMailExceptionWithBrevoErrorWhenApiRejects() {
        server.expect(requestTo(BASE_URL + "/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"unauthorized\",\"message\":\"Key not found\"}"));

        MailSendException ex = assertThrows(MailSendException.class,
                () -> client.send("user@example.com", "Assunto", "Corpo"));

        assertTrue(ex.getMessage().contains("401"));
        assertTrue(ex.getMessage().contains("Key not found"));
        assertTrue(!ex.getMessage().contains(FAKE_KEY), "a chave não pode aparecer na mensagem de erro");
        server.verify();
    }

    @Test
    void sendThrowsMailExceptionOnServerError() {
        server.expect(requestTo(BASE_URL + "/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(MailException.class, () -> client.send("user@example.com", "Assunto", "Corpo"));
        server.verify();
    }
}
