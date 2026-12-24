package com.krikbuzz.ws;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Registers the native Spring WebSocket handler (no STOMP, no SockJS) at /ws.
 * The socket is public and read-only, with no cookies or session, so all
 * origin patterns are allowed. The app runs behind a TLS proxy (Render) and
 * server.forward-headers-strategy=framework makes the scheme and host follow
 * the X-Forwarded-* headers from that proxy.
 */
@Configuration
@EnableWebSocket
public class WsConfig implements WebSocketConfigurer {

    private final BallWebSocketHandler handler;

    public WsConfig(BallWebSocketHandler handler) {
        this.handler = handler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws").setAllowedOriginPatterns("*");
    }
}
