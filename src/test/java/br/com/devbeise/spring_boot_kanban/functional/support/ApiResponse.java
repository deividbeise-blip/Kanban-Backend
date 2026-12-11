package br.com.devbeise.spring_boot_kanban.functional.support;

import com.jayway.jsonpath.JsonPath;

import java.util.List;

/** Status and raw body of an HTTP response, with JsonPath helpers to read the body. */
public record ApiResponse(int status, String body) {

    public boolean isSuccessful() {
        return status >= 200 && status < 300;
    }

    public <T> T read(String jsonPath) {
        return JsonPath.read(body, jsonPath);
    }

    public String readString(String jsonPath) {
        Object value = read(jsonPath);
        return value == null ? null : value.toString();
    }

    public Long readLong(String jsonPath) {
        Number value = read(jsonPath);
        return value == null ? null : value.longValue();
    }

    public <T> List<T> readList(String jsonPath) {
        return read(jsonPath);
    }

    /** Fails with the status and body, so a failing step shows what the API actually answered. */
    public ApiResponse expectStatus(int expected) {
        if (status != expected) {
            throw new AssertionError("Expected HTTP " + expected + " but got " + status + ": " + body);
        }
        return this;
    }

    @Override
    public String toString() {
        return "HTTP " + status + " " + body;
    }
}
