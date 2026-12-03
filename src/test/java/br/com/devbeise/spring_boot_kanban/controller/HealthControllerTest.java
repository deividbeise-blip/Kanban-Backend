package br.com.devbeise.spring_boot_kanban.controller;

import br.com.devbeise.spring_boot_kanban.config.JWTAuthenticationFilter;
import br.com.devbeise.spring_boot_kanban.config.SecurityConfiguration;
import br.com.devbeise.spring_boot_kanban.config.TokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sobe só a camada web com a configuração de segurança real, sem banco nem Docker,
 * para garantir que o ping é público e não toca no carregamento de usuário.
 */
@WebMvcTest(HealthController.class)
@Import({SecurityConfiguration.class, JWTAuthenticationFilter.class})
class HealthControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private TokenProvider tokenProvider;
    @MockitoBean private UserDetailsService userDetailsService;

    @Test
    void pingWithoutTokenReturnsPong() throws Exception {
        mockMvc.perform(get("/ping"))
                .andExpect(status().isOk())
                .andExpect(content().string("pong"));

        verifyNoInteractions(tokenProvider, userDetailsService);
    }

    @Test
    void pingIgnoresBearerTokenSoItNeverLoadsUser() throws Exception {
        mockMvc.perform(get("/ping").header("Authorization", "Bearer qualquer-token"))
                .andExpect(status().isOk())
                .andExpect(content().string("pong"));

        verifyNoInteractions(tokenProvider, userDetailsService);
    }
}
