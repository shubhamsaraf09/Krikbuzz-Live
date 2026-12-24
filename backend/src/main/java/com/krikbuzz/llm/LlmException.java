package com.krikbuzz.llm;

/** Any LLM call failure: missing key, network, HTTP, timeout or bad answer. */
public class LlmException extends Exception {

    public LlmException(String message) {
        super(message);
    }
}
