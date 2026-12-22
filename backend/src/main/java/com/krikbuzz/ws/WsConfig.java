package com.krikbuzz.ws;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Registers the native Spring WebSocket handler (no STOMP, no SockJS) at /ws.
 * No allowed origins are set on purpose: Spring then accepts same-origin
 * handshakes only, which matches the one-URL deployment.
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
        registry.addHandler(handler, "/ws");
    }
}
