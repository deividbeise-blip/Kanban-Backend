package br.com.devbeise.spring_boot_kanban;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base dos testes de integração: contexto completo contra um PostgreSQL descartável
 * (Testcontainers). O Flyway aplica as migrations e o Hibernate valida o esquema.
 *
 * O container é compartilhado por todas as subclasses (sem @Container, para não ser
 * parado entre classes enquanto o contexto Spring fica em cache) e é removido pelo
 * Testcontainers ao fim da JVM. Sem Docker, os testes são pulados em vez de falhar.
 * Os valores abaixo são fictícios e servem só para o teste.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "jwt.secret=test-only-secret-with-at-least-32-bytes-0123456789",
        "spring.mail.username=test@example.com",
        "spring.mail.password=test"
})
public abstract class PostgresIntegrationTest {

    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");
}
