package br.com.devbeise.spring_boot_kanban.mcp;

import br.com.devbeise.spring_boot_kanban.service.PersonalAccessTokenService;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/**
 * Security of the MCP endpoint (/mcp), separate from the REST/WebSocket security in SecurityConfiguration,
 * which stays unchanged and keeps handling every other route.
 *
 * <ul>
 *   <li>This chain matches only the MCP endpoint and runs before the default chain.</li>
 *   <li>Only personal access tokens are accepted (no JWT, no session, no cookies, no CORS: the
 *       clients are AI assistants, not browsers).</li>
 *   <li>The MCP server runs in stateless mode (spring.ai.mcp.server.protocol=STATELESS): every request
 *       is independent and nothing is kept in memory between calls.</li>
 * </ul>
 */
@Configuration
public class McpSecurityConfiguration {

    @Bean
    @Order(1)
    public SecurityFilterChain mcpSecurityFilterChain(HttpSecurity http,
                                                      McpServerStreamableHttpProperties mcpProperties,
                                                      PersonalAccessTokenService tokenService,
                                                      McpRateLimiter rateLimiter) throws Exception {
        String endpoint = mcpProperties.getMcpEndpoint();
        return http
                .securityMatcher(endpoint, endpoint + "/**")
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority(PersonalAccessTokenAuthenticationFilter.AUTHORITY))
                .addFilterBefore(new PersonalAccessTokenAuthenticationFilter(tokenService, rateLimiter),
                        AuthorizationFilter.class)
                .build();
    }

    /**
     * Same transport Spring AI would create, plus a context extractor that hands the authenticated
     * caller to the tools through the MCP transport context.
     */
    @Bean
    public WebMvcStatelessServerTransport webMvcStatelessServerTransport(
            @Qualifier("mcpServerJsonMapper") JsonMapper jsonMapper,
            McpServerStreamableHttpProperties mcpProperties) {
        return WebMvcStatelessServerTransport.builder()
                .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
                .messageEndpoint(mcpProperties.getMcpEndpoint())
                .contextExtractor(request -> request.servletRequest().getAttribute(McpCaller.KEY) instanceof McpCaller caller
                        ? McpTransportContext.create(Map.of(McpCaller.KEY, caller))
                        : McpTransportContext.EMPTY)
                .build();
    }
}
