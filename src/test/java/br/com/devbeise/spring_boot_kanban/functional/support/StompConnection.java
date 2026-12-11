package br.com.devbeise.spring_boot_kanban.functional.support;

import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** A real STOMP client connected to /ws with a user's access token, as the frontend does. */
public final class StompConnection {

    public static final long TIMEOUT_SECONDS = 5;

    private final WebSocketStompClient client;
    private final StompSession session;
    private final ErrorRecorder errors;

    private StompConnection(WebSocketStompClient client, StompSession session, ErrorRecorder errors) {
        this.client = client;
        this.session = session;
        this.errors = errors;
    }

    public static StompConnection open(int port, String accessToken) {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        ErrorRecorder errors = new ErrorRecorder();
        StompHeaders connectHeaders = new StompHeaders();
        connectHeaders.add("Authorization", "Bearer " + accessToken);
        try {
            StompSession session = client.connectAsync("ws://localhost:" + port + "/ws",
                            new WebSocketHttpHeaders(), connectHeaders, errors)
                    .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return new StompConnection(client, session, errors);
        } catch (Exception e) {
            client.stop();
            throw new AssertionError("Could not open the STOMP connection", e);
        }
    }

    /** Subscribes and returns the queue that receives every message payload (JSON text). */
    public BlockingQueue<String> subscribe(String destination) {
        BlockingQueue<String> payloads = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return byte[].class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                payloads.add(new String((byte[]) payload, StandardCharsets.UTF_8));
            }
        });
        return payloads;
    }

    public void send(String destination, String json) {
        StompHeaders headers = new StompHeaders();
        headers.setDestination(destination);
        headers.setContentType(MimeTypeUtils.APPLICATION_JSON);
        session.send(headers, json.getBytes(StandardCharsets.UTF_8));
    }

    /** The "message" header of the STOMP ERROR frame the server sent before closing the connection. */
    public String awaitError() {
        try {
            return errors.error.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError("Expected a STOMP ERROR frame from the server", e);
        }
    }

    public void close() {
        try {
            if (session.isConnected()) {
                session.disconnect();
            }
        } finally {
            client.stop();
        }
    }

    private static class ErrorRecorder extends StompSessionHandlerAdapter {
        private final CompletableFuture<String> error = new CompletableFuture<>();

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            error.complete(headers.getFirst("message"));
        }
    }
}
