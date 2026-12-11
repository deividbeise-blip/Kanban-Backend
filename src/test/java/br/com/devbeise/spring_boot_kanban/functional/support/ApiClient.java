package br.com.devbeise.spring_boot_kanban.functional.support;

import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;

/**
 * Black-box HTTP client for the running application. Never throws on 4xx/5xx: every call returns the
 * status and the raw body, so steps can assert on rejections as well as on successes.
 */
public class ApiClient {

    private final Environment environment;
    private volatile RestClient restClient;

    public ApiClient(Environment environment) {
        this.environment = environment;
    }

    /** The random port the server listens on (known only after the server has started). */
    public int port() {
        return environment.getRequiredProperty("local.server.port", Integer.class);
    }

    public ApiResponse get(String token, String uriTemplate, Object... uriVariables) {
        return send(HttpMethod.GET, token, null, uriTemplate, uriVariables);
    }

    public ApiResponse post(String token, Object body, String uriTemplate, Object... uriVariables) {
        return send(HttpMethod.POST, token, body, uriTemplate, uriVariables);
    }

    public ApiResponse put(String token, Object body, String uriTemplate, Object... uriVariables) {
        return send(HttpMethod.PUT, token, body, uriTemplate, uriVariables);
    }

    public ApiResponse patch(String token, String uriTemplate, Object... uriVariables) {
        return send(HttpMethod.PATCH, token, null, uriTemplate, uriVariables);
    }

    public ApiResponse delete(String token, String uriTemplate, Object... uriVariables) {
        return send(HttpMethod.DELETE, token, null, uriTemplate, uriVariables);
    }

    private ApiResponse send(HttpMethod method, String token, Object body, String uriTemplate, Object... uriVariables) {
        RestClient.RequestBodySpec request = client().method(method).uri(uriTemplate, uriVariables);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        return request.exchange((req, response) -> new ApiResponse(
                response.getStatusCode().value(),
                StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8)));
    }

    private RestClient client() {
        if (restClient == null) {
            restClient = RestClient.builder()
                    .baseUrl("http://localhost:" + port())
                    // JDK client: supports PATCH and gives access to the body of error responses.
                    .requestFactory(new JdkClientHttpRequestFactory())
                    .build();
        }
        return restClient;
    }
}
