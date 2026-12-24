package com.krikbuzz.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the real HTTP clients and the router. Tests replace the router bean. */
@Configuration
public class LlmConfig {

    @Bean
    public LlmClient groqLlmClient(LlmProperties properties, ObjectMapper objectMapper) {
        return new GroqLlmClient(properties, objectMapper);
    }

    @Bean
    public LlmClient geminiLlmClient(LlmProperties properties, ObjectMapper objectMapper) {
        return new GeminiLlmClient(properties, objectMapper);
    }

    @Bean
    public LlmRouter llmRouter(
            LlmProperties properties,
            @Qualifier("groqLlmClient") LlmClient groq,
            @Qualifier("geminiLlmClient") LlmClient gemini,
            Clock clock) {
        Map<String, LlmClient> clients = new LinkedHashMap<>();
        clients.put("groq", groq);
        clients.put("gemini", gemini);
        return new LlmRouter(properties, clients, clock);
    }
}
