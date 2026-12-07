package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.database.model.ChatMessage;
import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.ChatMessageRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.dto.ChatMessageDto;
import br.com.devbeise.spring_boot_kanban.dto.ChatMessagePageDto;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    private static final Long TEAM_ID = 10L;
    private static final String NOT_MEMBER = "Você não faz parte desta equipe.";

    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private TeamRepository teamRepository;
    @Mock private UserRepository userRepository;
    @Mock private TeamAccessService teamAccessService;

    private ChatService chatService;
    private User member;
    private User outsider;
    private Team team;

    @BeforeEach
    void setUp() {
        // Real messages.properties, so the tests also check the user-facing texts.
        ResourceBundleMessageSource messageSource = new ResourceBundleMessageSource();
        messageSource.setBasename("messages");
        messageSource.setDefaultEncoding("UTF-8");

        chatService = new ChatService(chatMessageRepository, teamRepository, userRepository,
                teamAccessService, messageSource);

        member = User.builder().id(1L).name("Ana").email("ana@example.com").build();
        outsider = User.builder().id(2L).name("Bruno").email("bruno@example.com").build();
        team = Team.builder().id(TEAM_ID).name("Team").master(member).build();
    }

    // ---------- sendMessage ----------

    @Test
    void sendMessageAsMemberSavesAndReturnsBroadcastPayload() {
        when(teamRepository.getReferenceById(TEAM_ID)).thenReturn(team);
        when(userRepository.getReferenceById(member.getId())).thenReturn(member);
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(99L);
            return message;
        });

        ChatMessageDto dto = chatService.sendMessage(TEAM_ID, "  hello team  ", member);

        verify(teamAccessService).requireMember(TEAM_ID, member.getId());
        ArgumentCaptor<ChatMessage> saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository).save(saved.capture());
        assertEquals("hello team", saved.getValue().getContent());
        assertEquals(team, saved.getValue().getTeam());
        assertEquals(member, saved.getValue().getSender());

        assertEquals(99L, dto.getId());
        assertEquals(TEAM_ID, dto.getTeamId());
        assertEquals(member.getId(), dto.getSenderId());
        assertEquals("Ana", dto.getSenderName());
        assertEquals("hello team", dto.getContent());
        assertEquals(saved.getValue().getCreatedAt(), dto.getCreatedAt());
    }

    @Test
    void sendMessageAcceptsContentWithExactlyMaxLength() {
        when(teamRepository.getReferenceById(TEAM_ID)).thenReturn(team);
        when(userRepository.getReferenceById(member.getId())).thenReturn(member);
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ChatMessageDto dto = chatService.sendMessage(TEAM_ID, "a".repeat(ChatMessage.MAX_CONTENT_LENGTH), member);

        assertEquals(ChatMessage.MAX_CONTENT_LENGTH, dto.getContent().length());
    }

    @Test
    void sendMessageRejectsNonMember() {
        doThrow(new AccessDeniedBusinessException(NOT_MEMBER))
                .when(teamAccessService).requireMember(TEAM_ID, outsider.getId());

        AccessDeniedBusinessException ex = assertThrows(AccessDeniedBusinessException.class,
                () -> chatService.sendMessage(TEAM_ID, "hello", outsider));

        assertEquals(NOT_MEMBER, ex.getMessage());
        verifyNoInteractions(chatMessageRepository);
    }

    @Test
    void sendMessageRejectsBlankContent() {
        for (String blank : new String[]{null, "", "   ", "\n\t"}) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> chatService.sendMessage(TEAM_ID, blank, member));
            assertEquals("A mensagem não pode estar vazia.", ex.getMessage());
        }
        verify(chatMessageRepository, never()).save(any());
    }

    @Test
    void sendMessageRejectsContentLongerThanMax() {
        String tooLong = "a".repeat(ChatMessage.MAX_CONTENT_LENGTH + 1);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> chatService.sendMessage(TEAM_ID, tooLong, member));

        assertEquals("A mensagem deve ter no máximo 2000 caracteres.", ex.getMessage());
        verify(chatMessageRepository, never()).save(any());
    }

    // ---------- getHistory ----------

    @Test
    void getHistoryWithoutCursorReturnsLatestPageInChronologicalOrder() {
        // Repository returns newest first: ids 30, 29, 28 (size 2 + 1 extra row).
        when(chatMessageRepository.findLatest(eq(TEAM_ID), any(Pageable.class)))
                .thenReturn(messagesDescending(30, 28));

        ChatMessagePageDto page = chatService.getHistory(TEAM_ID, null, 2, member);

        verify(teamAccessService).requireMember(TEAM_ID, member.getId());
        assertEquals(List.of(29L, 30L), ids(page));
        assertTrue(page.isHasMore());
        assertEquals(29L, page.getNextCursor());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(chatMessageRepository).findLatest(eq(TEAM_ID), pageable.capture());
        assertEquals(3, pageable.getValue().getPageSize());
    }

    @Test
    void getHistoryWithCursorReturnsOlderMessages() {
        ChatMessage cursor = message(29);
        when(chatMessageRepository.findByIdAndTeamId(29L, TEAM_ID)).thenReturn(java.util.Optional.of(cursor));
        when(chatMessageRepository.findOlderThan(eq(TEAM_ID), eq(cursor.getCreatedAt()), eq(29L), any(Pageable.class)))
                .thenReturn(messagesDescending(28, 27));

        ChatMessagePageDto page = chatService.getHistory(TEAM_ID, 29L, 2, member);

        assertEquals(List.of(27L, 28L), ids(page));
        assertFalse(page.isHasMore());
        assertNull(page.getNextCursor());
        assertEquals("Ana", page.getMessages().getFirst().getSenderName());
        assertEquals(TEAM_ID, page.getMessages().getFirst().getTeamId());
    }

    @Test
    void getHistoryWithCursorFromAnotherTeamIsNotFound() {
        when(chatMessageRepository.findByIdAndTeamId(500L, TEAM_ID)).thenReturn(java.util.Optional.empty());

        ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                () -> chatService.getHistory(TEAM_ID, 500L, 10, member));

        assertEquals("Mensagem não encontrada.", ex.getMessage());
        verify(chatMessageRepository, never()).findOlderThan(anyLong(), any(), anyLong(), any());
    }

    @Test
    void getHistoryUsesDefaultSizeAndClampsToMax() {
        when(chatMessageRepository.findLatest(eq(TEAM_ID), any(Pageable.class))).thenReturn(List.of());

        chatService.getHistory(TEAM_ID, null, null, member);
        chatService.getHistory(TEAM_ID, null, 10_000, member);
        chatService.getHistory(TEAM_ID, null, 0, member);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(chatMessageRepository, org.mockito.Mockito.times(3)).findLatest(eq(TEAM_ID), pageable.capture());
        List<Integer> sizes = pageable.getAllValues().stream().map(Pageable::getPageSize).toList();
        assertEquals(List.of(ChatService.DEFAULT_PAGE_SIZE + 1, ChatService.MAX_PAGE_SIZE + 1, 2), sizes);
    }

    @Test
    void getHistoryOfEmptyChatHasNoCursor() {
        when(chatMessageRepository.findLatest(eq(TEAM_ID), any(Pageable.class))).thenReturn(List.of());

        ChatMessagePageDto page = chatService.getHistory(TEAM_ID, null, 20, member);

        assertTrue(page.getMessages().isEmpty());
        assertFalse(page.isHasMore());
        assertNull(page.getNextCursor());
    }

    @Test
    void getHistoryRejectsNonMember() {
        doThrow(new AccessDeniedBusinessException(NOT_MEMBER))
                .when(teamAccessService).requireMember(TEAM_ID, outsider.getId());

        assertThrows(AccessDeniedBusinessException.class,
                () -> chatService.getHistory(TEAM_ID, null, 20, outsider));

        verifyNoInteractions(chatMessageRepository);
    }

    // ---------- helpers ----------

    private List<ChatMessage> messagesDescending(long fromId, long toId) {
        List<ChatMessage> list = new ArrayList<>();
        LongStream.iterate(fromId, id -> id >= toId, id -> id - 1).forEach(id -> list.add(message(id)));
        return list;
    }

    private ChatMessage message(long id) {
        return ChatMessage.builder()
                .id(id)
                .team(team)
                .sender(member)
                .content("message " + id)
                .createdAt(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(id))
                .build();
    }

    private static List<Long> ids(ChatMessagePageDto page) {
        return page.getMessages().stream().map(ChatMessageDto::getId).toList();
    }
}
