package br.com.devbeise.spring_boot_kanban.mcp;

import br.com.devbeise.spring_boot_kanban.database.model.User;
import br.com.devbeise.spring_boot_kanban.dto.TaskDto;
import br.com.devbeise.spring_boot_kanban.dto.TeamDto;
import br.com.devbeise.spring_boot_kanban.dto.TeamInvitationDto;
import br.com.devbeise.spring_boot_kanban.dto.TeamMemberDto;
import br.com.devbeise.spring_boot_kanban.service.TaskService;
import br.com.devbeise.spring_boot_kanban.service.TeamInvitationService;
import br.com.devbeise.spring_boot_kanban.service.TeamMemberService;
import br.com.devbeise.spring_boot_kanban.service.TeamService;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpTool.McpAnnotations;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The Kanban operations exposed to AI assistants through the MCP endpoint.
 *
 * Every tool calls the same service methods as the REST controllers, as the user who owns the
 * personal access token, so permissions, business rules, notifications and the real-time board
 * events (sent after commit) behave exactly as in the web app.
 *
 * Deliberately not exposed: deleting a team, removing a member, leaving a team, transferring the
 * master role. delete_task requires confirm=true.
 */
@Component
@RequiredArgsConstructor
public class KanbanMcpTools {

    /** Board columns, in board order. Same values the services accept as task status. */
    static final List<String> COLUMNS = List.of("To do", "Doing", "Revision", "Done");
    static final int MAX_TITLE_LENGTH = 100;
    static final int MAX_TEAM_NAME_LENGTH = 100;
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final McpToolExecutor executor;
    private final TeamService teamService;
    private final TeamMemberService teamMemberService;
    private final TeamInvitationService invitationService;
    private final TaskService taskService;

    // ---------- results returned to the AI ----------

    record TeamView(Long id, String name, Long masterUserId, boolean youAreMaster) {
    }

    record TaskView(Long id, String title, String description, String column, Long teamId,
                    Long assigneeUserId, String assigneeName) {
    }

    record ColumnView(String name, List<TaskView> tasks) {
    }

    record BoardView(Long teamId, String teamName, Long masterUserId, List<ColumnView> columns) {
    }

    record MemberView(Long userId, String name, String email, boolean isMaster, LocalDateTime joinedAt) {
    }

    record InvitationView(Long invitationId, Long teamId, String teamName, Long invitedUserId,
                          String invitedUserName, String invitedUserEmail, String status) {
    }

    record DeletedTaskView(Long deletedTaskId) {
    }

    // ---------- read ----------

    @McpTool(name = "list_teams",
            title = "List my teams",
            description = """
                    Lists the Kanban teams the user belongs to. Use this first to find a team id, which the \
                    other tools need; never guess team ids.
                    Returns a JSON array of teams: id, name, masterUserId (the team master, who manages \
                    members and is the only one allowed to put tasks in 'Done') and youAreMaster.""",
            annotations = @McpAnnotations(title = "List my teams", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult listTeams(McpTransportContext context) {
        return executor.run(context, "list_teams", user -> myTeams(user).stream()
                .map(team -> toView(team, user))
                .toList());
    }

    @McpTool(name = "get_board",
            title = "Get a team board",
            description = """
                    Returns the Kanban board of one team: its columns, in order 'To do', 'Doing', 'Revision', \
                    'Done', each with its tasks. Use it to see what exists before creating, moving or \
                    assigning tasks, and to find task ids. Only members of the team can read its board.
                    Returns JSON: teamId, teamName, masterUserId and columns (name and tasks). Each task has \
                    id, title, description, column, teamId, assigneeUserId and assigneeName (both null when \
                    the task has no assignee).""",
            annotations = @McpAnnotations(title = "Get a team board", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult getBoard(
            McpTransportContext context,
            @McpToolParam(description = "Id of the team, from list_teams.") Long teamId) {
        return executor.run(context, "get_board", user -> {
            requireId(teamId, "teamId");
            List<TaskDto> tasks = taskService.getTasksByTeam(teamId, null, user);
            TeamDto team = findMyTeam(teamId, user);
            List<ColumnView> columns = COLUMNS.stream()
                    .map(column -> new ColumnView(column, tasks.stream()
                            .filter(task -> column.equals(task.getStatus()))
                            .map(KanbanMcpTools::toView)
                            .toList()))
                    .toList();
            return new BoardView(team.getId(), team.getName(), team.getMasterId(), columns);
        });
    }

    @McpTool(name = "list_members",
            title = "List team members",
            description = """
                    Lists the members of a team. Use it to find the user id of a person before assigning a \
                    task to them; only members can be assigned. Only members of the team can list its members.
                    Returns a JSON array: userId, name, email, isMaster and joinedAt.""",
            annotations = @McpAnnotations(title = "List team members", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult listMembers(
            McpTransportContext context,
            @McpToolParam(description = "Id of the team, from list_teams.") Long teamId) {
        return executor.run(context, "list_members", user -> {
            requireId(teamId, "teamId");
            List<TeamMemberDto> members = teamMemberService.listMembersByTeam(teamId, user);
            Long masterId = findMyTeam(teamId, user).getMasterId();
            return members.stream()
                    .map(member -> new MemberView(member.getUserId(), member.getUserName(), member.getUserEmail(),
                            member.getUserId().equals(masterId), member.getJoinedAt()))
                    .toList();
        });
    }

    // ---------- teams ----------

    @McpTool(name = "create_team",
            title = "Create a team",
            description = """
                    Creates a new team with an empty board. The user becomes its master and its first member. \
                    Use it only when the user asks for a new team; check list_teams first to avoid duplicates.
                    Returns the new team as JSON: id, name, masterUserId, youAreMaster.""",
            annotations = @McpAnnotations(title = "Create a team", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = false, openWorldHint = false))
    public CallToolResult createTeam(
            McpTransportContext context,
            @McpToolParam(description = "Name of the team, 1 to 100 characters.") String name) {
        return executor.run(context, "create_team", user -> {
            String teamName = requireText(name, "name", MAX_TEAM_NAME_LENGTH);
            return toView(teamService.createTeam(TeamDto.builder().name(teamName).build(), user), user);
        });
    }

    @McpTool(name = "invite_member",
            title = "Invite a member by email",
            description = """
                    Invites a person to a team by the email of their Kanban account. Only the team master can \
                    invite. The person must already have a Kanban account; they join the team only after \
                    accepting the invitation in the Kanban app, so they do not appear in list_members until then.
                    Returns the invitation as JSON: invitationId, teamId, teamName, invitedUserId, \
                    invitedUserName, invitedUserEmail, status (PENDING).""",
            annotations = @McpAnnotations(title = "Invite a member by email", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = false, openWorldHint = false))
    public CallToolResult inviteMember(
            McpTransportContext context,
            @McpToolParam(description = "Id of the team, from list_teams.") Long teamId,
            @McpToolParam(description = "Email of the person's Kanban account, e.g. ana@example.com.") String email) {
        return executor.run(context, "invite_member", user -> {
            requireId(teamId, "teamId");
            if (email == null || !EMAIL.matcher(email.trim()).matches()) {
                throw new McpToolArgumentException("'email' must be a valid email address.");
            }
            TeamInvitationDto invitation = invitationService.invite(teamId, email.trim(), user);
            return new InvitationView(invitation.getId(), invitation.getTeamId(), invitation.getTeamName(),
                    invitation.getInvitedUserId(), invitation.getInvitedUserName(),
                    invitation.getInvitedUserEmail(), String.valueOf(invitation.getStatus()));
        });
    }

    // ---------- tasks ----------

    @McpTool(name = "create_task",
            title = "Create a task",
            description = """
                    Creates a task on a team board. Any member of the team can create tasks. The task appears \
                    right away on the boards other members have open.
                    Returns the new task as JSON: id, title, description, column, teamId, assigneeUserId, \
                    assigneeName.""",
            annotations = @McpAnnotations(title = "Create a task", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = false, openWorldHint = false))
    public CallToolResult createTask(
            McpTransportContext context,
            @McpToolParam(description = "Id of the team, from list_teams.") Long teamId,
            @McpToolParam(description = "Title of the task, 1 to 100 characters.") String title,
            @McpToolParam(required = false, description = "Optional longer description of the task.")
            String description,
            @McpToolParam(required = false, description = """
                    Optional column: 'To do' (default), 'Doing', 'Revision' or 'Done'. Only the team master \
                    can create a task directly in 'Done'.""") String column,
            @McpToolParam(required = false, description = """
                    Optional user id of the assignee, from list_members; must be a member of the team. \
                    Defaults to the user themself.""") Long assigneeUserId) {
        return executor.run(context, "create_task", user -> {
            requireId(teamId, "teamId");
            TaskDto task = TaskDto.builder()
                    .teamId(teamId)
                    .title(requireText(title, "title", MAX_TITLE_LENGTH))
                    .description(description)
                    .status(column == null || column.isBlank() ? COLUMNS.getFirst() : normalizeColumn(column))
                    .userId(assigneeUserId != null ? assigneeUserId : user.getId())
                    .build();
            return toView(taskService.createTask(task, user));
        });
    }

    @McpTool(name = "update_task",
            title = "Edit a task",
            description = """
                    Changes the title and/or the description of a task. Any member of the task's team can \
                    edit it. Omitted fields keep their current value; at least one must be given. To change \
                    the column use move_task; to change the assignee use assign_task or unassign_task.
                    Returns the updated task as JSON.""",
            annotations = @McpAnnotations(title = "Edit a task", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult updateTask(
            McpTransportContext context,
            @McpToolParam(description = "Id of the task, from get_board.") Long taskId,
            @McpToolParam(required = false, description = "New title, 1 to 100 characters.") String title,
            @McpToolParam(required = false, description = "New description. An empty string clears it.")
            String description) {
        return executor.run(context, "update_task", user -> {
            requireId(taskId, "taskId");
            if (title == null && description == null) {
                throw new McpToolArgumentException("Give at least one of 'title' or 'description'.");
            }
            String newTitle = title == null ? null : requireText(title, "title", MAX_TITLE_LENGTH);
            return toView(taskService.updateTaskDetails(taskId, newTitle, description, user));
        });
    }

    @McpTool(name = "move_task",
            title = "Move a task to another column",
            description = """
                    Moves a task to another column of its board. Any member can move tasks between 'To do', \
                    'Doing' and 'Revision'; only the team master can move a task to 'Done'.
                    Returns the moved task as JSON.""",
            annotations = @McpAnnotations(title = "Move a task to another column", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult moveTask(
            McpTransportContext context,
            @McpToolParam(description = "Id of the task, from get_board.") Long taskId,
            @McpToolParam(description = "Target column: 'To do', 'Doing', 'Revision' or 'Done'.") String column) {
        return executor.run(context, "move_task", user -> {
            requireId(taskId, "taskId");
            return toView(taskService.updateStatus(taskId, normalizeColumn(column), user));
        });
    }

    @McpTool(name = "assign_task",
            title = "Assign a task",
            description = """
                    Sets the assignee of a task, replacing the current one. Any member of the task's team can \
                    do it, and the assignee must be a member of that team (see list_members). The new \
                    assignee gets a notification in the app.
                    Returns the updated task as JSON.""",
            annotations = @McpAnnotations(title = "Assign a task", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult assignTask(
            McpTransportContext context,
            @McpToolParam(description = "Id of the task, from get_board.") Long taskId,
            @McpToolParam(description = "User id of the new assignee, from list_members.") Long userId) {
        return executor.run(context, "assign_task", user -> {
            requireId(taskId, "taskId");
            requireId(userId, "userId");
            return toView(taskService.assignTask(taskId, userId, user));
        });
    }

    @McpTool(name = "unassign_task",
            title = "Remove the assignee of a task",
            description = """
                    Removes the assignee of a task, leaving it unassigned. Any member of the task's team can \
                    do it. Returns the updated task as JSON (assigneeUserId and assigneeName become null).""",
            annotations = @McpAnnotations(title = "Remove the assignee of a task", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult unassignTask(
            McpTransportContext context,
            @McpToolParam(description = "Id of the task, from get_board.") Long taskId) {
        return executor.run(context, "unassign_task", user -> {
            requireId(taskId, "taskId");
            return toView(taskService.unassignTask(taskId, user));
        });
    }

    @McpTool(name = "delete_task",
            title = "Delete a task",
            description = """
                    Permanently deletes a task; it cannot be undone. Any member of the task's team can delete \
                    it. Before calling, tell the user which task will be deleted and get their explicit \
                    confirmation, then call with confirm=true. Without confirm=true nothing is deleted.
                    Returns JSON with deletedTaskId.""",
            annotations = @McpAnnotations(title = "Delete a task", readOnlyHint = false,
                    destructiveHint = true, idempotentHint = false, openWorldHint = false))
    public CallToolResult deleteTask(
            McpTransportContext context,
            @McpToolParam(description = "Id of the task, from get_board.") Long taskId,
            @McpToolParam(required = false, description = """
                    Must be true to delete. Set it only after the user explicitly confirmed the deletion.""")
            Boolean confirm) {
        return executor.run(context, "delete_task", user -> {
            requireId(taskId, "taskId");
            if (!Boolean.TRUE.equals(confirm)) {
                throw new McpToolArgumentException("Task not deleted: deleting is permanent. Ask the user to "
                        + "confirm, then call delete_task again with confirm=true.");
            }
            taskService.deleteTask(taskId, user);
            return new DeletedTaskView(taskId);
        });
    }

    // ---------- helpers ----------

    private List<TeamDto> myTeams(User user) {
        return teamService.listMyTeams(user);
    }

    /** Called after a service call that already checked membership, so the team is always found. */
    private TeamDto findMyTeam(Long teamId, User user) {
        return myTeams(user).stream()
                .filter(team -> team.getId().equals(teamId))
                .findFirst()
                .orElseThrow(() -> new McpToolArgumentException("You are not a member of this team."));
    }

    /** Accepts the column name in any letter case ("doing", "TO DO") and returns the canonical name. */
    static String normalizeColumn(String column) {
        if (column != null) {
            String wanted = column.trim().toLowerCase(Locale.ROOT);
            for (String candidate : COLUMNS) {
                if (candidate.toLowerCase(Locale.ROOT).equals(wanted)) {
                    return candidate;
                }
            }
        }
        throw new McpToolArgumentException("Invalid column '" + column + "'. Use one of: To do, Doing, Revision, Done.");
    }

    private static void requireId(Long id, String name) {
        if (id == null || id <= 0) {
            throw new McpToolArgumentException("'" + name + "' is required and must be a positive id.");
        }
    }

    private static String requireText(String value, String name, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new McpToolArgumentException("'" + name + "' is required and cannot be blank.");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new McpToolArgumentException("'" + name + "' must have at most " + maxLength + " characters.");
        }
        return trimmed;
    }

    private static TeamView toView(TeamDto team, User user) {
        return new TeamView(team.getId(), team.getName(), team.getMasterId(), user.getId().equals(team.getMasterId()));
    }

    private static TaskView toView(TaskDto task) {
        return new TaskView(task.getId(), task.getTitle(), task.getDescription(), task.getStatus(), task.getTeamId(),
                task.getUserId(), task.getUserName());
    }
}
