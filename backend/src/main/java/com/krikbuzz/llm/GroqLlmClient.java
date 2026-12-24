package com.krikbuzz.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Groq client using its OpenAI-compatible chat completions REST API.
 * The API key is only sent in the Authorization header and is never logged.
 */
public class GroqLlmClient implements LlmClient {

    private final LlmProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public GroqLlmClient(LlmProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1, properties.getConnectTimeoutMs())))
                .build());
    }

    GroqLlmClient(LlmProperties properties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    @Override
    public String complete(String system, String user, Duration timeout) throws LlmException {
        String key = properties.getGroqApiKey();
        if (key == null || key.isBlank()) {
            throw new LlmException("groq api key is not set");
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", properties.getGroqModel());
            body.put("temperature", 0);
            body.put("messages", List.of(
                    Map.of("role", "system", "content", system == null ? "" : system),
                    Map.of("role", "user", "content", user == null ? "" : user)));
            HttpRequest request = HttpRequest.newBuilder(
                            URI.create(trimTrailingSlash(properties.getGroqBaseUrl())
                                    + "/chat/completions"))
                    .timeout(effectiveTimeout(timeout))
                    .header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new LlmException("groq returned HTTP " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (!content.isTextual() || content.asText().isBlank()) {
                throw new LlmException("groq returned an empty answer");
            }
            return content.asText();
        } catch (LlmException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new LlmException("groq call interrupted");
        } catch (Exception ex) {
            throw new LlmException("groq call failed: " + ex.getClass().getSimpleName());
        }
    }

    static Duration effectiveTimeout(Duration timeout) {
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            return Duration.ofSeconds(2);
        }
        return timeout;
    }

    static String trimTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
