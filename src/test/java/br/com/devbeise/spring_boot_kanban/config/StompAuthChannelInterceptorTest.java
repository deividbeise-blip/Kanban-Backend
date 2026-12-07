package br.com.devbeise.spring_boot_kanban.config;

import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import br.com.devbeise.spring_boot_kanban.service.TeamAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Fast checks of the STOMP rules without a server; the end-to-end flow is in ChatWebSocketIntegrationTest. */
@ExtendWith(MockitoExtension.class)
class StompAuthChannelInterceptorTest {

    private static final Long TEAM_ID = 7L;

    @Mock private TokenProvider tokenProvider;
    @Mock private UserDetailsService userDetailsService;
    @Mock private TeamAccessService teamAccessService;

    private StompAuthChannelInterceptor interceptor;
    private final MessageChannel channel = mock(MessageChannel.class);
    private User user;

    @BeforeEach
    void setUp() {
        interceptor = new StompAuthChannelInterceptor(tokenProvider, userDetailsService, teamAccessService);
        user = User.builder().id(1L).name("Ana").email("ana@example.com").build();
    }

    // ---------- CONNECT ----------

    @Test
    void connectWithoutTokenIsRejected() {
        MessageDeliveryException ex = assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(connect(null), channel));

        assertEquals(StompAuthChannelInterceptor.INVALID_TOKEN_MESSAGE, ex.getMessage());
        verifyNoInteractions(tokenProvider, userDetailsService);
    }

    @Test
    void connectWithNonBearerHeaderIsRejected() {
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(connect("Basic abc"), channel));
        verifyNoInteractions(tokenProvider, userDetailsService);
    }

    @Test
    void connectWithInvalidTokenIsRejected() {
        when(tokenProvider.isAccessTokenValid("bad")).thenReturn(false);

        MessageDeliveryException ex = assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(connect("Bearer bad"), channel));

        assertEquals(StompAuthChannelInterceptor.INVALID_TOKEN_MESSAGE, ex.getMessage());
        verifyNoInteractions(userDetailsService);
    }

    @Test
    void connectWithTokenOfDeletedUserIsRejected() {
        when(tokenProvider.isAccessTokenValid("good")).thenReturn(true);
        when(tokenProvider.getUsername("good")).thenReturn("gone@example.com");
        when(userDetailsService.loadUserByUsername(anyString())).thenThrow(new UsernameNotFoundException("x"));

        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(connect("Bearer good"), channel));
    }

    @Test
    void connectWithValidTokenSetsUserOnSession() {
        when(tokenProvider.isAccessTokenValid("good")).thenReturn(true);
        when(tokenProvider.getUsername("good")).thenReturn(user.getEmail());
        when(userDetailsService.loadUserByUsername(user.getEmail())).thenReturn(user);

        Message<?> message = connect("Bearer good");
        interceptor.preSend(message, channel);

        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        UsernamePasswordAuthenticationToken auth =
                assertInstanceOf(UsernamePasswordAuthenticationToken.class, accessor.getUser());
        assertSame(user, auth.getPrincipal());
    }

    // ---------- SUBSCRIBE ----------

    @Test
    void memberCanSubscribeToTeamChat() {
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/teams/7/chat", user), channel);

        verify(teamAccessService).requireMember(TEAM_ID, user.getId());
    }

    @Test
    void nonMemberCannotSubscribeToTeamChat() {
        doThrow(new AccessDeniedBusinessException("Você não faz parte desta equipe."))
                .when(teamAccessService).requireMember(TEAM_ID, user.getId());

        MessageDeliveryException ex = assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/teams/7/chat", user), channel));

        assertEquals("Você não faz parte desta equipe.", ex.getMessage());
    }

    @Test
    void memberCanSubscribeToTeamBoard() {
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/teams/7/board", user), channel);

        verify(teamAccessService).requireMember(TEAM_ID, user.getId());
    }

    @Test
    void nonMemberCannotSubscribeToTeamBoard() {
        doThrow(new AccessDeniedBusinessException("Você não faz parte desta equipe."))
                .when(teamAccessService).requireMember(TEAM_ID, user.getId());

        MessageDeliveryException ex = assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/teams/7/board", user), channel));

        assertEquals("Você não faz parte desta equipe.", ex.getMessage());
    }

    @Test
    void clientsCannotSendToTeamBoard() {
        for (String destination : List.of("/app/teams/7/board", "/topic/teams/7/board")) {
            MessageDeliveryException ex = assertThrows(MessageDeliveryException.class,
                    () -> interceptor.preSend(frame(StompCommand.SEND, destination, user), channel),
                    destination);
            assertEquals(StompAuthChannelInterceptor.DESTINATION_NOT_ALLOWED_MESSAGE, ex.getMessage());
        }
        verifyNoInteractions(teamAccessService);
    }

    @Test
    void subscribeWithoutAuthenticatedUserIsRejected() {
        assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/topic/teams/7/chat", null), channel));
        verifyNoInteractions(teamAccessService);
    }

    @Test
    void subscribeToUnknownDestinationIsRejected() {
        for (String destination : List.of("/topic/teams/7", "/topic/teams/abc/chat", "/topic/teams/7/boards",
                "/topic/teams/7/board/x", "/topic/anything", "/queue/x")) {
            assertThrows(MessageDeliveryException.class,
                    () -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, destination, user), channel),
                    destination);
        }
        verifyNoInteractions(teamAccessService);
    }

    @Test
    void anyAuthenticatedUserCanSubscribeToOwnErrorQueue() {
        interceptor.preSend(frame(StompCommand.SUBSCRIBE, "/user/queue/errors", user), channel);
        verifyNoInteractions(teamAccessService);
    }

    // ---------- SEND ----------

    @Test
    void memberCanSendToTeamChat() {
        interceptor.preSend(frame(StompCommand.SEND, "/app/teams/7/chat", user), channel);

        verify(teamAccessService).requireMember(TEAM_ID, user.getId());
    }

    @Test
    void nonMemberCannotSendToTeamChat() {
        doThrow(new AccessDeniedBusinessException("Você não faz parte desta equipe."))
                .when(teamAccessService).requireMember(TEAM_ID, user.getId());

        assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(frame(StompCommand.SEND, "/app/teams/7/chat", user), channel));
    }

    @Test
    void sendingStraightToBrokerTopicIsRejected() {
        MessageDeliveryException ex = assertThrows(MessageDeliveryException.class,
                () -> interceptor.preSend(frame(StompCommand.SEND, "/topic/teams/7/chat", user), channel));

        assertEquals(StompAuthChannelInterceptor.DESTINATION_NOT_ALLOWED_MESSAGE, ex.getMessage());
        verifyNoInteractions(teamAccessService);
    }

    // ---------- helpers ----------

    private static Message<byte[]> connect(String authorization) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        if (authorization != null) {
            accessor.addNativeHeader("Authorization", authorization);
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private static Message<byte[]> frame(StompCommand command, String destination, User user) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setDestination(destination);
        if (user != null) {
            accessor.setUser(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
        }
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
