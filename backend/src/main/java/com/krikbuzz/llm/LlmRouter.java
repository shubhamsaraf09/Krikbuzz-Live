package com.krikbuzz.llm;

import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Chooses a provider per purpose from config, falls back to the next provider
 * on failure, and has a circuit breaker per provider: after 3 consecutive
 * failures that provider is skipped for 30 seconds, so a down provider does not
 * add latency to every request.
 *
 * <p>If no provider has an API key, complete() returns empty at once and the
 * caller uses its deterministic fallback.</p>
 */
public class LlmRouter {

    private static final Logger log = LoggerFactory.getLogger(LlmRouter.class);

    private final LlmProperties properties;
    private final Map<String, LlmClient> clients;
    private final Clock clock;
    private final Map<String, CircuitState> circuits = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public LlmRouter(LlmProperties properties, Map<String, LlmClient> clients, Clock clock) {
        this.properties = properties;
        this.clients = Map.copyOf(clients);
        this.clock = clock;
    }

    public Optional<String> complete(
            String purpose, String system, String user, Duration timeout) {
        Duration effectiveTimeout = GroqLlmClient.effectiveTimeout(timeout);
        for (String provider : properties.providerOrder(purpose)) {
            LlmClient client = clients.get(provider);
            if (client == null || !properties.hasKey(provider)) {
                continue;
            }
            CircuitState state = circuits.computeIfAbsent(provider, key -> new CircuitState());
            if (!state.allow(clock.millis(), properties.getCircuitOpenMs())) {
                continue;
            }
            try {
                String text = callWithTimeout(client, system, user, effectiveTimeout);
                if (text == null || text.isBlank()) {
                    throw new LlmException("empty answer");
                }
                state.recordSuccess();
                return Optional.of(text);
            } catch (Exception ex) {
                state.recordFailure(clock.millis(),
                        properties.getCircuitFailureThreshold(), properties.getCircuitOpenMs());
                log.warn("LLM provider {} failed for {}: {}",
                        provider, purpose, messageOf(ex));
            }
        }
        return Optional.empty();
    }

    private String callWithTimeout(
            LlmClient client, String system, String user, Duration timeout) throws Exception {
        long timeoutMs = Math.max(1, timeout.toMillis());
        Future<String> future = executor.submit(() -> client.complete(system, user, timeout));
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new LlmException("call timed out");
        } catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new LlmException("call interrupted");
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof Exception exception) {
                throw exception;
            }
            throw new LlmException("call failed");
        }
    }

    /** Clears all circuit breaker state. Used by tests. */
    public void resetCircuitBreakers() {
        circuits.clear();
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    private static String messageOf(Throwable ex) {
        return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
    }

    private static final class CircuitState {

        private int consecutiveFailures;
        private long openUntilMillis;

        synchronized boolean allow(long now, long openMs) {
            if (openUntilMillis > 0) {
                if (now < openUntilMillis) {
                    return false;
                }
                openUntilMillis = 0;
                consecutiveFailures = 0;
            }
            return true;
        }

        synchronized void recordSuccess() {
            consecutiveFailures = 0;
            openUntilMillis = 0;
        }

        synchronized void recordFailure(long now, int threshold, long openMs) {
            consecutiveFailures++;
            if (threshold > 0 && consecutiveFailures >= threshold) {
                openUntilMillis = now + Math.max(0, openMs);
                consecutiveFailures = 0;
            }
        }
    }
}
