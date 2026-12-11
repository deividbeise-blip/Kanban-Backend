package br.com.devbeise.spring_boot_kanban.functional.support;

import io.cucumber.spring.ScenarioScope;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

/**
 * Beans used only by the functional suite. A @TestConfiguration is excluded from component scanning,
 * so none of these leak into the contexts of the other integration tests.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FunctionalTestConfiguration {

    /** Replaces the SMTP sender: the application "sends" emails into memory, where steps read them. */
    @Bean
    @Primary
    public CapturingMailSender capturingMailSender() {
        return new CapturingMailSender();
    }

    @Bean
    public ApiClient apiClient(Environment environment) {
        return new ApiClient(environment);
    }

    /** Users, teams, tasks and the last response of the running scenario. A new instance per scenario. */
    @Bean
    @ScenarioScope
    public ScenarioState scenarioState() {
        return new ScenarioState();
    }

    @Bean
    public Accounts accounts(ApiClient apiClient, CapturingMailSender mailSender, ScenarioState state) {
        return new Accounts(apiClient, mailSender, state);
    }
}
