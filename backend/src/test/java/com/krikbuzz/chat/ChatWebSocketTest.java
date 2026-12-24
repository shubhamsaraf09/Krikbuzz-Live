package com.krikbuzz.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Real WebSocket chat tests against the embedded server and H2 test database.
 * No LLM keys are set in tests, so clean messages use the keyword-only path.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.simulator.enabled=false")
class ChatWebSocketTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    int port;

    @Autowired
    MatchRepository matches;

    @Autowired
    ChatMessageRepository chatMessages;

    private String baseUrl() {
        return "http://localhost:" + port;
    }

    private String newMatch() {
        String id = "chat-ws-" + UUID.randomUUID();
        matches.save(new Match(id, "Chat WS Test", "live"));
        return id;
    }

    private String signup(String name) throws Exception {
        String email = name.toLowerCase().replace(" ", "-") + "-" + UUID.randomUUID()
                + "@test.local";
        String body = MAPPER.writeValueAsString(java.util.Map.of(
                "email", email, "password", "Password123!", "name", name));
        HttpResponse<String> response = HTTP.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/auth/signup"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(201);
        return MAPPER.readTree(response.body()).get("token").asText();
    }

    private HttpResponse<String> postChat(String matchId, String token, String text)
            throws Exception {
        String body = MAPPER.writeValueAsString(java.util.Map.of("text", text));
        return HTTP.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/matches/" + matchId + "/chat"))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + token)
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private String wsUrl(String matchId) {
        return "ws://localhost:" + port + "/ws?matchId=" + matchId;
    }

    private static final class WsClient implements WebSocket.Listener {

        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final StringBuilder buffer = new StringBuilder();
        private WebSocket socket;

        static WsClient connect(String url) throws Exception {
            WsClient client = new WsClient();
            client.socket = HTTP.newWebSocketBuilder()
                    .buildAsync(URI.create(url), client)
                    .get(5, TimeUnit.SECONDS);
            return client;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                messages.add(buffer.toString());
                buffer.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        JsonNode nextJson(long timeoutMs) throws Exception {
            String msg = messages.poll(timeoutMs, TimeUnit.MILLISECONDS);
            assertThat(msg).as("expected a WebSocket message").isNotNull();
            return MAPPER.readTree(msg);
        }

        JsonNode nextOfType(String type, long timeoutMs) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (true) {
                long left = Math.max(1, deadline - System.currentTimeMillis());
                JsonNode node = nextJson(left);
                if (type.equals(node.get("type").asText())) {
                    return node;
                }
            }
        }

        void close() {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
        }
    }

    @Test
    void chatMessageIsBroadcastToEveryWsClientWithoutSeq() throws Exception {
        String matchId = newMatch();
        String token = signup("Ws Chat Fan");
        WsClient first = WsClient.connect(wsUrl(matchId));
        WsClient second = WsClient.connect(wsUrl(matchId));
        try {
            // Initial leaderboard arrives first on connect.
            assertThat(first.nextJson(3000).get("type").asText()).isEqualTo("leaderboard");
            assertThat(second.nextJson(3000).get("type").asText()).isEqualTo("leaderboard");

            HttpResponse<String> sent = postChat(matchId, token, "what a shot!");
            assertThat(sent.statusCode()).isEqualTo(201);
            long messageId = MAPPER.readTree(sent.body()).get("id").asLong();

            for (WsClient client : new WsClient[]{first, second}) {
                JsonNode node = client.nextJson(3000);
                assertThat(node.get("type").asText()).isEqualTo("chat");
                assertThat(node.get("id").asLong()).isEqualTo(messageId);
                assertThat(node.get("matchId").asText()).isEqualTo(matchId);
                assertThat(node.get("userId").isNumber()).isTrue();
                assertThat(node.get("name").asText()).isEqualTo("Ws Chat Fan");
                assertThat(node.get("text").asText()).isEqualTo("what a shot!");
                assertThat(node.get("createdAt").isTextual()).isTrue();
                assertThat(node.has("seq")).isFalse();
            }
        } finally {
            first.close();
            second.close();
        }
    }

    @Test
    void newConnectionReceivesRecentChatHistoryOldestFirst() throws Exception {
        String matchId = newMatch();
        String token = signup("History Ws Fan");
        assertThat(postChat(matchId, token, "first message").statusCode()).isEqualTo(201);
        assertThat(postChat(matchId, token, "second message").statusCode()).isEqualTo(201);

        WsClient client = WsClient.connect(wsUrl(matchId));
        try {
            assertThat(client.nextJson(3000).get("type").asText()).isEqualTo("leaderboard");
            JsonNode first = client.nextOfType("chat", 3000);
            JsonNode second = client.nextOfType("chat", 3000);
            assertThat(first.get("text").asText()).isEqualTo("first message");
            assertThat(second.get("text").asText()).isEqualTo("second message");
            assertThat(first.has("seq")).isFalse();
            assertThat(second.has("seq")).isFalse();
        } finally {
            client.close();
        }
    }

    @Test
    void blockedMessageIsNotStoredAndNotBroadcast() throws Exception {
        String matchId = newMatch();
        String token = signup("Blocked Ws Fan");
        WsClient client = WsClient.connect(wsUrl(matchId));
        try {
            assertThat(client.nextJson(3000).get("type").asText()).isEqualTo("leaderboard");

            HttpResponse<String> blocked = postChat(matchId, token, "fuck you");
            assertThat(blocked.statusCode()).isEqualTo(422);
            assertThat(blocked.body()).contains("message blocked by moderation");

            assertThat(client.messages.poll(400, TimeUnit.MILLISECONDS)).isNull();
            assertThat(chatMessages.findAll().stream()
                    .filter(m -> m.getMatchId().equals(matchId))
                    .toList()).isEmpty();

            HttpResponse<String> history = HTTP.send(
                    HttpRequest.newBuilder(URI.create(
                                    baseUrl() + "/api/matches/" + matchId + "/chat"))
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(history.statusCode()).isEqualTo(200);
            assertThat(MAPPER.readTree(history.body()).get("messages").size()).isZero();
        } finally {
            client.close();
        }
    }
}
