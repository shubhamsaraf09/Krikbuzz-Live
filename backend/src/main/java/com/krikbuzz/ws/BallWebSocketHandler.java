package com.krikbuzz.ws;

import com.krikbuzz.chat.ChatMessageView;
import com.krikbuzz.chat.ChatService;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.prediction.LeaderboardEntry;
import com.krikbuzz.prediction.LeaderboardService;
import java.util.List;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Native Spring WebSocket endpoint /ws?matchId=<id>&since=<seq>.
 *
 * <p>Public (no token), same origin. Missing since means live only. Unknown or
 * invalid matchId closes the socket with 1008 (policy violation). Messages are
 * the BallView JSON with type "ball".</p>
 */
@Component
public class BallWebSocketHandler extends TextWebSocketHandler {

    static final int POLICY_VIOLATION = CloseStatus.POLICY_VIOLATION.getCode();
    static final int SEND_TIME_LIMIT_MS = 5_000;
    static final int BUFFER_SIZE_LIMIT_BYTES = 64 * 1024;
    private static final int MAX_MATCH_ID_LENGTH = 64;

    private static final Logger log = LoggerFactory.getLogger(BallWebSocketHandler.class);

    private final MatchHub matchHub;
    private final MatchRepository matchRepository;
    private final LeaderboardService leaderboardService;
    private final ChatService chatService;
    private final Map<String, Subscription> subscriptions = new ConcurrentHashMap<>();

    public BallWebSocketHandler(
            MatchHub matchHub,
            MatchRepository matchRepository,
            LeaderboardService leaderboardService,
            ChatService chatService) {
        this.matchHub = matchHub;
        this.matchRepository = matchRepository;
        this.leaderboardService = leaderboardService;
        this.chatService = chatService;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        WsParams params = parseQuery(session.getUri());
        if (params.matchId() == null || params.matchId().isBlank()
                || params.matchId().length() > MAX_MATCH_ID_LENGTH) {
            closeQuietly(session, POLICY_VIOLATION, "Missing or invalid matchId");
            return;
        }
        if (params.invalidSince()) {
            closeQuietly(session, POLICY_VIOLATION, "Invalid since");
            return;
        }
        if (!matchRepository.existsById(params.matchId())) {
            closeQuietly(session, POLICY_VIOLATION, "Unknown match");
            return;
        }

        // Belt and suspenders: the hub already isolates each client through its own
        // queue and sender thread. The decorator adds a send time limit and buffer cap.
        WebSocketSession decorated = new ConcurrentWebSocketSessionDecorator(
                session, SEND_TIME_LIMIT_MS, BUFFER_SIZE_LIMIT_BYTES);
        BallSink sink = new BallSink() {
            @Override
            public void sendText(String json) throws Exception {
                decorated.sendMessage(new TextMessage(json));
            }

            @Override
            public void sendPing() throws Exception {
                decorated.sendMessage(new PingMessage());
            }

            @Override
            public void close(int code, String reason) {
                // Async: a slow client's close frame must never block the thread that
                // detected it (for example the simulator's publish thread).
                Thread.startVirtualThread(() -> {
                    try {
                        if (decorated.isOpen()) {
                            decorated.close(new CloseStatus(code, truncateReason(reason)));
                        }
                    } catch (IOException | RuntimeException ex) {
                        log.debug("WebSocket close failed for session {}: {}",
                                session.getId(), ex.getMessage());
                    }
                });
            }
        };
        // Send the current leaderboard once on connect (not part of ball replay).
        List<LeaderboardEntry> initialLeaderboard = null;
        try {
            initialLeaderboard = leaderboardService.leaderboard(
                    params.matchId(), LeaderboardService.WS_TOP);
        } catch (RuntimeException ex) {
            log.warn("Initial leaderboard failed for match {}: {}",
                    params.matchId(), ex.getMessage());
        }
        // Send the last 50 chat messages on connect (oldest first, no seq).
        List<ChatMessageView> initialChat = null;
        try {
            initialChat = chatService.recent(params.matchId(), ChatService.RECENT_ON_CONNECT);
        } catch (RuntimeException ex) {
            log.warn("Initial chat history failed for match {}: {}",
                    params.matchId(), ex.getMessage());
        }
        Subscription subscription = matchHub.subscribe(
                params.matchId(), params.since(), sink, initialLeaderboard, initialChat);
        subscriptions.put(session.getId(), subscription);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // The socket is receive-only: chat messages are sent only via POST /chat.
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Subscription subscription = subscriptions.remove(session.getId());
        if (subscription != null) {
            subscription.close();
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        Subscription subscription = subscriptions.remove(session.getId());
        if (subscription != null) {
            subscription.close();
        }
    }

    private static void closeQuietly(WebSocketSession session, int code, String reason) {
        try {
            session.close(new CloseStatus(code, truncateReason(reason)));
        } catch (IOException | RuntimeException ex) {
            log.debug("Could not close session {}: {}", session.getId(), ex.getMessage());
        }
    }

    private static String truncateReason(String reason) {
        if (reason == null) {
            return "";
        }
        return reason.length() <= 120 ? reason : reason.substring(0, 120);
    }

    record WsParams(String matchId, Integer since, boolean invalidSince) {
    }

    static WsParams parseQuery(URI uri) {
        String matchId = null;
        Integer since = null;
        boolean invalidSince = false;
        if (uri != null && uri.getRawQuery() != null && !uri.getRawQuery().isBlank()) {
            for (String pair : uri.getRawQuery().split("&")) {
                int eq = pair.indexOf('=');
                String key = decode(eq >= 0 ? pair.substring(0, eq) : pair);
                String value = eq >= 0 ? decode(pair.substring(eq + 1)) : "";
                if ("matchId".equals(key)) {
                    matchId = value;
                } else if ("since".equals(key)) {
                    try {
                        since = Math.max(0, Integer.parseInt(value.trim()));
                    } catch (NumberFormatException ex) {
                        invalidSince = true;
                    }
                }
            }
        }
        return new WsParams(matchId, since, invalidSince);
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return value;
        }
    }
}
