package com.krikbuzz.ask;

/** Request body for POST /api/matches/:id/ask. */
public record AskRequest(String question) {
}
