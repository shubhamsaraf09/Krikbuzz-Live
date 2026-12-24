package com.krikbuzz.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Gemini client using the generateContent REST API. The key travels in the
 * x-goog-api-key header, not in the URL, and is never logged.
 */
public class GeminiLlmClient implements LlmClient {

    private final LlmProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public GeminiLlmClient(LlmProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1, properties.getConnectTimeoutMs())))
                .build());
    }

    GeminiLlmClient(LlmProperties properties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    @Override
    public String complete(String system, String user, Duration timeout) throws LlmException {
        String key = properties.getGeminiApiKey();
        if (key == null || key.isBlank()) {
            throw new LlmException("gemini api key is not set");
        }
        try {
            Map<String, Object> body = Map.of(
                    "systemInstruction", Map.of(
                            "parts", List.of(Map.of("text", system == null ? "" : system))),
                    "contents", List.of(Map.of(
                            "role", "user",
                            "parts", List.of(Map.of("text", user == null ? "" : user)))),
                    "generationConfig", Map.of("temperature", 0));
            URI uri = URI.create(GroqLlmClient.trimTrailingSlash(properties.getGeminiBaseUrl())
                    + "/models/" + properties.getGeminiModel() + ":generateContent");
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(GroqLlmClient.effectiveTimeout(timeout))
                    .header("x-goog-api-key", key)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new LlmException("gemini returned HTTP " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode parts = root.path("candidates").path(0).path("content").path("parts");
            StringBuilder text = new StringBuilder();
            for (JsonNode part : parts) {
                JsonNode value = part.path("text");
                if (value.isTextual()) {
                    text.append(value.asText());
                }
            }
            if (text.toString().isBlank()) {
                throw new LlmException("gemini returned an empty answer");
            }
            return text.toString();
        } catch (LlmException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new LlmException("gemini call interrupted");
        } catch (Exception ex) {
            throw new LlmException("gemini call failed: " + ex.getClass().getSimpleName());
        }
    }
}
