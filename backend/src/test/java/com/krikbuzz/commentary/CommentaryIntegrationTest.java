package com.krikbuzz.commentary;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallPublisher;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.feed.ExtraType;
import com.krikbuzz.llm.LlmClient;
import com.krikbuzz.llm.LlmException;
import com.krikbuzz.llm.LlmProperties;
import com.krikbuzz.llm.LlmRouter;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.support.MutableClock;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/** Async commentary tests with a fake LlmClient, no network and no simulator. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.simulator.enabled=false",
                "app.commentary.queue-capacity=2",
                "app.commentary.llm-calls-per-minute=100",
                "app.commentary.timeout-ms=150",
                "app.commentary.backfill-initial-delay-ms=3600000",
                "app.commentary.backfill-interval-ms=3600000"
        })
@Import(CommentaryIntegrationTest.FakeConfig.class)
class CommentaryIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static final class FakeLlm implements LlmClient {

        final AtomicInteger calls = new AtomicInteger();
        volatile Behavior behavior = (system, user, timeout) -> "Good ball.";
        volatile CountDownLatch blockLatch;
        volatile CountDownLatch entered = new CountDownLatch(1);

        @Override
        public String complete(String system, String user, Duration timeout) throws LlmException {
            calls.incrementAndGet();
            entered.countDown();
            CountDownLatch latch = blockLatch;
            if (latch != null) {
                try {
                    if (!latch.await(5, TimeUnit.SECONDS)) {
                        throw new LlmException("not released");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new LlmException("interrupted");
                }
            }
            return behavior.complete(system, user, timeout);
        }
    }

    interface Behavior {
        String complete(String system, String user, Duration timeout) throws LlmException;
    }

    @TestConfiguration
    static class FakeConfig {

        static final MutableClock CLOCK = new MutableClock(1_700_000_000_000L);
        static final FakeLlm FAKE = new FakeLlm();
        static final AtomicReference<LlmRouter> ROUTER = new AtomicReference<>();

        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }

        @Bean
        @Primary
        LlmRouter testLlmRouter() {
            LlmProperties properties = new LlmProperties();
            properties.setGroqApiKey("test-key");
            properties.setCommentaryOrder("groq");
            LlmRouter router = new LlmRouter(properties, Map.of("groq", FAKE), CLOCK);
            ROUTER.set(router);
            return router;
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    MatchRepository matches;

    @Autowired
    BallRepository balls;

    @Autowired
    BallPublisher ballPublisher;

    @Autowired
    CommentaryRepository commentaryRepository;

    @Autowired
    CommentaryService commentaryService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetFake() {
        FakeConfig.FAKE.calls.set(0);
        FakeConfig.FAKE.behavior = (system, user, timeout) -> "Good ball.";
        FakeConfig.FAKE.blockLatch = null;
        FakeConfig.FAKE.entered = new CountDownLatch(1);
        if (FakeConfig.ROUTER.get() != null) {
            FakeConfig.ROUTER.get().resetCircuitBreakers();
        }
    }

    @AfterEach
    void releaseFake() {
        CountDownLatch latch = FakeConfig.FAKE.blockLatch;
        if (latch != null) {
            latch.countDown();
        }
        FakeConfig.FAKE.blockLatch = null;
    }

    private String newMatch() {
        String id = "comm-" + UUID.randomUUID();
        matches.save(new Match(id, "Commentary Test", "live"));
        return id;
    }

    private BallView storeBall(String matchId, int seq, int runs, ExtraType extra,
            int extraRuns, boolean wicket, String wicketKind) {
        Ball ball = new Ball(matchId, seq, 1, (seq - 1) / 6, (seq - 1) % 6 + 1,
                "A. Batter", "B. Bowler", runs, extra, extraRuns, wicket, wicketKind,
                extra != ExtraType.WIDE && extra != ExtraType.NOBALL);
        Ball saved = balls.save(ball);
        return BallView.from(saved);
    }

    private static void await(BooleanSupplier condition, long timeoutMs, String message)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(25);
        }
        assertThat(condition.getAsBoolean()).as(message).isTrue();
    }

    private int commentaryRows(String matchId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from commentary where match_id = ?", Integer.class, matchId);
        return count == null ? 0 : count;
    }

    private String baseUrl() {
        return "http://localhost:" + port;
    }

    private String wsUrl(String matchId, Integer since) {
        return "ws://localhost:" + port + "/ws?matchId=" + matchId
                + (since == null ? "" : "&since=" + since);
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

        JsonNode nextOfType(String type, long timeoutMs) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (true) {
                long left = Math.max(1, deadline - System.currentTimeMillis());
                String msg = messages.poll(left, TimeUnit.MILLISECONDS);
                assertThat(msg).as("expected WS message of type " + type).isNotNull();
                JsonNode node = MAPPER.readTree(msg);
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
    void ballAlwaysGetsATemplateLineWhenTheLlmFails() throws Exception {
        String matchId = newMatch();
        FakeConfig.FAKE.behavior = (system, user, timeout) -> {
            throw new LlmException("provider down");
        };
        BallView view = storeBall(matchId, 1, 0, ExtraType.NONE, 0, false, null);
        ballPublisher.publish(view);

        await(() -> commentaryRepository.findText(matchId, 1).isPresent(), 3000,
                "template commentary should be stored when the LLM fails");
        assertThat(commentaryRepository.findText(matchId, 1).orElseThrow())
                .isEqualTo(CommentaryTemplates.line(view));
    }

    @Test
    void slowLlmDoesNotDelayBallBroadcastAndWsGetsCommentaryMessage() throws Exception {
        String matchId = newMatch();
        FakeConfig.FAKE.blockLatch = new CountDownLatch(1);
        FakeConfig.FAKE.behavior = (system, user, timeout) -> "Bad answer 99";
        WsClient client = WsClient.connect(wsUrl(matchId, null));
        try {
            // Initial leaderboard on connect.
            client.nextOfType("leaderboard", 3000);

            BallView view = storeBall(matchId, 1, 4, ExtraType.NONE, 0, false, null);
            long start = System.currentTimeMillis();
            ballPublisher.publish(view);
            long elapsed = System.currentTimeMillis() - start;
            assertThat(elapsed)
                    .as("ball publish must not wait for commentary")
                    .isLessThan(500);

            // The ball arrives immediately with commentary still null.
            JsonNode ball = client.nextOfType("ball", 2000);
            assertThat(ball.get("seq").asInt()).isEqualTo(1);
            assertThat(ball.has("commentary")).isTrue();
            assertThat(ball.get("commentary").isNull()).isTrue();

            // Slow LLM times out at 150 ms and the template line is broadcast.
            JsonNode commentary = client.nextOfType("commentary", 3000);
            assertThat(commentary.get("seq").asInt()).isEqualTo(1);
            assertThat(commentary.get("text").asText())
                    .isEqualTo(CommentaryTemplates.line(view));
            assertThat(commentary.has("seq")).isTrue();
        } finally {
            client.close();
        }
    }

    @Test
    void overflowingTheQueueFallsBackToTemplates() throws Exception {
        String matchId = newMatch();
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch bothWorkersInLlm = new CountDownLatch(2);
        FakeConfig.FAKE.blockLatch = release;
        FakeConfig.FAKE.entered = bothWorkersInLlm;
        FakeConfig.FAKE.behavior = (system, user, timeout) -> "Good ball.";

        BallView first = storeBall(matchId, 1, 1, ExtraType.NONE, 0, false, null);
        BallView second = storeBall(matchId, 2, 1, ExtraType.NONE, 0, false, null);
        try {
            ballPublisher.publish(first);
            ballPublisher.publish(second);
            assertThat(bothWorkersInLlm.await(3, TimeUnit.SECONDS))
                    .as("both workers should be busy in the slow LLM")
                    .isTrue();

            // Queue capacity is 2. Balls 5 and 6 must overflow to templates at once.
            BallView third = storeBall(matchId, 3, 1, ExtraType.NONE, 0, false, null);
            BallView fourth = storeBall(matchId, 4, 1, ExtraType.NONE, 0, false, null);
            BallView fifth = storeBall(matchId, 5, 0, ExtraType.NONE, 0, false, null);
            BallView sixth = storeBall(matchId, 6, 4, ExtraType.NONE, 0, false, null);
            ballPublisher.publish(third);
            ballPublisher.publish(fourth);
            ballPublisher.publish(fifth);
            ballPublisher.publish(sixth);

            await(() -> commentaryRepository.findText(matchId, 5).isPresent()
                            && commentaryRepository.findText(matchId, 6).isPresent(),
                    3000, "overflow balls should get template lines while workers are blocked");
            assertThat(commentaryRepository.findText(matchId, 5).orElseThrow())
                    .isEqualTo(CommentaryTemplates.line(fifth));
            assertThat(commentaryRepository.findText(matchId, 6).orElseThrow())
                    .isEqualTo(CommentaryTemplates.line(sixth));
        } finally {
            release.countDown();
        }
        await(() -> commentaryRepository.findText(matchId, 1).isPresent()
                        && commentaryRepository.findText(matchId, 2).isPresent()
                        && commentaryRepository.findText(matchId, 3).isPresent()
                        && commentaryRepository.findText(matchId, 4).isPresent(),
                4000, "all balls should have commentary");
        assertThat(commentaryRows(matchId)).isEqualTo(6);
    }

    @Test
    void answerWithNumberNotInBallDataIsRejectedAndTemplateUsed() throws Exception {
        String matchId = newMatch();
        FakeConfig.FAKE.behavior = (system, user, timeout) ->
                "A. Batter smashes 99 runs!";
        BallView view = storeBall(matchId, 1, 4, ExtraType.NONE, 0, false, null);
        ballPublisher.publish(view);

        await(() -> commentaryRepository.findText(matchId, 1).isPresent(), 3000,
                "commentary should be stored");
        String stored = commentaryRepository.findText(matchId, 1).orElseThrow();
        assertThat(stored).doesNotContain("99");
        assertThat(stored).isEqualTo(CommentaryTemplates.line(view));
    }

    @Test
    void answerWithNumbersFromBallDataIsAccepted() throws Exception {
        String matchId = newMatch();
        FakeConfig.FAKE.behavior = (system, user, timeout) -> "A. Batter takes 4 runs.";
        BallView view = storeBall(matchId, 1, 4, ExtraType.NONE, 0, false, null);
        ballPublisher.publish(view);

        await(() -> commentaryRepository.findText(matchId, 1).isPresent(), 3000,
                "commentary should be stored");
        assertThat(commentaryRepository.findText(matchId, 1).orElseThrow())
                .isEqualTo("A. Batter takes 4 runs.");
    }

    @Test
    void commentaryRowIsUniquePerMatchAndSeq() {
        String matchId = newMatch();
        assertThat(commentaryRepository.insertIfAbsent(matchId, 7, "first line")).isTrue();
        assertThat(commentaryRepository.insertIfAbsent(matchId, 7, "second line")).isFalse();
        assertThat(commentaryRepository.insertIfAbsent(matchId, 8, "other seq")).isTrue();

        assertThat(commentaryRows(matchId)).isEqualTo(2);
        assertThat(commentaryRepository.findText(matchId, 7).orElseThrow())
                .isEqualTo("first line");
    }

    @Test
    void replayedBallsIncludeTheCommentaryField() throws Exception {
        String matchId = newMatch();
        storeBall(matchId, 1, 0, ExtraType.WIDE, 1, false, null);
        storeBall(matchId, 2, 4, ExtraType.NONE, 0, false, null);
        commentaryRepository.insertIfAbsent(matchId, 1, "A wide to start.");

        // REST GET balls?since=0 includes commentary when it exists, null otherwise.
        HttpResponse<String> response = HTTP.send(
                HttpRequest.newBuilder(URI.create(
                                baseUrl() + "/api/matches/" + matchId + "/balls?since=0"))
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.get("balls").size()).isEqualTo(2);
        assertThat(body.get("balls").get(0).get("commentary").asText())
                .isEqualTo("A wide to start.");
        assertThat(body.get("balls").get(1).has("commentary")).isTrue();
        assertThat(body.get("balls").get(1).get("commentary").isNull()).isTrue();

        // WS replay includes the same commentary field.
        WsClient client = WsClient.connect(wsUrl(matchId, 0));
        try {
            JsonNode first = client.nextOfType("ball", 3000);
            assertThat(first.get("seq").asInt()).isEqualTo(1);
            assertThat(first.get("commentary").asText()).isEqualTo("A wide to start.");
            JsonNode second = client.nextOfType("ball", 3000);
            assertThat(second.get("seq").asInt()).isEqualTo(2);
            assertThat(second.has("commentary")).isTrue();
            assertThat(second.get("commentary").isNull()).isTrue();
        } finally {
            client.close();
        }
    }

    @Test
    void backfillGivesTemplateLinesToRecentBallsWithoutCommentary() {
        String matchId = newMatch();
        storeBall(matchId, 1, 0, ExtraType.NONE, 0, false, null);
        BallView second = storeBall(matchId, 2, 6, ExtraType.NONE, 0, false, null);
        // One ball already has a stored LLM line; backfill must keep it.
        commentaryRepository.insertIfAbsent(matchId, 1, "Already stored.");

        commentaryService.backfillRecent();

        assertThat(commentaryRepository.findText(matchId, 1).orElseThrow())
                .isEqualTo("Already stored.");
        assertThat(commentaryRepository.findText(matchId, 2).orElseThrow())
                .isEqualTo(CommentaryTemplates.line(second));
        assertThat(commentaryRows(matchId)).isEqualTo(2);
    }

    @Test
    void templateBackfillIsIdempotent() {
        String matchId = newMatch();
        storeBall(matchId, 1, 1, ExtraType.NONE, 0, false, null);
        commentaryService.backfillRecent();
        String firstLine = commentaryRepository.findText(matchId, 1).orElseThrow();
        commentaryService.backfillRecent();
        assertThat(commentaryRepository.findText(matchId, 1).orElseThrow())
                .isEqualTo(firstLine);
        assertThat(commentaryRows(matchId)).isEqualTo(1);
    }
}
