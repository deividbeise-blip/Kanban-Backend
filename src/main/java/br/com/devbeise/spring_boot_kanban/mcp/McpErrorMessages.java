package br.com.devbeise.spring_boot_kanban.mcp;

import br.com.devbeise.spring_boot_kanban.exception.AccessDeniedBusinessException;
import br.com.devbeise.spring_boot_kanban.exception.BusinessRuleException;
import br.com.devbeise.spring_boot_kanban.exception.DuplicateResourceException;
import br.com.devbeise.spring_boot_kanban.exception.ResourceNotFoundException;

import java.util.Map;

/**
 * Turns an exception thrown by a tool into the message the AI receives.
 *
 * The services keep their messages (in Portuguese, shown by the web app); the MCP tools answer in
 * English, so the known service messages are translated here. Unknown messages fall back to a
 * generic text per exception type, and unexpected errors never expose internal details.
 */
public final class McpErrorMessages {

    static final String UNEXPECTED_ERROR = "Unexpected server error. Try again later.";

    private static final Map<String, String> TRANSLATIONS = Map.ofEntries(
            Map.entry("Você não faz parte desta equipe.", "You are not a member of this team."),
            Map.entry("Apenas o master da equipe pode realizar esta ação.",
                    "Only the master of this team can do this."),
            Map.entry("Apenas o master da equipe pode mover uma task para 'Done'.",
                    "Only the master of this team can put a task in the 'Done' column."),
            Map.entry("Tarefa sem equipe associada.", "This task does not belong to any team."),
            Map.entry("Equipe não encontrada.", "Team not found."),
            Map.entry("Tarefa não encontrada.", "Task not found."),
            Map.entry("Usuário não encontrado.", "User not found."),
            Map.entry("O responsável precisa ser membro da equipe.",
                    "The assignee must be a member of the task's team. Use list_members to see who is."),
            Map.entry("Status inválido. Use: To do, Doing, Revision ou Done.",
                    "Invalid column. Use one of: To do, Doing, Revision, Done."),
            Map.entry("Este usuário não possui conta.",
                    "There is no Kanban account with this email. The person has to sign up first."),
            Map.entry("Este usuário já é membro da equipe.", "This user is already a member of this team."),
            Map.entry("Já existe um convite pendente para este usuário.",
                    "This user already has a pending invitation to this team.")
    );

    private McpErrorMessages() {
    }

    /** True when the error is expected (bad input, permission, business rule), not a server failure. */
    static boolean isExpected(Throwable error) {
        return error instanceof McpToolArgumentException
                || error instanceof AccessDeniedBusinessException
                || error instanceof ResourceNotFoundException
                || error instanceof DuplicateResourceException
                || error instanceof BusinessRuleException
                || error instanceof IllegalArgumentException;
    }

    static String messageFor(Throwable error) {
        if (error instanceof McpToolArgumentException) {
            return error.getMessage();
        }
        if (!isExpected(error)) {
            return UNEXPECTED_ERROR;
        }
        String translated = TRANSLATIONS.get(error.getMessage());
        if (translated != null) {
            return translated;
        }
        if (error instanceof AccessDeniedBusinessException) {
            return "You do not have permission to do this.";
        }
        if (error instanceof ResourceNotFoundException) {
            return "Not found.";
        }
        if (error instanceof DuplicateResourceException || error instanceof BusinessRuleException) {
            return "This conflicts with the current state of the board.";
        }
        return "Invalid argument.";
    }
}
