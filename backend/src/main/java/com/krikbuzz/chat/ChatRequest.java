package com.krikbuzz.chat;

/** Body of POST /api/matches/{id}/chat. Null text gives 400. */
public record ChatRequest(String text) {
}
