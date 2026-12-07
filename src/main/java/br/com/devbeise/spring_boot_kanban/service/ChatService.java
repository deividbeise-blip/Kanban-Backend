package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.database.model.ChatMessage;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.ChatMessageRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.dto.ChatMessageDto;
import br.com.devbeise.spring_boot_kanban.dto.ChatMessagePageDto;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ChatService {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 100;

    private final ChatMessageRepository chatMessageRepository;
    private final TeamRepository teamRepository;
    private final UserRepository userRepository;
    private final TeamAccessService teamAccessService;
    private final MessageSource messageSource;

    /**
     * Validates and stores a message from a team member. The caller broadcasts the
     * returned DTO after this method returns, i.e. after the transaction commits.
     */
    @Transactional
    public ChatMessageDto sendMessage(Long teamId, String content, User sender) {
        teamAccessService.requireMember(teamId, sender.getId());
        String text = validateContent(content);

        ChatMessage message = ChatMessage.builder()
                // References only: no SELECT for the team or the sender.
                .team(teamRepository.getReferenceById(teamId))
                .sender(userRepository.getReferenceById(sender.getId()))
                .content(text)
                // PostgreSQL keeps microseconds; truncating keeps the broadcast value equal to the stored one.
                .createdAt(Instant.now().truncatedTo(ChronoUnit.MICROS))
                .build();
        ChatMessage saved = chatMessageRepository.save(message);

        return ChatMessageDto.builder()
                .id(saved.getId())
                .teamId(teamId)
                .senderId(sender.getId())
                .senderName(sender.getName())
                .content(saved.getContent())
                .createdAt(saved.getCreatedAt())
                .build();
    }

    /**
     * Cursor-paginated history, newest page first. {@code before} is the id of a message
     * of this team; only older messages are returned. Size is clamped to [1, MAX_PAGE_SIZE].
     */
    @Transactional(readOnly = true)
    public ChatMessagePageDto getHistory(Long teamId, Long before, Integer size, User user) {
        teamAccessService.requireMember(teamId, user.getId());
        int pageSize = clampSize(size);
        // One extra row tells whether there is an older page, without a COUNT query.
        PageRequest limit = PageRequest.of(0, pageSize + 1);

        List<ChatMessage> rows;
        if (before == null) {
            rows = chatMessageRepository.findLatest(teamId, limit);
        } else {
            ChatMessage cursor = chatMessageRepository.findByIdAndTeamId(before, teamId)
                    .orElseThrow(() -> new ResourceNotFoundException("Mensagem não encontrada."));
            rows = chatMessageRepository.findOlderThan(teamId, cursor.getCreatedAt(), cursor.getId(), limit);
        }

        boolean hasMore = rows.size() > pageSize;
        List<ChatMessage> page = new ArrayList<>(hasMore ? rows.subList(0, pageSize) : rows);
        Collections.reverse(page);

        List<ChatMessageDto> messages = page.stream().map(ChatService::toDto).toList();
        Long nextCursor = hasMore ? messages.getFirst().getId() : null;
        return ChatMessagePageDto.builder()
                .messages(messages)
                .nextCursor(nextCursor)
                .hasMore(hasMore)
                .build();
    }

    private String validateContent(String content) {
        String text = content == null ? "" : content.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(message("chat.content.required"));
        }
        if (text.length() > ChatMessage.MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException(message("chat.content.size", String.valueOf(ChatMessage.MAX_CONTENT_LENGTH)));
        }
        return text;
    }

    private String message(String key, Object... args) {
        return messageSource.getMessage(key, args, LocaleContextHolder.getLocale());
    }

    private static int clampSize(Integer size) {
        if (size == null) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.max(1, Math.min(size, MAX_PAGE_SIZE));
    }

    private static ChatMessageDto toDto(ChatMessage message) {
        return ChatMessageDto.builder()
                .id(message.getId())
                .teamId(message.getTeam().getId())
                .senderId(message.getSender().getId())
                .senderName(message.getSender().getName())
                .content(message.getContent())
                .createdAt(message.getCreatedAt())
                .build();
    }
}
