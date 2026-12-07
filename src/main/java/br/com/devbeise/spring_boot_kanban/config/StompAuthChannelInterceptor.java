package br.com.devbeise.spring_boot_kanban.config;

import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import br.com.devbeise.spring_boot_kanban.service.TeamAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Authentication and authorization for STOMP frames coming from clients.
 *
 * <ul>
 *   <li>CONNECT: requires "Authorization: Bearer &lt;access token&gt;", validated with the same
 *       TokenProvider as the REST API. The user is loaded once and kept on the session.</li>
 *   <li>SUBSCRIBE: only /topic/teams/{teamId}/chat and /topic/teams/{teamId}/board (members only)
 *       and /user/queue/errors.</li>
 *   <li>SEND: only /app/teams/{teamId}/chat (members only). Sending straight to a broker
 *       destination is refused, so every message goes through ChatController.</li>
 * </ul>
 *
 * Throwing here makes Spring answer with a STOMP ERROR frame and close the connection.
 * No database connection is held between frames: each check is a single short query.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    // Team topics a member may subscribe to: the chat and the board. Clients never SEND to the board.
    static final Pattern TEAM_TOPIC = Pattern.compile("^/topic/teams/(\\d+)/(chat|board)$");
    static final Pattern TEAM_CHAT_SEND = Pattern.compile("^/app/teams/(\\d+)/chat$");
    static final String USER_ERROR_QUEUE = "/user/queue/errors";

    static final String INVALID_TOKEN_MESSAGE = "Token de acesso ausente ou inválido.";
    static final String NOT_AUTHENTICATED_MESSAGE = "Conexão não autenticada.";
    static final String DESTINATION_NOT_ALLOWED_MESSAGE = "Destino não permitido.";

    private final TokenProvider tokenProvider;
    private final UserDetailsService userDetailsService;
    private final TeamAccessService teamAccessService;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        switch (accessor.getCommand()) {
            case CONNECT, STOMP -> authenticate(message, accessor);
            case SUBSCRIBE -> authorizeSubscribe(message, accessor);
            case SEND -> authorizeSend(message, accessor);
            default -> { /* DISCONNECT, UNSUBSCRIBE, ACK, NACK: nothing to check */ }
        }
        return message;
    }

    private void authenticate(Message<?> message, StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader(AUTHORIZATION_HEADER);
        if (!StringUtils.hasText(header) || !header.startsWith(BEARER_PREFIX)) {
            throw reject(message, INVALID_TOKEN_MESSAGE, "missing bearer token on CONNECT");
        }

        String token = header.substring(BEARER_PREFIX.length());
        if (!tokenProvider.isAccessTokenValid(token)) {
            throw reject(message, INVALID_TOKEN_MESSAGE, "invalid access token on CONNECT");
        }

        UserDetails userDetails;
        try {
            userDetails = userDetailsService.loadUserByUsername(tokenProvider.getUsername(token));
        } catch (UsernameNotFoundException e) {
            throw reject(message, INVALID_TOKEN_MESSAGE, "token user no longer exists");
        }
        accessor.setUser(new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities()));
    }

    private void authorizeSubscribe(Message<?> message, StompHeaderAccessor accessor) {
        User user = requireUser(message, accessor);
        String destination = accessor.getDestination();

        if (USER_ERROR_QUEUE.equals(destination)) {
            return;
        }
        Matcher matcher = destination == null ? null : TEAM_TOPIC.matcher(destination);
        if (matcher == null || !matcher.matches()) {
            throw reject(message, DESTINATION_NOT_ALLOWED_MESSAGE, "subscribe to " + destination);
        }
        requireMember(message, Long.valueOf(matcher.group(1)), user);
    }

    private void authorizeSend(Message<?> message, StompHeaderAccessor accessor) {
        User user = requireUser(message, accessor);
        String destination = accessor.getDestination();

        Matcher matcher = destination == null ? null : TEAM_CHAT_SEND.matcher(destination);
        if (matcher == null || !matcher.matches()) {
            throw reject(message, DESTINATION_NOT_ALLOWED_MESSAGE, "send to " + destination);
        }
        requireMember(message, Long.valueOf(matcher.group(1)), user);
    }

    private void requireMember(Message<?> message, Long teamId, User user) {
        try {
            teamAccessService.requireMember(teamId, user.getId());
        } catch (AccessDeniedBusinessException e) {
            throw reject(message, e.getMessage(), "user " + user.getId() + " is not a member of team " + teamId);
        }
    }

    private User requireUser(Message<?> message, StompHeaderAccessor accessor) {
        Principal principal = accessor.getUser();
        if (principal instanceof UsernamePasswordAuthenticationToken auth && auth.getPrincipal() instanceof User user) {
            return user;
        }
        throw reject(message, NOT_AUTHENTICATED_MESSAGE, "frame without authenticated user");
    }

    /**
     * A MessagingException is passed through as is, so the client gets this message in the
     * ERROR frame instead of a generic "failed to send message to channel" text.
     */
    private MessageDeliveryException reject(Message<?> message, String userMessage, String logReason) {
        log.debug("Rejected STOMP frame: {}", logReason);
        return new MessageDeliveryException(message, userMessage);
    }
}
