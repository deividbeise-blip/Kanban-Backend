package br.com.devbeise.spring_boot_kanban.mcp;

import br.com.devbeise.spring_boot_kanban.service.PersonalAccessTokenService;
import br.com.devbeise.spring_boot_kanban.service.PersonalAccessTokenService.AuthenticatedToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/**
 * Authentication of the MCP endpoint, and only of it (see {@link McpSecurityConfiguration}).
 *
 * Accepts only "Authorization: Bearer kbn_..." personal access tokens: a normal JWT is rejected here,
 * and a personal access token is rejected everywhere else because the REST and WebSocket
 * authentication only accept JWTs. Each accepted request also counts against the per-token rate limit.
 *
 * Not a Spring bean on purpose: Spring Boot would otherwise register it as a servlet filter for
 * every route. The raw token is never logged.
 */
@Slf4j
public class PersonalAccessTokenAuthenticationFilter extends OncePerRequestFilter {

    static final String AUTHORITY = "MCP";
    static final String MISSING_TOKEN_MESSAGE =
            "Missing personal access token. Send the header 'Authorization: Bearer kbn_...'.";
    static final String NOT_A_PAT_MESSAGE =
            "The MCP endpoint only accepts personal access tokens (kbn_...). Create one in the Kanban app.";
    static final String INVALID_TOKEN_MESSAGE = "Invalid or revoked personal access token.";

    private static final String BEARER_PREFIX = "Bearer ";

    private final PersonalAccessTokenService tokenService;
    private final McpRateLimiter rateLimiter;

    public PersonalAccessTokenAuthenticationFilter(PersonalAccessTokenService tokenService, McpRateLimiter rateLimiter) {
        this.tokenService = tokenService;
        this.rateLimiter = rateLimiter;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (!StringUtils.hasText(header) || !header.startsWith(BEARER_PREFIX)) {
            unauthorized(response, MISSING_TOKEN_MESSAGE);
            return;
        }

        String rawToken = header.substring(BEARER_PREFIX.length()).trim();
        if (!rawToken.startsWith(PersonalAccessTokenService.TOKEN_PREFIX)) {
            unauthorized(response, NOT_A_PAT_MESSAGE);
            return;
        }

        Optional<AuthenticatedToken> authenticated = tokenService.authenticate(rawToken);
        if (authenticated.isEmpty()) {
            log.debug("Rejected MCP request: unknown or revoked personal access token");
            unauthorized(response, INVALID_TOKEN_MESSAGE);
            return;
        }

        AuthenticatedToken token = authenticated.get();
        McpRateLimiter.Decision decision = rateLimiter.tryAcquire(token.tokenId());
        if (!decision.allowed()) {
            log.info("MCP rate limit exceeded userId={} tokenId={}", token.user().getId(), token.tokenId());
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(decision.retryAfterSeconds()));
            writeError(response, HttpStatus.TOO_MANY_REQUESTS, "rate_limited",
                    "Rate limit exceeded: at most " + rateLimiter.requestsPerMinute()
                            + " MCP requests per minute per token. Retry in "
                            + decision.retryAfterSeconds() + " seconds.");
            return;
        }

        McpCaller caller = new McpCaller(token.user(), token.tokenId());
        request.setAttribute(McpCaller.KEY, caller);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                token.user(), null, List.of(new SimpleGrantedAuthority(AUTHORITY))));
        SecurityContextHolder.setContext(context);

        filterChain.doFilter(request, response);
    }

    private void unauthorized(HttpServletResponse response, String message) throws IOException {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"kanban-mcp\", error=\"invalid_token\"");
        writeError(response, HttpStatus.UNAUTHORIZED, "invalid_token", message);
    }

    private static void writeError(HttpServletResponse response, HttpStatus status, String error, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        // Messages are fixed strings written here (no user input), so they need no JSON escaping.
        response.getWriter().write("{\"error\":\"" + error + "\",\"message\":\"" + message + "\"}");
    }
}
