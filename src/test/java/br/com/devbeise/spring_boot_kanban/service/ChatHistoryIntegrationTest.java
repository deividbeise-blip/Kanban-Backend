package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.PostgresIntegrationTest;
import br.com.devbeise.spring_boot_kanban.database.model.ChatMessage;
import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamMember;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.ChatMessageRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.dto.ChatMessageDto;
import br.com.devbeise.spring_boot_kanban.dto.ChatMessagePageDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the keyset queries against real PostgreSQL, including messages that share the same
 * timestamp, and checks that deleting a team removes its chat (ON DELETE CASCADE).
 */
class ChatHistoryIntegrationTest extends PostgresIntegrationTest {

    @Autowired private ChatService chatService;
    @Autowired private TeamService teamService;
    @Autowired private ChatMessageRepository chatMessageRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private TeamMemberRepository teamMemberRepository;

    private User member;
    private Team team;

    @BeforeEach
    void setUp() {
        member = userRepository.save(User.builder()
                .name("Chat member")
                .email("chat-" + UUID.randomUUID() + "@example.com")
                .build());
        team = teamRepository.save(Team.builder().name("History team").master(member).build());
        teamMemberRepository.save(TeamMember.builder().team(team).user(member).joinedAt(LocalDateTime.now()).build());
    }

    @Test
    void historyPagesThroughAllMessagesWithoutGapsOrDuplicates() {
        // 7 messages; 3 of them share a timestamp, so the id must break the tie.
        Instant base = Instant.now().truncatedTo(ChronoUnit.MICROS).minusSeconds(60);
        List<Long> expected = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            Instant createdAt = i >= 2 && i <= 4 ? base.plusSeconds(2) : base.plusSeconds(i);
            expected.add(save("message " + i, createdAt).getId());
        }

        List<Long> collected = new ArrayList<>();
        Long cursor = null;
        int pages = 0;
        do {
            ChatMessagePageDto page = chatService.getHistory(team.getId(), cursor, 3, member);
            // Each page is chronological; prepend so the final list is oldest -> newest.
            collected.addAll(0, page.getMessages().stream().map(ChatMessageDto::getId).toList());
            cursor = page.getNextCursor();
            pages++;
            assertEquals(page.isHasMore(), cursor != null);
        } while (cursor != null);

        assertEquals(3, pages);
        assertEquals(expected, collected);
    }

    @Test
    void sentMessageIsReturnedByHistoryWithSameTimestamp() {
        ChatMessageDto sent = chatService.sendMessage(team.getId(), "persisted", member);

        ChatMessagePageDto page = chatService.getHistory(team.getId(), null, null, member);

        assertEquals(1, page.getMessages().size());
        ChatMessageDto stored = page.getMessages().getFirst();
        assertEquals(sent.getId(), stored.getId());
        assertEquals(sent.getCreatedAt(), stored.getCreatedAt());
        assertEquals("Chat member", stored.getSenderName());
        assertFalse(page.isHasMore());
        assertNull(page.getNextCursor());
    }

    @Test
    void deletingTeamDeletesItsChatMessages() {
        chatService.sendMessage(team.getId(), "first", member);
        chatService.sendMessage(team.getId(), "second", member);

        teamService.deleteTeam(team.getId(), member);

        assertFalse(teamRepository.existsById(team.getId()));
        assertTrue(chatMessageRepository.findAll().stream()
                .noneMatch(m -> m.getContent().equals("first") || m.getContent().equals("second")));
    }

    private ChatMessage save(String content, Instant createdAt) {
        return chatMessageRepository.save(ChatMessage.builder()
                .team(team)
                .sender(member)
                .content(content)
                .createdAt(createdAt)
                .build());
    }
}
