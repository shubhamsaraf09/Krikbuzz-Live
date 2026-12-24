package com.krikbuzz.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.llm.LlmClient;
import com.krikbuzz.llm.LlmException;
import com.krikbuzz.llm.LlmProperties;
import com.krikbuzz.llm.LlmRouter;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import java.sql.Connection;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * Moderation runs outside any DB transaction. Five slow LLM calls must not
 * hold all 5 connections of the pool.
 */
@SpringBootTest(properties = {
        "app.simulator.enabled=false",
        "app.llm.moderation-timeout-ms=10000"
})
@Import(ChatTransactionTest.FakeConfig.class)
class ChatTransactionTest {

    static final CountDownLatch CALLS_STARTED = new CountDownLatch(5);
    static final CountDownLatch RELEASE = new CountDownLatch(1);

    @TestConfiguration
    static class FakeConfig {

        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        }

        @Bean
        @Primary
        LlmRouter testLlmRouter() {
            LlmProperties properties = new LlmProperties();
            properties.setGroqApiKey("test-key");
            properties.setModerationOrder("groq");
            properties.setModerationTimeoutMs(10_000);
            LlmClient slow = (system, user, timeout) -> {
                CALLS_STARTED.countDown();
                try {
                    if (!RELEASE.await(10, TimeUnit.SECONDS)) {
                        throw new LlmException("not released");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new LlmException("interrupted");
                }
                return "{\"abusive\":false}";
            };
            return new LlmRouter(properties, Map.of("groq", slow),
                    Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        }
    }

    @Autowired
    ChatService chatService;

    @Autowired
    MatchRepository matches;

    @Autowired
    UserRepository users;

    @Autowired
    DataSource dataSource;

    @Autowired
    ChatMessageRepository messages;

    @Test
    void slowModerationDoesNotHoldDatabaseConnections() throws Exception {
        String matchId = "tx-" + UUID.randomUUID();
        matches.save(new Match(matchId, "Transaction Test", "live"));
        String email = "tx-" + UUID.randomUUID() + "@test.local";
        User fan = users.save(new User(email, "not-used", "Tx Fan", Role.FAN));

        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<ChatMessageView>> sends = new ArrayList<>();
        try {
            for (int i = 0; i < 5; i++) {
                String text = "message " + i;
                sends.add(pool.submit(() -> chatService.send(matchId, email, text)));
            }
            assertThat(CALLS_STARTED.await(5, TimeUnit.SECONDS))
                    .as("five moderation calls should be in flight")
                    .isTrue();

            // All 5 pool connections are free while moderation waits on the LLM.
            Future<Boolean> connection = pool.submit(() -> {
                try (Connection ignored = dataSource.getConnection()) {
                    return true;
                }
            });
            assertThat(connection.get(1_500, TimeUnit.MILLISECONDS))
                    .as("a DB connection must be available during moderation")
                    .isTrue();

            RELEASE.countDown();
            for (Future<ChatMessageView> send : sends) {
                ChatMessageView view = send.get(5, TimeUnit.SECONDS);
                assertThat(view.text()).startsWith("message ");
            }
            assertThat(messages.findAll().stream()
                    .filter(m -> m.getMatchId().equals(matchId))
                    .toList()).hasSize(5);
            assertThat(fan.getId()).isNotNull();
        } finally {
            RELEASE.countDown();
            pool.shutdownNow();
        }
    }
}
