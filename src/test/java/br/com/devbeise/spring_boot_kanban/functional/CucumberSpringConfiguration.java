package br.com.devbeise.spring_boot_kanban.functional;

import br.com.devbeise.spring_boot_kanban.PostgresIntegrationTest;
import br.com.devbeise.spring_boot_kanban.functional.support.FunctionalTestConfiguration;
import br.com.devbeise.spring_boot_kanban.service.GoogleIdTokenVerifier;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * The Spring context shared by every scenario: the full application on a random port, connected to the
 * PostgreSQL container declared in {@link PostgresIntegrationTest}.
 *
 * Test doubles (nothing leaves the machine):
 * <ul>
 *   <li>Emails: an in-memory mail sender (see {@link FunctionalTestConfiguration}). The Brevo API key is
 *       forced empty so the application always uses the mail sender, even if BREVO_API_KEY is set locally.</li>
 *   <li>Google: the ID token verifier is a Mockito mock, stubbed by the Google sign-in steps.</li>
 * </ul>
 */
@CucumberContextConfiguration
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "jwt.secret=test-only-secret-with-at-least-32-bytes-0123456789",
        "spring.mail.username=test@example.com",
        "spring.mail.password=test",
        "app.mail.brevo.api-key="
})
@Import(FunctionalTestConfiguration.class)
public class CucumberSpringConfiguration extends PostgresIntegrationTest {

    @MockitoBean
    private GoogleIdTokenVerifier googleIdTokenVerifier;
}
