package br.com.devbeise.spring_boot_kanban.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SecurityConfigurationTest {

    @Test
    void parseOriginsAcceptsCommaSeparatedListIgnoringSpacesAndTrailingSlash() {
        List<String> origins = SecurityConfiguration.parseOrigins(
                " https://kanban.vercel.app/ ,http://localhost:5173,, ");

        assertEquals(List.of("https://kanban.vercel.app", "http://localhost:5173"), origins);
    }

    @Test
    void parseOriginsAcceptsSingleOrigin() {
        assertEquals(List.of("http://localhost:5173"), SecurityConfiguration.parseOrigins("http://localhost:5173"));
    }
}
