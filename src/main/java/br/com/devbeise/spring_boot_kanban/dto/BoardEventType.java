package br.com.devbeise.spring_boot_kanban.dto;

/** Kinds of change broadcast on /topic/teams/{teamId}/board. */
public enum BoardEventType {
    TASK_CREATED,
    /** Title, description or assignee changed (also sent when a member leaves and their tasks are unassigned). */
    TASK_UPDATED,
    /** Status (board column) changed. */
    TASK_MOVED,
    TASK_DELETED,
    TEAM_DELETED
}
