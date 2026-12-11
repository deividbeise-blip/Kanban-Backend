package br.com.devbeise.spring_boot_kanban.mcp;

import br.com.devbeise.spring_boot_kanban.database.model.User;
import io.modelcontextprotocol.common.McpTransportContext;

/**
 * Who is calling the MCP endpoint: the owner of the personal access token and the token id.
 * Set by {@link PersonalAccessTokenAuthenticationFilter} as a request attribute and copied into the
 * MCP transport context (see {@link McpSecurityConfiguration}), where the tools read it.
 * Passed explicitly instead of read from SecurityContextHolder, so it does not depend on which
 * thread runs the tool.
 */
public record McpCaller(User user, Long tokenId) {

    /** Key used both as request attribute and as transport context key. */
    public static final String KEY = McpCaller.class.getName();

    public Long userId() {
        return user.getId();
    }

    /** The caller stored in the transport context, or null when there is none. */
    public static McpCaller from(McpTransportContext context) {
        return context != null && context.get(KEY) instanceof McpCaller caller ? caller : null;
    }
}
