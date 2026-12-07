package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.PostgresIntegrationTest;
import br.com.devbeise.spring_boot_kanban.database.model.Task;
import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.TeamMember;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.TaskRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.dto.TaskDto;
import br.com.devbeise.spring_boot_kanban.dto.UpdateTaskRequestDto;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Board events against the real PostgreSQL and the real in-memory broker: what reaches the
 * broker channel for /topic/teams/{teamId}/board, and that nothing is sent unless the
 * transaction commits. No @Transactional on the class: each service call commits for real.
 */
class BoardEventIntegrationTest extends PostgresIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private TaskService taskService;
    @Autowired private TeamMemberService teamMemberService;
    @Autowired private TeamService teamService;
    @Autowired private UserRepository userRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private TeamMemberRepository teamMemberRepository;
    @Autowired private TaskRepository taskRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired @Qualifier("brokerChannel") private AbstractMessageChannel brokerChannel;

    private final List<Message<?>> sent = new CopyOnWriteArrayList<>();
    private final ChannelInterceptor recorder = new ChannelInterceptor() {
        @Override
        public Message<?> preSend(Message<?> message, MessageChannel channel) {
            sent.add(message);
            return message;
        }
    };

    private User master;
    private User member;
    private Team team;

    @BeforeEach
    void setUp() {
        master = user("Ana");
        member = user("Bruno");
        team = teamWithMembers(master, member);
        brokerChannel.addInterceptor(recorder);
    }

    @AfterEach
    void tearDown() {
        brokerChannel.removeInterceptor(recorder);
    }

    @Test
    void createPublishesTaskCreatedWithRestDto() {
        TaskDto created = taskService.createTask(newTask(member), master);

        JsonNode event = singleBoardEvent();
        assertTaskEvent(event, "TASK_CREATED", created.getId(), master);
        assertEquals("Task", event.get("task").get("title").asString());
        assertEquals("To do", event.get("task").get("status").asString());
        assertEquals(member.getId(), event.get("task").get("userId").asLong());
        assertEquals(member.getName(), event.get("task").get("userName").asString());
        assertEquals(team.getId(), event.get("task").get("teamId").asLong());
    }

    @Test
    void editPublishesTaskUpdated() {
        Task task = task(member);

        taskService.updateTask(task.getId(), new UpdateTaskRequestDto("Renamed", "New text", master.getId()), member);

        JsonNode event = singleBoardEvent();
        assertTaskEvent(event, "TASK_UPDATED", task.getId(), member);
        assertEquals("Renamed", event.get("task").get("title").asString());
        assertEquals("New text", event.get("task").get("description").asString());
        assertEquals(master.getId(), event.get("task").get("userId").asLong());
    }

    @Test
    void statusChangePublishesTaskMoved() {
        Task task = task(member);

        taskService.updateStatus(task.getId(), "Revision", member);

        JsonNode event = singleBoardEvent();
        assertTaskEvent(event, "TASK_MOVED", task.getId(), member);
        assertEquals("Revision", event.get("task").get("status").asString());
    }

    @Test
    void deletePublishesTaskDeletedWithOnlyTheId() {
        Task task = task(member);

        taskService.deleteTask(task.getId(), member);

        JsonNode event = singleBoardEvent();
        assertTaskEvent(event, "TASK_DELETED", task.getId(), member);
        assertTrue(event.get("task").isNull(), event.toString());
    }

    @Test
    void removingMemberPublishesTaskUpdatedForEachUnassignedTask() {
        Task first = task(member);
        Task second = task(member);
        task(master); // stays assigned: no event

        teamMemberService.removeMember(team.getId(), member.getId(), master);

        List<JsonNode> events = boardEvents().stream()
                .sorted(Comparator.comparingLong(e -> e.get("taskId").asLong()))
                .toList();
        assertEquals(2, events.size(), events.toString());
        assertTaskEvent(events.get(0), "TASK_UPDATED", first.getId(), master);
        assertTaskEvent(events.get(1), "TASK_UPDATED", second.getId(), master);
        for (JsonNode event : events) {
            assertTrue(event.get("task").get("userId").isNull(), event.toString());
            assertTrue(event.get("task").get("userName").isNull(), event.toString());
            assertEquals("Task", event.get("task").get("title").asString());
            assertEquals("To do", event.get("task").get("status").asString());
            assertEquals(team.getId(), event.get("task").get("teamId").asLong());
        }
        assertNull(taskRepository.findById(first.getId()).orElseThrow().getUser());
    }

    @Test
    void deletingTeamPublishesTeamDeleted() {
        task(member);

        teamService.deleteTeam(team.getId(), master);

        JsonNode event = singleBoardEvent();
        assertEquals("TEAM_DELETED", event.get("type").asString());
        assertEquals(team.getId(), event.get("teamId").asLong());
        assertEquals(master.getId(), event.get("actorId").asLong());
        assertTrue(event.get("taskId").isNull(), event.toString());
        assertTrue(event.get("task").isNull(), event.toString());
        assertFalse(teamRepository.existsById(team.getId()));
    }

    @Test
    void nothingIsSentBeforeCommit() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            taskService.createTask(newTask(member), master);
            assertTrue(boardEvents().isEmpty(), "event must wait for the commit");
        });

        assertEquals("TASK_CREATED", singleBoardEvent().get("type").asString());
    }

    @Test
    void rolledBackTransactionPublishesNothing() {
        Task existing = task(member);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            taskService.createTask(newTask(member), master);
            taskService.updateStatus(existing.getId(), "Doing", member);
            taskService.deleteTask(existing.getId(), member);
            status.setRollbackOnly();
        });

        assertTrue(boardEvents().isEmpty(), boardEvents().toString());
        assertEquals(1, taskRepository.findAllByTeamId(team.getId()).size());
        assertEquals("To do", taskRepository.findById(existing.getId()).orElseThrow().getStatus());
    }

    @Test
    void transactionFailingAfterTheChangePublishesNothing() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            taskService.createTask(newTask(member), master);
            throw new IllegalStateException("simulated failure after the task was saved");
        }));

        assertTrue(boardEvents().isEmpty(), boardEvents().toString());
        assertTrue(taskRepository.findAllByTeamId(team.getId()).isEmpty());
    }

    @Test
    void rejectedOperationPublishesNothing() {
        User outsider = user("Outsider");
        Task task = task(member);

        assertThrows(AccessDeniedBusinessException.class, () -> taskService.deleteTask(task.getId(), outsider));
        assertThrows(AccessDeniedBusinessException.class, () -> taskService.updateStatus(task.getId(), "Done", member));

        assertTrue(boardEvents().isEmpty(), boardEvents().toString());
    }

    // ---------- helpers ----------

    private List<JsonNode> boardEvents() {
        String topic = BoardEventBroadcaster.topicFor(team.getId());
        return sent.stream()
                .filter(m -> topic.equals(SimpMessageHeaderAccessor.getDestination(m.getHeaders())))
                .map(m -> JSON.readTree((byte[]) m.getPayload()))
                .toList();
    }

    private JsonNode singleBoardEvent() {
        List<JsonNode> events = boardEvents();
        assertEquals(1, events.size(), events.toString());
        return events.getFirst();
    }

    private void assertTaskEvent(JsonNode event, String type, Long taskId, User actor) {
        assertEquals(type, event.get("type").asString(), event.toString());
        assertEquals(team.getId(), event.get("teamId").asLong());
        assertEquals(taskId, event.get("taskId").asLong());
        assertEquals(actor.getId(), event.get("actorId").asLong());
        if (!event.get("task").isNull()) {
            assertEquals(taskId, event.get("task").get("id").asLong());
        }
        // ISO-8601 string, e.g. 2026-12-07T04:12:30.123456Z
        Instant.parse(event.get("timestamp").asString());
    }

    private TaskDto newTask(User assignee) {
        return TaskDto.builder().title("Task").description("Desc").userId(assignee.getId()).teamId(team.getId()).build();
    }

    private Task task(User assignee) {
        return taskRepository.save(Task.builder().title("Task").status("To do").team(team).user(assignee).build());
    }

    private User user(String name) {
        return userRepository.save(User.builder()
                .name(name)
                .email(name.toLowerCase() + "-" + UUID.randomUUID() + "@example.com")
                .build());
    }

    private Team teamWithMembers(User master, User... others) {
        Team saved = teamRepository.save(Team.builder().name("Board " + UUID.randomUUID()).master(master).build());
        teamMemberRepository.save(TeamMember.builder().team(saved).user(master).joinedAt(LocalDateTime.now()).build());
        for (User other : others) {
            teamMemberRepository.save(TeamMember.builder().team(saved).user(other).joinedAt(LocalDateTime.now()).build());
        }
        return saved;
    }
}
