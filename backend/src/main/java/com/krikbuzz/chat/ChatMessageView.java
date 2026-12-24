package com.krikbuzz.chat;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.LocalDateTime;

/** REST shape of one chat message: {id, matchId, userId, name, text, createdAt}. */
@JsonPropertyOrder({"id", "matchId", "userId", "name", "text", "createdAt"})
public record ChatMessageView(
        Long id,
        String matchId,
        Long userId,
        String name,
        String text,
        LocalDateTime createdAt) {
}
