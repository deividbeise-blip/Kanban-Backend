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
import br.com.devbeise.spring_boot_kanban.dto.NotificationDto;
import br.com.devbeise.spring_boot_kanban.dto.TaskDto;
import br.com.devbeise.spring_boot_kanban.dto.UpdateTaskRequestDto;
import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;
import br.com.devbeise.spring_boot_kanban.mapper.TaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class TaskService {

    private static final String STATUS_TODO = "To do";
    private static final String STATUS_DONE = "Done";
    private static final Set<String> ALLOWED_STATUS = Set.of(STATUS_TODO, "Doing", "Revision", STATUS_DONE);

    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final NotificationRepository notificationRepository;
    private final TeamAccessService teamAccessService;
    private final NotificationService notificationService;
    // Board events are sent to WebSocket subscribers only after commit (BoardEventBroadcaster).
    private final ApplicationEventPublisher eventPublisher;

    /** RN01: qualquer membro da equipe cria; o responsável precisa ser membro. */
    @Transactional
    public TaskDto createTask(TaskDto dto, User requester) {
        teamAccessService.requireMember(dto.getTeamId(), requester.getId());

        String status = (dto.getStatus() == null || dto.getStatus().isBlank()) ? STATUS_TODO : dto.getStatus();
        validateStatus(status);
        // RN02 também na criação: senão um membro comum criaria a task direto em "Done".
        requireMasterForDone(dto.getTeamId(), status, requester);

        Team team = teamRepository.findById(dto.getTeamId())
                .orElseThrow(() -> new ResourceNotFoundException("Equipe não encontrada."));
        User assignee = findTeamMember(team.getId(), dto.getUserId());

        Task savedTask = taskRepository.save(Task.builder()
                .title(dto.getTitle())
                .description(dto.getDescription())
                .status(status)
                .user(assignee)
                .team(team)
                .build());

        notifyAssignee(savedTask, assignee, requester);

        BoardEventDto event = BoardEventDto.taskCreated(savedTask, requester.getId());
        eventPublisher.publishEvent(event);
        return event.getTask();
    }

    /**
     * RN01: qualquer membro edita título, descrição e responsável. Status fica no
     * PATCH /status (RN02) e a equipe não muda.
     */
    @Transactional
    public TaskDto updateTask(Long taskId, UpdateTaskRequestDto dto, User requester) {
        Task task = findTask(taskId);
        Long teamId = teamIdOf(task);

        teamAccessService.requireMember(teamId, requester.getId());

        User newAssignee = findTeamMember(teamId, dto.getUserId());
        boolean assigneeChanged = task.getUser() == null || !task.getUser().getId().equals(newAssignee.getId());

        task.setTitle(dto.getTitle());
        task.setDescription(dto.getDescription());
        task.setUser(newAssignee);
        Task savedTask = taskRepository.save(task);

        if (assigneeChanged) {
            notifyAssignee(savedTask, newAssignee, requester);
        }

        BoardEventDto event = BoardEventDto.taskUpdated(savedTask, requester.getId());
        eventPublisher.publishEvent(event);
        return event.getTask();
    }

    /**
     * RN01: any member edits the title and/or the description; a null value keeps the current one.
     * Unlike {@link #updateTask}, the assignee is left as is, so it also works on unassigned tasks.
     */
    @Transactional
    public TaskDto updateTaskDetails(Long taskId, String title, String description, User requester) {
        Task task = findTask(taskId);
        Long teamId = teamIdOf(task);

        teamAccessService.requireMember(teamId, requester.getId());

        if (title != null) {
            task.setTitle(title);
        }
        if (description != null) {
            task.setDescription(description);
        }

        BoardEventDto event = BoardEventDto.taskUpdated(taskRepository.save(task), requester.getId());
        eventPublisher.publishEvent(event);
        return event.getTask();
    }

    /** RN01: any member changes the assignee, who must be a member; RN10: the new assignee is notified. */
    @Transactional
    public TaskDto assignTask(Long taskId, Long assigneeId, User requester) {
        Task task = findTask(taskId);
        Long teamId = teamIdOf(task);

        teamAccessService.requireMember(teamId, requester.getId());

        User assignee = findTeamMember(teamId, assigneeId);
        boolean assigneeChanged = task.getUser() == null || !task.getUser().getId().equals(assignee.getId());

        task.setUser(assignee);
        Task savedTask = taskRepository.save(task);

        if (assigneeChanged) {
            notifyAssignee(savedTask, assignee, requester);
        }

        BoardEventDto event = BoardEventDto.taskUpdated(savedTask, requester.getId());
        eventPublisher.publishEvent(event);
        return event.getTask();
    }

    /** RN01: any member leaves the task without assignee (same state as when the assignee leaves the team). */
    @Transactional
    public TaskDto unassignTask(Long taskId, User requester) {
        Task task = findTask(taskId);
        Long teamId = teamIdOf(task);

        teamAccessService.requireMember(teamId, requester.getId());

        task.setUser(null);
        BoardEventDto event = BoardEventDto.taskUpdated(taskRepository.save(task), requester.getId());
        eventPublisher.publishEvent(event);
        return event.getTask();
    }

    @Transactional
    public TaskDto updateStatus(Long taskId, String status, User requester) {
        validateStatus(status);

        Task task = findTask(taskId);
        Long teamId = teamIdOf(task);

        teamAccessService.requireMember(teamId, requester.getId());
        requireMasterForDone(teamId, status, requester);

        task.setStatus(status);
        BoardEventDto event = BoardEventDto.taskMoved(taskRepository.save(task), requester.getId());
        eventPublisher.publishEvent(event);
        return event.getTask();
    }

    /** RN01: qualquer membro da equipe exclui. */
    @Transactional
    public void deleteTask(Long taskId, User requester) {
        Task task = findTask(taskId);
        Long teamId = teamIdOf(task);

        teamAccessService.requireMember(teamId, requester.getId());

        notificationRepository.detachTask(task.getId());
        taskRepository.delete(task);

        eventPublisher.publishEvent(BoardEventDto.taskDeleted(teamId, task.getId(), requester.getId()));
    }

    @Transactional(readOnly = true)
    public List<TaskDto> getTasksByTeam(Long teamId, String status, User requester) {
        teamAccessService.requireMember(teamId, requester.getId());

        List<Task> tasks;
        if (status == null || status.isBlank()) {
            tasks = taskRepository.findAllByTeamId(teamId);
        } else {
            validateStatus(status);
            tasks = taskRepository.findAllByTeamIdAndStatus(teamId, status);
        }
        return tasks.stream().map(TaskMapper::toDto).toList();
    }

    private Task findTask(Long taskId) {
        return taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Tarefa não encontrada."));
    }

    private Long teamIdOf(Task task) {
        if (task.getTeam() == null) {
            throw new AccessDeniedBusinessException("Tarefa sem equipe associada.");
        }
        return task.getTeam().getId();
    }

    private User findTeamMember(Long teamId, Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado."));

        if (!teamMemberRepository.existsByTeamIdAndUserId(teamId, user.getId())) {
            throw new IllegalArgumentException("O responsável precisa ser membro da equipe.");
        }
        return user;
    }

    // RN02: só o master põe uma task em "Done".
    private void requireMasterForDone(Long teamId, String status, User requester) {
        if (STATUS_DONE.equals(status) && !teamRepository.existsByIdAndMasterId(teamId, requester.getId())) {
            throw new AccessDeniedBusinessException("Apenas o master da equipe pode mover uma task para 'Done'.");
        }
    }

    // RN10: avisa o responsável, exceto quando quem fez a ação é o próprio responsável.
    private void notifyAssignee(Task task, User assignee, User requester) {
        if (assignee.getId().equals(requester.getId())) {
            return;
        }
        notificationService.createNotification(
                NotificationDto.builder()
                        .userId(assignee.getId())
                        .taskId(task.getId())
                        .message("Uma nova tarefa foi atribuída a você: " + task.getTitle())
                        .build()
        );
    }

    private void validateStatus(String status) {
        if (status == null || !ALLOWED_STATUS.contains(status)) {
            throw new IllegalArgumentException("Status inválido. Use: To do, Doing, Revision ou Done.");
        }
    }
}