package com.krikbuzz.ask;

import java.util.LinkedHashMap;
import java.util.Map;

/** Deterministic facts for one intent: scope, labelled values and a template sentence. */
public record AskFacts(
        String scope,
        Map<String, Object> facts,
        String template,
        boolean empty) {

    /** JSON-ready object passed to the LLM: only scope and labels/values. */
    public Map<String, Object> promptFacts() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("scope", scope);
        root.put("facts", facts);
        return root;
    }
}
