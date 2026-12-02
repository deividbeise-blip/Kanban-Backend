package br.com.devbeise.spring_boot_kanban;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Sobe o contexto completo contra um PostgreSQL descartável (Testcontainers):
 * o Flyway aplica as migrations num banco vazio e o Hibernate (ddl-auto=validate)
 * confere o esquema contra as entidades.
 *
 * Precisa de Docker. Sem Docker, o teste é pulado em vez de falhar.
 * Os valores abaixo são fictícios e servem só para o teste.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "jwt.secret=test-only-secret-with-at-least-32-bytes-0123456789",
        "spring.mail.username=test@example.com",
        "spring.mail.password=test"
})
class SpringBootKanbanApplicationTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

    @Test
    void contextLoads() {
    }

}
