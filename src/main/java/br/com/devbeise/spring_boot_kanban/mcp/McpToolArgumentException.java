package br.com.devbeise.spring_boot_kanban.mcp;

/** An invalid tool argument or a refused tool call. The message is returned to the AI as is. */
public class McpToolArgumentException extends RuntimeException {

    public McpToolArgumentException(String message) {
        super(message);
    }
}
