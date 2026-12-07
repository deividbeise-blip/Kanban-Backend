package br.com.devbeise.spring_boot_kanban.controller;

import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.dto.ChatMessagePageDto;
import br.com.devbeise.spring_boot_kanban.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** REST side of the team chat: message history with cursor pagination. */
@RestController
@RequestMapping("/api/teams/{teamId}/messages")
@RequiredArgsConstructor
public class ChatMessageController {

    private final ChatService chatService;

    /**
     * Without {@code before}, returns the latest messages. With {@code before=<messageId>},
     * returns messages older than that one. {@code size} defaults to 50, max 100.
     */
    @GetMapping
    public ResponseEntity<ChatMessagePageDto> getHistory(@PathVariable Long teamId,
                                                         @RequestParam(required = false) Long before,
                                                         @RequestParam(required = false) Integer size,
                                                         @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(chatService.getHistory(teamId, before, size, user));
    }
}
