package br.com.devbeise.spring_boot_kanban.controller;

import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.dto.ChatMessageDto;
import br.com.devbeise.spring_boot_kanban.dto.SendChatMessageRequestDto;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import br.com.devbeise.spring_boot_kanban.service.ChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.Map;

/** STOMP side of the team chat. Access was already checked by StompAuthChannelInterceptor. */
@Slf4j
@Controller
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final SimpMessagingTemplate messagingTemplate;

    @MessageMapping("/teams/{teamId}/chat")
    public void sendMessage(@DestinationVariable Long teamId,
                            @Payload SendChatMessageRequestDto request,
                            Principal principal) {
        User sender = (User) ((UsernamePasswordAuthenticationToken) principal).getPrincipal();
        // Broadcast only after ChatService committed, so subscribers never see an unsaved message.
        ChatMessageDto saved = chatService.sendMessage(teamId, request.getContent(), sender);
        messagingTemplate.convertAndSend(topicFor(teamId), saved);
    }

    /** Errors after a successful CONNECT go to the sender only, without closing the connection. */
    @MessageExceptionHandler({IllegalArgumentException.class, AccessDeniedBusinessException.class,
            ResourceNotFoundException.class})
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public Map<String, Object> handleBusinessError(RuntimeException ex) {
        return Map.of("message", ex.getMessage());
    }

    @MessageExceptionHandler
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public Map<String, Object> handleUnexpectedError(Exception ex) {
        log.error("Unexpected error handling chat message", ex);
        return Map.of("message", "Erro interno no servidor.");
    }

    public static String topicFor(Long teamId) {
        return "/topic/teams/" + teamId + "/chat";
    }
}
