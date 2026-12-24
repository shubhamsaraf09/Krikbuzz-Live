package com.krikbuzz.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.krikbuzz.support.MutableClock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Router tests with fake LlmClients. No network, no real provider. */
class LlmRouterTest {

    private static final Duration TIMEOUT = Duration.ofMillis(200);

    private static LlmProperties propsWithKeys() {
        LlmProperties properties = new LlmProperties();
        properties.setGroqApiKey("test-groq-key");
        properties.setGeminiApiKey("test-gemini-key");
        return properties;
    }

    private static LlmClient failing(AtomicInteger calls, String name) {
        return (system, user, timeout) -> {
            calls.incrementAndGet();
            throw new LlmException(name + " down");
        };
    }

    private static LlmClient answering(AtomicInteger calls, String answer) {
        return (system, user, timeout) -> {
            calls.incrementAndGet();
            return answer;
        };
    }

    @Test
    void triesNextProviderWhenTheFirstFails() {
        AtomicInteger groqCalls = new AtomicInteger();
        AtomicInteger geminiCalls = new AtomicInteger();
        LlmRouter router = new LlmRouter(
                propsWithKeys(),
                Map.of("groq", failing(groqCalls, "groq"),
                        "gemini", answering(geminiCalls, "gemini answer")),
                new MutableClock(1_000));
        try {
            Optional<String> result = router.complete("moderation", "sys", "user", TIMEOUT);
            assertThat(result).contains("gemini answer");
            assertThat(groqCalls).hasValue(1);
            assertThat(geminiCalls).hasValue(1);
        } finally {
            router.shutdown();
        }
    }

    @Test
    void returnsEmptyWhenEveryProviderFails() {
        AtomicInteger calls = new AtomicInteger();
        LlmRouter router = new LlmRouter(
                propsWithKeys(),
                Map.of("groq", failing(calls, "groq"), "gemini", failing(calls, "gemini")),
                new MutableClock(1_000));
        try {
            assertThat(router.complete("moderation", "sys", "user", TIMEOUT)).isEmpty();
            assertThat(calls).hasValue(2);
        } finally {
            router.shutdown();
        }
    }

    @Test
    void noKeysMeansUnavailableWithoutCallingClients() {
        LlmProperties properties = new LlmProperties();
        AtomicInteger calls = new AtomicInteger();
        LlmRouter router = new LlmRouter(
                properties,
                Map.of("groq", answering(calls, "never"), "gemini", answering(calls, "never")),
                new MutableClock(1_000));
        try {
            assertThat(router.complete("moderation", "sys", "user", TIMEOUT)).isEmpty();
            assertThat(calls).hasValue(0);
        } finally {
            router.shutdown();
        }
    }

    @Test
    void purposeSelectsProviderOrder() {
        LlmProperties properties = propsWithKeys();
        properties.setModerationOrder("groq,gemini");
        properties.setAskOrder("gemini,groq");
        AtomicInteger groqCalls = new AtomicInteger();
        AtomicInteger geminiCalls = new AtomicInteger();
        List<String> order = new ArrayList<>();
        LlmRouter router = new LlmRouter(
                properties,
                Map.of("groq", (s, u, t) -> {
                    groqCalls.incrementAndGet();
                    order.add("groq");
                    return "groq";
                }, "gemini", (s, u, t) -> {
                    geminiCalls.incrementAndGet();
                    order.add("gemini");
                    return "gemini";
                }),
                new MutableClock(1_000));
        try {
            assertThat(router.complete("moderation", "s", "u", TIMEOUT)).contains("groq");
            assertThat(router.complete("ask", "s", "u", TIMEOUT)).contains("gemini");
            assertThat(order).containsExactly("groq", "gemini");
        } finally {
            router.shutdown();
        }
    }

    @Test
    void circuitBreakerSkipsProviderForThirtySecondsAfterThreeFailures() {
        LlmProperties properties = propsWithKeys();
        properties.setModerationOrder("groq");
        MutableClock clock = new MutableClock(1_000_000);
        AtomicInteger calls = new AtomicInteger();
        LlmRouter router = new LlmRouter(
                properties, Map.of("groq", failing(calls, "groq")), clock);
        try {
            for (int i = 0; i < 3; i++) {
                assertThat(router.complete("moderation", "s", "u", TIMEOUT)).isEmpty();
            }
            assertThat(calls).hasValue(3);

            // Circuit is open: no call at all.
            assertThat(router.complete("moderation", "s", "u", TIMEOUT)).isEmpty();
            assertThat(calls).hasValue(3);

            // Still open after 29 s.
            clock.advance(Duration.ofSeconds(29));
            assertThat(router.complete("moderation", "s", "u", TIMEOUT)).isEmpty();
            assertThat(calls).hasValue(3);

            // After 30 s the provider is tried again.
            clock.advance(Duration.ofSeconds(2));
            assertThat(router.complete("moderation", "s", "u", TIMEOUT)).isEmpty();
            assertThat(calls).hasValue(4);
        } finally {
            router.shutdown();
        }
    }

    @Test
    void slowClientTimesOutAndReturnsEmpty() {
        LlmProperties properties = propsWithKeys();
        properties.setModerationOrder("groq");
        LlmClient slow = (system, user, timeout) -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new LlmException("interrupted");
            }
            return "{\"abusive\":false}";
        };
        LlmRouter router = new LlmRouter(
                properties, Map.of("groq", slow), new MutableClock(1_000));
        try {
            long start = System.currentTimeMillis();
            Optional<String> result =
                    router.complete("moderation", "s", "u", Duration.ofMillis(100));
            long elapsed = System.currentTimeMillis() - start;
            assertThat(result).isEmpty();
            assertThat(elapsed).isLessThan(2_000);
        } finally {
            router.shutdown();
        }
    }

    @Test
    void emptyAnswerCountsAsFailure() {
        LlmProperties properties = propsWithKeys();
        properties.setModerationOrder("groq,gemini");
        AtomicInteger geminiCalls = new AtomicInteger();
        LlmRouter router = new LlmRouter(
                properties,
                Map.of("groq", (s, u, t) -> "   ",
                        "gemini", answering(geminiCalls, "{\"abusive\":false}")),
                new MutableClock(1_000));
        try {
            assertThat(router.complete("moderation", "s", "u", TIMEOUT))
                    .contains("{\"abusive\":false}");
            assertThat(geminiCalls).hasValue(1);
        } finally {
            router.shutdown();
        }
    }
}
