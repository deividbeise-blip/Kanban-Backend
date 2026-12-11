package br.com.devbeise.spring_boot_kanban.mcp;

import br.com.devbeise.spring_boot_kanban.database.model.User;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.function.Function;

/**
 * Runs every MCP tool call the same way:
 * <ol>
 *   <li>takes the authenticated caller from the transport context;</li>
 *   <li>runs the action, which calls the existing services (same rules, permissions and board events
 *       as the REST API);</li>
 *   <li>returns the result as JSON text, or a clear error message with isError=true;</li>
 *   <li>writes one audit line: user id, token id, tool name and success/error. Never the raw token,
 *       never the arguments or the task content.</li>
 * </ol>
 */
@Slf4j
@Component
public class McpToolExecutor {

    private static final Logger AUDIT = LoggerFactory.getLogger("kanban.mcp.audit");
    static final String NOT_AUTHENTICATED_MESSAGE = "Not authenticated. Use a valid personal access token.";

    private final JsonMapper jsonMapper;

    public McpToolExecutor(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public CallToolResult run(McpTransportContext context, String tool, Function<User, Object> action) {
        McpCaller caller = McpCaller.from(context);
        if (caller == null) {
            AUDIT.warn("mcp_tool_call tool={} userId=- tokenId=- result=error reason=NotAuthenticated", tool);
            return error(NOT_AUTHENTICATED_MESSAGE);
        }

        try {
            Object result = action.apply(caller.user());
            AUDIT.info("mcp_tool_call tool={} userId={} tokenId={} result=success",
                    tool, caller.userId(), caller.tokenId());
            return CallToolResult.builder()
                    .addTextContent(jsonMapper.writeValueAsString(result))
                    .isError(false)
                    .build();
        } catch (RuntimeException e) {
            AUDIT.info("mcp_tool_call tool={} userId={} tokenId={} result=error reason={}",
                    tool, caller.userId(), caller.tokenId(), e.getClass().getSimpleName());
            if (!McpErrorMessages.isExpected(e)) {
                log.error("Unexpected error in MCP tool {} (userId={}, tokenId={})",
                        tool, caller.userId(), caller.tokenId(), e);
            }
            return error(McpErrorMessages.messageFor(e));
        }
    }

    private static CallToolResult error(String message) {
        return CallToolResult.builder().addTextContent(message).isError(true).build();
    }
}
