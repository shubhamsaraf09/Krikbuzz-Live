package com.krikbuzz.llm;

import java.time.Duration;

/**
 * Minimal text completion contract shared by every LLM use (moderation, ask,
 * commentary). Implementations must honour the timeout and never log API keys.
 */
@FunctionalInterface
public interface LlmClient {

    /**
     * Returns the model text answer. Throws LlmException on any failure:
     * missing key, network error, HTTP error, timeout or empty answer.
     */
    String complete(String system, String user, Duration timeout) throws LlmException;
}
