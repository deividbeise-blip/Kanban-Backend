package br.com.devbeise.spring_boot_kanban.mcp;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minimal MCP client for tests: sends JSON-RPC requests to the Streamable HTTP endpoint (/mcp) of the
 * running application, the same way AI assistants do. Never throws on 4xx/5xx.
 */
public class McpTestClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient client;
    private final AtomicInteger ids = new AtomicInteger();

    public McpTestClient(int port) {
        this.client = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    public Response listTools(String bearerToken) {
        return request(bearerToken, "tools/list", Map.of());
    }

    public Response callTool(String bearerToken, String tool, Map<String, Object> arguments) {
        return request(bearerToken, "tools/call", Map.of("name", tool, "arguments", arguments));
    }

    public Response request(String bearerToken, String method, Map<String, Object> params) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", ids.incrementAndGet());
        body.put("method", method);
        body.put("params", params);

        RestClient.RequestBodySpec request = client.post().uri("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.ACCEPT, "application/json, text/event-stream")
                .body(JSON.writeValueAsString(body));
        if (bearerToken != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
        }
        return request.exchange((req, response) -> new Response(
                response.getStatusCode().value(),
                response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER),
                StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8)));
    }

    /** HTTP status and body of an MCP response, with helpers for tool results. */
    public record Response(int status, String retryAfter, String body) {

        public <T> T read(String jsonPath) {
            return JsonPath.read(body, jsonPath);
        }

        /** True when the tool ran and reported an error (isError=true). */
        public boolean isToolError() {
            return Boolean.TRUE.equals(read("$.result.isError"));
        }

        /** The text the tool returned: JSON on success, the error message on error. */
        public String toolText() {
            return read("$.result.content[0].text");
        }

        public <T> T toolResult(String jsonPath) {
            return JsonPath.read(toolText(), jsonPath);
        }

        public Long toolResultLong(String jsonPath) {
            Number value = toolResult(jsonPath);
            return value == null ? null : value.longValue();
        }

        /** Fails with the full response when the call was not a successful tool call. */
        public Response expectToolSuccess() {
            if (status != 200 || isToolError()) {
                throw new AssertionError("Expected a successful tool call but got HTTP " + status + ": " + body);
            }
            return this;
        }
    }
}
