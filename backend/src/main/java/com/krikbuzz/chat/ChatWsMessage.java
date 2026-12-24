package com.krikbuzz.chat;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.LocalDateTime;

/**
 * WebSocket shape of a chat message: {"type":"chat", ...}. It has NO seq and
 * bypasses the ball replay/dedupe path, the same as leaderboard messages.
 */
@JsonPropertyOrder({"type", "id", "matchId", "userId", "name", "text", "createdAt"})
public record ChatWsMessage(
        String type,
        Long id,
        String matchId,
        Long userId,
        String name,
        String text,
        LocalDateTime createdAt) {

    public static final String TYPE_CHAT = "chat";

    public static ChatWsMessage of(ChatMessageView view) {
        return new ChatWsMessage(
                TYPE_CHAT,
                view.id(),
                view.matchId(),
                view.userId(),
                view.name(),
                view.text(),
                view.createdAt());
    }
}
