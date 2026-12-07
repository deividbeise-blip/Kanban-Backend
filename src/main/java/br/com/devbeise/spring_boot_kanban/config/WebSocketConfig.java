package br.com.devbeise.spring_boot_kanban.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP over native WebSocket at /ws with Spring's in-memory simple broker.
 * No external broker, no SockJS fallback and no heartbeat scheduler: all browsers we
 * target support WebSocket, and this keeps the footprint small on the free plan.
 */
@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final StompAuthChannelInterceptor stompAuthChannelInterceptor;

    // Same property as the REST CORS configuration, so both accept the same origins.
    @Value("${app.cors.allowed-origins:http://localhost:5173}")
    private String allowedOrigins;

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOrigins(SecurityConfiguration.parseOrigins(allowedOrigins).toArray(String[]::new));
        // Do not enable setPreserveReceiveOrder: its channel decorator swallows exceptions thrown by
        // StompAuthChannelInterceptor, so rejected frames would get no ERROR frame and stay connected.
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // Each client receives broadcasts in the order they were published.
        registry.setPreservePublishOrder(true);
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(stompAuthChannelInterceptor);
    }
}
