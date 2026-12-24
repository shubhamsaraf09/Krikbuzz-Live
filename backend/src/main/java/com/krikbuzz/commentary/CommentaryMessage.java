package com.krikbuzz.commentary;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * WebSocket shape of a commentary line: {"type":"commentary","seq":N,"text":"..."}.
 * Control message: it bypasses ball replay and dedupe.
 */
@JsonPropertyOrder({"type", "seq", "text"})
public record CommentaryMessage(String type, int seq, String text) {

    public static final String TYPE_COMMENTARY = "commentary";

    public static CommentaryMessage of(int seq, String text) {
        return new CommentaryMessage(TYPE_COMMENTARY, seq, text);
    }
}
