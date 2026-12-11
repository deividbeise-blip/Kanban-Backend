package br.com.devbeise.spring_boot_kanban.service;

import br.com.devbeise.spring_boot_kanban.database.model.Task;
import br.com.devbeise.spring_boot_kanban.database.model.Team;
import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.database.repository.NotificationRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TaskRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamMemberRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.TeamRepository;
import br.com.devbeise.spring_boot_kanban.database.repository.UserRepository;
import br.com.devbeise.spring_boot_kanban.dto.BoardEventDto;
import br.com.devbeise.spring_boot_kanban.dto.BoardEventType;
import br.com.devbeise.spring_boot_kanban.dto.NotificationDto;
import br.com.devbeise.spring_boot_kanban.dto.TaskDto;
import br.com.devbeise.spring_boot_kanban.dto.UpdateTaskRequestDto;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Arrays;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskServiceTest {

    private static final Long TEAM_ID = 10L;
    private static final Long TASK_ID = 50L;

    @Mock private TaskRepository taskRepository;
    @Mock private UserRepository userRepository;
    @Mock private TeamRepository teamRepository;
    @Mock private TeamMemberRepository teamMemberRepository;
    @Mock private NotificationRepository notificationRepository;
    @Mock private TeamAccessService teamAccessService;
    @Mock private NotificationService notificationService;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks private TaskService taskService;

    private User master;
    private User member;
    private User otherMember;
    private User outsider;
    private Team team;

    @BeforeEach
    void setUp() {
        master = User.builder().id(1L).name("Ana").build();
        member = User.builder().id(2L).name("Bruno").build();
        otherMember = User.builder().id(3L).name("Caio").build();
        outsider = User.builder().id(99L).name("Zé").build();
        team = Team.builder().id(TEAM_ID).name("Time A").master(master).build();
    }

    // ---------- criar ----------

    @Test
    void memberCreatesTaskForAnotherMemberAndAssigneeIsNotified() {
        stubTeamMember(otherMember);
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> withId(inv.getArgument(0)));

        TaskDto created = taskService.createTask(newTaskDto(otherMember.getId(), null), member);

        assertEquals(otherMember.getId(), created.getUserId());
        assertEquals("To do", created.getStatus());
        verify(teamAccessService).requireMember(TEAM_ID, member.getId());
        verify(teamAccessService, never()).requireMaster(anyLong(), anyLong());
        NotificationDto notice = capturedNotification();
        assertEquals(otherMember.getId(), notice.getUserId());
        assertEquals(TASK_ID, notice.getTaskId());
    }

    @Test
    void noNotificationWhenMemberAssignsTaskToHimself() {
        stubTeamMember(member);
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> withId(inv.getArgument(0)));

        taskService.createTask(newTaskDto(member.getId(), null), member);

        verifyNoInteractions(notificationService);
    }

    @Test
    void memberCannotCreateTaskAlreadyDone() {
        when(teamRepository.existsByIdAndMasterId(TEAM_ID, member.getId())).thenReturn(false);

        assertThrows(AccessDeniedBusinessException.class,
                () -> taskService.createTask(newTaskDto(member.getId(), "Done"), member));
        verify(taskRepository, never()).save(any());
    }

    @Test
    void nonMemberCannotCreate() {
        doThrow(new AccessDeniedBusinessException("x")).when(teamAccessService).requireMember(TEAM_ID, outsider.getId());

        assertThrows(AccessDeniedBusinessException.class,
                () -> taskService.createTask(newTaskDto(member.getId(), null), outsider));
        verify(taskRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void assigneeMustBeTeamMember() {
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(userRepository.findById(outsider.getId())).thenReturn(Optional.of(outsider));
        when(teamMemberRepository.existsByTeamIdAndUserId(TEAM_ID, outsider.getId())).thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> taskService.createTask(newTaskDto(outsider.getId(), null), member));
        verify(taskRepository, never()).save(any());
    }

    // ---------- editar ----------

    @Test
    void memberEditsTaskAndNewAssigneeIsNotified() {
        Task task = existingTask(member, "Doing");
        stubTeamMember(otherMember);
        when(taskRepository.save(task)).thenReturn(task);

        TaskDto updated = taskService.updateTask(TASK_ID, editDto(otherMember.getId()), member);

        verify(teamAccessService).requireMember(TEAM_ID, member.getId());
        assertEquals("Novo título", updated.getTitle());
        assertEquals(otherMember.getId(), updated.getUserId());
        assertEquals(otherMember.getId(), capturedNotification().getUserId());
    }

    @Test
    void noNotificationWhenEditorTakesTaskForHimself() {
        Task task = existingTask(otherMember, "To do");
        stubTeamMember(member);
        when(taskRepository.save(task)).thenReturn(task);

        taskService.updateTask(TASK_ID, editDto(member.getId()), member);

        verifyNoInteractions(notificationService);
    }

    @Test
    void noNotificationWhenAssigneeDoesNotChange() {
        Task task = existingTask(otherMember, "To do");
        stubTeamMember(otherMember);
        when(taskRepository.save(task)).thenReturn(task);

        taskService.updateTask(TASK_ID, editDto(otherMember.getId()), member);

        verifyNoInteractions(notificationService);
    }

    @Test
    void editNeverChangesStatus() {
        Task task = existingTask(member, "Revision");
        stubTeamMember(member);
        when(taskRepository.save(task)).thenReturn(task);

        TaskDto updated = taskService.updateTask(TASK_ID, editDto(member.getId()), member);

        assertEquals("Revision", updated.getStatus());
        // o DTO de edição nem tem campo de status: status só pelo PATCH /status (RN02)
        assertFalse(Arrays.stream(UpdateTaskRequestDto.class.getDeclaredFields())
                .anyMatch(field -> field.getName().equals("status")));
    }

    @Test
    void nonMemberCannotEdit() {
        existingTask(member, "To do");
        doThrow(new AccessDeniedBusinessException("x")).when(teamAccessService).requireMember(TEAM_ID, outsider.getId());

        assertThrows(AccessDeniedBusinessException.class,
                () -> taskService.updateTask(TASK_ID, editDto(member.getId()), outsider));
        verify(taskRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    // ---------- excluir ----------

    @Test
    void memberDeletesTask() {
        Task task = existingTask(otherMember, "To do");

        taskService.deleteTask(TASK_ID, member);

        verify(teamAccessService).requireMember(TEAM_ID, member.getId());
        verify(notificationRepository).detachTask(TASK_ID);
        verify(taskRepository).delete(task);
    }

    @Test
    void nonMemberCannotDelete() {
        existingTask(member, "To do");
        doThrow(new AccessDeniedBusinessException("x")).when(teamAccessService).requireMember(TEAM_ID, outsider.getId());

        assertThrows(AccessDeniedBusinessException.class, () -> taskService.deleteTask(TASK_ID, outsider));
        verify(taskRepository, never()).delete(any());
        verifyNoInteractions(eventPublisher);
    }

    // ---------- status (RN02) ----------

    @Test
    void memberCannotMoveToDone() {
        Task task = existingTask(member, "Revision");
        when(teamRepository.existsByIdAndMasterId(TEAM_ID, member.getId())).thenReturn(false);

        assertThrows(AccessDeniedBusinessException.class, () -> taskService.updateStatus(TASK_ID, "Done", member));
        assertEquals("Revision", task.getStatus());
        verify(taskRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void memberMovesBetweenOtherStatuses() {
        Task task = existingTask(member, "To do");
        when(taskRepository.save(task)).thenReturn(task);

        assertEquals("Doing", taskService.updateStatus(TASK_ID, "Doing", member).getStatus());
    }

    @Test
    void masterMovesToDone() {
        Task task = existingTask(member, "Revision");
        when(teamRepository.existsByIdAndMasterId(TEAM_ID, master.getId())).thenReturn(true);
        when(taskRepository.save(task)).thenReturn(task);

        assertEquals("Done", taskService.updateStatus(TASK_ID, "Done", master).getStatus());
    }

    @Test
    void nonMemberCannotMoveStatus() {
        existingTask(member, "To do");
        doThrow(new AccessDeniedBusinessException("x")).when(teamAccessService).requireMember(TEAM_ID, outsider.getId());

        assertThrows(AccessDeniedBusinessException.class, () -> taskService.updateStatus(TASK_ID, "Doing", outsider));
        verify(taskRepository, never()).save(any());
    }

    // ---------- board events ----------

    @Test
    void createPublishesTaskCreatedWithRestDto() {
        stubTeamMember(otherMember);
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> withId(inv.getArgument(0)));

        TaskDto created = taskService.createTask(newTaskDto(otherMember.getId(), null), member);

        BoardEventDto event = capturedBoardEvent();
        assertTaskEvent(event, BoardEventType.TASK_CREATED, member);
        assertSameTask(created, event.getTask());
        assertEquals("Task", event.getTask().getTitle());
        assertEquals(otherMember.getName(), event.getTask().getUserName());
    }

    @Test
    void editPublishesTaskUpdatedWithNewData() {
        Task task = existingTask(member, "Doing");
        stubTeamMember(otherMember);
        when(taskRepository.save(task)).thenReturn(task);

        TaskDto updated = taskService.updateTask(TASK_ID, editDto(otherMember.getId()), member);

        BoardEventDto event = capturedBoardEvent();
        assertTaskEvent(event, BoardEventType.TASK_UPDATED, member);
        assertSameTask(updated, event.getTask());
        assertEquals("Novo título", event.getTask().getTitle());
        assertEquals("Nova descrição", event.getTask().getDescription());
        assertEquals(otherMember.getId(), event.getTask().getUserId());
    }

    @Test
    void statusChangePublishesTaskMoved() {
        Task task = existingTask(member, "To do");
        when(taskRepository.save(task)).thenReturn(task);

        TaskDto moved = taskService.updateStatus(TASK_ID, "Doing", otherMember);

        BoardEventDto event = capturedBoardEvent();
        assertTaskEvent(event, BoardEventType.TASK_MOVED, otherMember);
        assertSameTask(moved, event.getTask());
        assertEquals("Doing", event.getTask().getStatus());
    }

    @Test
    void deletePublishesTaskDeletedWithOnlyTheId() {
        existingTask(otherMember, "To do");

        taskService.deleteTask(TASK_ID, member);

        BoardEventDto event = capturedBoardEvent();
        assertTaskEvent(event, BoardEventType.TASK_DELETED, member);
        assertNull(event.getTask());
    }

    @Test
    void invalidStatusPublishesNothing() {
        assertThrows(IllegalArgumentException.class, () -> taskService.updateStatus(TASK_ID, "Archived", member));
        verifyNoInteractions(eventPublisher);
    }

    // ---------- details, assign and unassign (used by the MCP tools) ----------

    @Test
    void updateTaskDetailsKeepsAssigneeAndOmittedFields() {
        Task task = existingTask(null, "Doing");
        task.setDescription("Old description");
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));

        TaskDto result = taskService.updateTaskDetails(TASK_ID, "New title", null, member);

        assertEquals("New title", result.getTitle());
        assertEquals("Old description", result.getDescription());
        assertEquals("Doing", result.getStatus());
        assertNull(result.getUserId());
        assertTaskEvent(capturedBoardEvent(), BoardEventType.TASK_UPDATED, member);
    }

    @Test
    void nonMemberCannotUpdateTaskDetails() {
        existingTask(member, "To do");
        doThrow(new AccessDeniedBusinessException("Você não faz parte desta equipe."))
                .when(teamAccessService).requireMember(TEAM_ID, outsider.getId());

        assertThrows(AccessDeniedBusinessException.class,
                () -> taskService.updateTaskDetails(TASK_ID, "x", null, outsider));
        verify(taskRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void assignTaskSetsMemberNotifiesAndPublishesTaskUpdated() {
        existingTask(null, "To do");
        stubTeamMember(otherMember);
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));

        TaskDto result = taskService.assignTask(TASK_ID, otherMember.getId(), member);

        assertEquals(otherMember.getId(), result.getUserId());
        assertEquals(otherMember.getId(), capturedNotification().getUserId());
        assertTaskEvent(capturedBoardEvent(), BoardEventType.TASK_UPDATED, member);
    }

    @Test
    void assignTaskRejectsNonMemberAssignee() {
        existingTask(member, "To do");
        when(userRepository.findById(outsider.getId())).thenReturn(Optional.of(outsider));
        when(teamMemberRepository.existsByTeamIdAndUserId(TEAM_ID, outsider.getId())).thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> taskService.assignTask(TASK_ID, outsider.getId(), member));
        verify(taskRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void unassignTaskClearsAssigneeAndPublishesTaskUpdated() {
        existingTask(member, "Revision");
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));

        TaskDto result = taskService.unassignTask(TASK_ID, master);

        assertNull(result.getUserId());
        assertNull(result.getUserName());
        assertEquals("Revision", result.getStatus());
        assertTaskEvent(capturedBoardEvent(), BoardEventType.TASK_UPDATED, master);
        verifyNoInteractions(notificationService);
    }

    // ---------- helpers ----------

    private BoardEventDto capturedBoardEvent() {
        ArgumentCaptor<BoardEventDto> captor = ArgumentCaptor.forClass(BoardEventDto.class);
        verify(eventPublisher).publishEvent(captor.capture());
        return captor.getValue();
    }

    private static void assertTaskEvent(BoardEventDto event, BoardEventType type, User actor) {
        assertEquals(type, event.getType());
        assertEquals(TEAM_ID, event.getTeamId());
        assertEquals(TASK_ID, event.getTaskId());
        assertEquals(actor.getId(), event.getActorId());
        assertNotNull(event.getTimestamp());
    }

    /** The event carries exactly what the REST endpoint returned. */
    private static void assertSameTask(TaskDto expected, TaskDto actual) {
        assertEquals(expected.getId(), actual.getId());
        assertEquals(expected.getTitle(), actual.getTitle());
        assertEquals(expected.getDescription(), actual.getDescription());
        assertEquals(expected.getStatus(), actual.getStatus());
        assertEquals(expected.getUserId(), actual.getUserId());
        assertEquals(expected.getUserName(), actual.getUserName());
        assertEquals(expected.getTeamId(), actual.getTeamId());
    }

    private TaskDto newTaskDto(Long assigneeId, String status) {
        return TaskDto.builder().title("Task").description("Desc").status(status)
                .userId(assigneeId).teamId(TEAM_ID).build();
    }

    private UpdateTaskRequestDto editDto(Long assigneeId) {
        return new UpdateTaskRequestDto("Novo título", "Nova descrição", assigneeId);
    }

    private Task existingTask(User assignee, String status) {
        Task task = Task.builder().id(TASK_ID).title("Task").status(status).team(team).user(assignee).build();
        when(taskRepository.findById(TASK_ID)).thenReturn(Optional.of(task));
        return task;
    }

    private void stubTeamMember(User user) {
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(teamMemberRepository.existsByTeamIdAndUserId(TEAM_ID, user.getId())).thenReturn(true);
    }

    private static Task withId(Task task) {
        task.setId(TASK_ID);
        return task;
    }

    private NotificationDto capturedNotification() {
        ArgumentCaptor<NotificationDto> captor = ArgumentCaptor.forClass(NotificationDto.class);
        verify(notificationService).createNotification(captor.capture());
        return captor.getValue();
    }
}
