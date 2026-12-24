package com.krikbuzz.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** LLM settings from application.yml (prefix app.llm). Keys come from env vars. */
@Component
@ConfigurationProperties(prefix = "app.llm")
public class LlmProperties {

    private String groqApiKey = "";
    private String geminiApiKey = "";
    private String groqModel = "llama-3.1-8b-instant";
    private String geminiModel = "gemini-2.0-flash";
    private String groqBaseUrl = "https://api.groq.com/openai/v1";
    private String geminiBaseUrl = "https://generativelanguage.googleapis.com/v1beta";
    private String moderationOrder = "groq,gemini";
    private String askOrder = "groq,gemini";
    private String commentaryOrder = "groq,gemini";
    private long connectTimeoutMs = 2000;
    private long moderationTimeoutMs = 2000;
    private int circuitFailureThreshold = 3;
    private long circuitOpenMs = 30_000;

    public boolean hasKey(String provider) {
        if ("groq".equals(provider)) {
            return groqApiKey != null && !groqApiKey.isBlank();
        }
        if ("gemini".equals(provider)) {
            return geminiApiKey != null && !geminiApiKey.isBlank();
        }
        return false;
    }

    /** Provider order for a purpose (moderation, ask, commentary), from config. */
    public List<String> providerOrder(String purpose) {
        String raw = switch (purpose == null ? "" : purpose) {
            case "ask" -> askOrder;
            case "commentary" -> commentaryOrder;
            default -> moderationOrder;
        };
        List<String> order = new ArrayList<>();
        if (raw == null) {
            return order;
        }
        for (String part : raw.split(",")) {
            String provider = part.trim().toLowerCase(Locale.ROOT);
            if (("groq".equals(provider) || "gemini".equals(provider))
                    && !order.contains(provider)) {
                order.add(provider);
            }
        }
        return order;
    }

    public String getGroqApiKey() {
        return groqApiKey;
    }

    public void setGroqApiKey(String groqApiKey) {
        this.groqApiKey = groqApiKey;
    }

    public String getGeminiApiKey() {
        return geminiApiKey;
    }

    public void setGeminiApiKey(String geminiApiKey) {
        this.geminiApiKey = geminiApiKey;
    }

    public String getGroqModel() {
        return groqModel;
    }

    public void setGroqModel(String groqModel) {
        this.groqModel = groqModel;
    }

    public String getGeminiModel() {
        return geminiModel;
    }

    public void setGeminiModel(String geminiModel) {
        this.geminiModel = geminiModel;
    }

    public String getGroqBaseUrl() {
        return groqBaseUrl;
    }

    public void setGroqBaseUrl(String groqBaseUrl) {
        this.groqBaseUrl = groqBaseUrl;
    }

    public String getGeminiBaseUrl() {
        return geminiBaseUrl;
    }

    public void setGeminiBaseUrl(String geminiBaseUrl) {
        this.geminiBaseUrl = geminiBaseUrl;
    }

    public String getModerationOrder() {
        return moderationOrder;
    }

    public void setModerationOrder(String moderationOrder) {
        this.moderationOrder = moderationOrder;
    }

    public String getAskOrder() {
        return askOrder;
    }

    public void setAskOrder(String askOrder) {
        this.askOrder = askOrder;
    }

    public String getCommentaryOrder() {
        return commentaryOrder;
    }

    public void setCommentaryOrder(String commentaryOrder) {
        this.commentaryOrder = commentaryOrder;
    }

    public long getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(long connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public long getModerationTimeoutMs() {
        return moderationTimeoutMs;
    }

    public void setModerationTimeoutMs(long moderationTimeoutMs) {
        this.moderationTimeoutMs = moderationTimeoutMs;
    }

    public int getCircuitFailureThreshold() {
        return circuitFailureThreshold;
    }

    public void setCircuitFailureThreshold(int circuitFailureThreshold) {
        this.circuitFailureThreshold = circuitFailureThreshold;
    }

    public long getCircuitOpenMs() {
        return circuitOpenMs;
    }

    public void setCircuitOpenMs(long circuitOpenMs) {
        this.circuitOpenMs = circuitOpenMs;
    }
}
