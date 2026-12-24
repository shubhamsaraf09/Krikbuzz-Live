package com.krikbuzz.ws;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallPublisher;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.feed.ExtraType;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.prediction.Prediction;
import com.krikbuzz.prediction.PredictionRepository;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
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
 * Real WebSocket tests against the embedded server and H2 test database.
 * No external service is used.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.simulator.enabled=false")
class WebSocketHubIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @LocalServerPort
    int port;

    @Autowired
    MatchRepository matchRepository;

    @Autowired
    BallRepository ballRepository;

    @Autowired
    BallPublisher ballPublisher;

    @Autowired
    UserRepository userRepository;

    @Autowired
    PredictionRepository predictionRepository;

    private String newMatch(String prefix) {
        String id = prefix + "-" + UUID.randomUUID();
        matchRepository.save(new Match(id, "Test Match", "live"));
        return id;
    }

    private void storeAndPublish(String matchId, int seq) {
        Ball ball = new Ball(matchId, seq, 1, (seq - 1) / 6, (seq - 1) % 6 + 1,
                "A. Batter", "B. Bowler", 1, ExtraType.NONE, 0, false, null, true);
        ballRepository.save(ball);
        ballPublisher.publish(BallView.from(ball));
    }

    private void storeOnly(String matchId, int seq) {
        Ball ball = new Ball(matchId, seq, 1, (seq - 1) / 6, (seq - 1) % 6 + 1,
                "A. Batter", "B. Bowler", 1, ExtraType.NONE, 0, false, null, true);
        ballRepository.save(ball);
    }

    private String wsUrl(String matchId, Integer since) {
        String query = "matchId=" + matchId + (since == null ? "" : "&since=" + since);
        return "ws://localhost:" + port + "/ws?" + query;
    }

    private static final class WsClient implements WebSocket.Listener {

        final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        final CompletableFuture<Integer> closed = new CompletableFuture<>();
        private final StringBuilder buffer = new StringBuilder();
        private WebSocket socket;

        static WsClient connect(String url, String... headers) throws Exception {
            WebSocket.Builder builder = HTTP.newWebSocketBuilder();
            for (int i = 0; i < headers.length; i += 2) {
                builder.header(headers[i], headers[i + 1]);
            }
            WsClient client = new WsClient();
            client.socket = builder.buildAsync(URI.create(url), client)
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

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            closed.complete(statusCode);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            closed.complete(-1);
        }

        String nextJson(long timeoutMs) throws Exception {
            String msg = messages.poll(timeoutMs, TimeUnit.MILLISECONDS);
            assertThat(msg).as("expected a WebSocket message").isNotNull();
            return msg;
        }

        /** Next ball message, skipping control messages. */
        JsonNode nextBall(long timeoutMs) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (true) {
                long left = Math.max(1, deadline - System.currentTimeMillis());
                String msg = messages.poll(left, TimeUnit.MILLISECONDS);
                assertThat(msg).as("expected a WebSocket message").isNotNull();
                JsonNode node = MAPPER.readTree(msg);
                String type = node.get("type").asText();
                if ("leaderboard".equals(type) || "chat".equals(type)
                        || "commentary".equals(type)) {
                    continue;
                }
                assertThat(type).isEqualTo("ball");
                return node;
            }
        }

        /** Asserts that no further ball arrives; control messages are ignored. */
        void assertNoMoreBalls(long waitMs) throws Exception {
            long deadline = System.currentTimeMillis() + waitMs;
            while (System.currentTimeMillis() < deadline) {
                long left = Math.max(1, deadline - System.currentTimeMillis());
                String msg = messages.poll(left, TimeUnit.MILLISECONDS);
                if (msg == null) {
                    return;
                }
                JsonNode node = MAPPER.readTree(msg);
                assertThat(node.get("type").asText()).isNotEqualTo("ball");
            }
        }

        int nextSeq(long timeoutMs) throws Exception {
            return nextBall(timeoutMs).get("seq").asInt();
        }

        void close() {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
        }
    }

    @Test
    void reconnectWithSinceReceivesMissedBallsFirstThenLiveBalls() throws Exception {
        String matchId = newMatch("ws-reconnect");
        storeOnly(matchId, 1);
        storeOnly(matchId, 2);
        storeOnly(matchId, 3);

        WsClient first = WsClient.connect(wsUrl(matchId, 0));
        try {
            List<Integer> firstSeqs = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                firstSeqs.add(first.nextSeq(3000));
            }
            assertThat(firstSeqs).containsExactly(1, 2, 3);
            first.close();
            assertThat(first.closed.get(5, TimeUnit.SECONDS)).isEqualTo(1000);
        } finally {
            first.close();
        }

        // More balls are produced while the client is disconnected.
        storeAndPublish(matchId, 4);
        storeAndPublish(matchId, 5);
        storeAndPublish(matchId, 6);

        WsClient second = WsClient.connect(wsUrl(matchId, 3));
        try {
            List<Integer> seqs = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                seqs.add(second.nextSeq(3000));
            }
            // Live balls follow the replay.
            storeAndPublish(matchId, 7);
            storeAndPublish(matchId, 8);
            seqs.add(second.nextSeq(3000));
            seqs.add(second.nextSeq(3000));

            assertThat(seqs).containsExactly(4, 5, 6, 7, 8);
            second.assertNoMoreBalls(300);
        } finally {
            second.close();
        }
    }

    @Test
    void missingSinceMeansLiveOnly() throws Exception {
        String matchId = newMatch("ws-live");
        storeOnly(matchId, 1);
        storeOnly(matchId, 2);

        WsClient client = WsClient.connect(wsUrl(matchId, null));
        try {
            // The initial leaderboard arrives on connect, then no live balls yet.
            JsonNode initial = MAPPER.readTree(client.nextJson(3000));
            assertThat(initial.get("type").asText()).isEqualTo("leaderboard");
            assertThat(client.messages.poll(300, TimeUnit.MILLISECONDS)).isNull();
            storeAndPublish(matchId, 3);
            assertThat(client.nextSeq(3000)).isEqualTo(3);
        } finally {
            client.close();
        }
    }

    @Test
    void handshakeBehindTlsProxyWithPublicOriginIsAccepted() throws Exception {
        String matchId = newMatch("ws-proxy");
        storeOnly(matchId, 1);

        WsClient client = WsClient.connect(wsUrl(matchId, 0),
                "Origin", "https://example.onrender.com",
                "X-Forwarded-Proto", "https");
        try {
            // A successful buildAsync means the server answered 101 Switching Protocols.
            assertThat(client.nextSeq(3000)).isEqualTo(1);
        } finally {
            client.close();
        }
    }

    @Test
    void unknownMatchClosesWithPolicyViolation() throws Exception {
        WsClient client = WsClient.connect(wsUrl("no-such-match", 0));
        try {
            assertThat(client.closed.get(5, TimeUnit.SECONDS)).isEqualTo(1008);
        } finally {
            client.close();
        }
    }

    @Test
    void ballMessagesCarryTheBallViewContract() throws Exception {
        String matchId = newMatch("ws-contract");
        storeOnly(matchId, 1);

        WsClient client = WsClient.connect(wsUrl(matchId, 0));
        try {
            JsonNode node = client.nextBall(3000);
            assertThat(node.get("type").asText()).isEqualTo("ball");
            assertThat(node.get("seq").asInt()).isEqualTo(1);
            assertThat(node.get("matchId").asText()).isEqualTo(matchId);
            assertThat(node.get("innings").asInt()).isEqualTo(1);
            assertThat(node.get("over").asInt()).isEqualTo(0);
            assertThat(node.get("ballInOver").asInt()).isEqualTo(1);
            assertThat(node.get("batter").asText()).isEqualTo("A. Batter");
            assertThat(node.get("bowler").asText()).isEqualTo("B. Bowler");
            assertThat(node.get("runs").asInt()).isEqualTo(1);
            assertThat(node.get("extraType").asText()).isEqualTo("none");
            assertThat(node.get("extraRuns").asInt()).isEqualTo(0);
            assertThat(node.get("wicket").asBoolean()).isFalse();
            assertThat(node.get("legalBall").asBoolean()).isTrue();
            assertThat(node.has("overNumber")).isFalse();
        } finally {
            client.close();
        }
    }

    @Test
    void leaderboardIsSentOnConnectAndAfterAnOverEnds() throws Exception {
        String matchId = newMatch("ws-lb");
        User fan = userRepository.save(new User(
                "leader-" + UUID.randomUUID() + "@test.local",
                "not-used",
                "Leader Fan",
                Role.FAN));
        Prediction prediction = predictionRepository.save(
                new Prediction(fan.getId(), matchId, 1, 0, "6-10"));

        WsClient client = WsClient.connect(wsUrl(matchId, 0));
        try {
            // First message on connect is the current leaderboard (empty: unscored).
            JsonNode initial = MAPPER.readTree(client.nextJson(3000));
            assertThat(initial.get("type").asText()).isEqualTo("leaderboard");
            assertThat(initial.has("seq")).isFalse();
            assertThat(initial.get("leaderboard").size()).isZero();

            // Six legal balls (1 run each) complete over 0 with total 6 -> "6-10".
            for (int seq = 1; seq <= 6; seq++) {
                storeAndPublish(matchId, seq);
            }

            List<Integer> ballSeqs = new ArrayList<>();
            JsonNode update = null;
            long deadline = System.currentTimeMillis() + 5000;
            while (update == null && System.currentTimeMillis() < deadline) {
                JsonNode node = MAPPER.readTree(client.nextJson(1000));
                String type = node.get("type").asText();
                if ("leaderboard".equals(type)) {
                    update = node;
                } else if ("commentary".equals(type) || "chat".equals(type)) {
                    continue;
                } else {
                    assertThat(type).isEqualTo("ball");
                    ballSeqs.add(node.get("seq").asInt());
                }
            }

            assertThat(ballSeqs).containsExactly(1, 2, 3, 4, 5, 6);
            assertThat(update).as("leaderboard update after the over").isNotNull();
            assertThat(update.has("seq")).isFalse();
            JsonNode row = update.get("leaderboard").get(0);
            assertThat(row.get("name").asText()).isEqualTo("Leader Fan");
            assertThat(row.get("points").asInt()).isEqualTo(10);
            assertThat(row.get("predictions").asInt()).isEqualTo(1);
            assertThat(row.get("correct").asInt()).isEqualTo(1);
            assertThat(predictionRepository.findById(prediction.getId())
                    .orElseThrow().getPoints()).isEqualTo(10);
        } finally {
            client.close();
        }
    }

    @Test
    void fiftyConcurrentWebSocketClientsAllGetEveryBall() throws Exception {
        String matchId = newMatch("ws-50");
        storeOnly(matchId, 1);
        storeOnly(matchId, 2);

        List<WsClient> clients = new ArrayList<>();
        try {
            for (int i = 0; i < 50; i++) {
                clients.add(WsClient.connect(wsUrl(matchId, 0)));
            }
            for (WsClient client : clients) {
                assertThat(client.nextSeq(5000)).isEqualTo(1);
                assertThat(client.nextSeq(5000)).isEqualTo(2);
            }
            storeAndPublish(matchId, 3);
            storeAndPublish(matchId, 4);
            storeAndPublish(matchId, 5);
            for (WsClient client : clients) {
                assertThat(client.nextSeq(5000)).isEqualTo(3);
                assertThat(client.nextSeq(5000)).isEqualTo(4);
                assertThat(client.nextSeq(5000)).isEqualTo(5);
                client.assertNoMoreBalls(200);
            }
        } finally {
            for (WsClient client : clients) {
                client.close();
            }
        }
    }
}
