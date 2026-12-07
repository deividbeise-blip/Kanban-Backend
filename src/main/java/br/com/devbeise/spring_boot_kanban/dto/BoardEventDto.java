package br.com.devbeise.spring_boot_kanban.dto;

import br.com.devbeise.spring_boot_kanban.database.model.Task;
import br.com.devbeise.spring_boot_kanban.mapper.TaskMapper;
import lombok.*;

import java.time.Instant;

/**
 * A board change, broadcast on /topic/teams/{teamId}/board after the transaction commits.
 * Services publish it as a Spring application event; BoardEventBroadcaster sends it.
 *
 * <ul>
 *   <li>{@code task}: the task in the same format the REST API returns. Null for TASK_DELETED and TEAM_DELETED.</li>
 *   <li>{@code taskId}: set for every task event, including TASK_DELETED. Null for TEAM_DELETED.</li>
 * </ul>
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class BoardEventDto {

    private BoardEventType type;
    private Long teamId;
    private Long taskId;
    private TaskDto task;
    private Long actorId;
    private Instant timestamp;

    public static BoardEventDto taskCreated(Task task, Long actorId) {
        return ofTask(BoardEventType.TASK_CREATED, TaskMapper.toDto(task), actorId);
    }

    public static BoardEventDto taskUpdated(Task task, Long actorId) {
        return ofTask(BoardEventType.TASK_UPDATED, TaskMapper.toDto(task), actorId);
    }

    public static BoardEventDto taskUpdated(TaskDto task, Long actorId) {
        return ofTask(BoardEventType.TASK_UPDATED, task, actorId);
    }

    public static BoardEventDto taskMoved(Task task, Long actorId) {
        return ofTask(BoardEventType.TASK_MOVED, TaskMapper.toDto(task), actorId);
    }

    public static BoardEventDto taskDeleted(Long teamId, Long taskId, Long actorId) {
        return BoardEventDto.builder()
                .type(BoardEventType.TASK_DELETED)
                .teamId(teamId)
                .taskId(taskId)
                .actorId(actorId)
                .timestamp(Instant.now())
                .build();
    }

    public static BoardEventDto teamDeleted(Long teamId, Long actorId) {
        return BoardEventDto.builder()
                .type(BoardEventType.TEAM_DELETED)
                .teamId(teamId)
                .actorId(actorId)
                .timestamp(Instant.now())
                .build();
    }

    private static BoardEventDto ofTask(BoardEventType type, TaskDto task, Long actorId) {
        return BoardEventDto.builder()
                .type(type)
                .teamId(task.getTeamId())
                .taskId(task.getId())
                .task(task)
                .actorId(actorId)
                .timestamp(Instant.now())
                .build();
    }
}
