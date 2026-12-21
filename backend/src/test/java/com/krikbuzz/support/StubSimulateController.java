package com.krikbuzz.support;

import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only stand-in for POST /api/matches/{id}/simulate.
 *
 * Phase 1 has no simulator yet, but the role guard must be tested. This file lives
 * in src/test and is picked up only by tests. Delete it in Phase 2 when the real
 * simulator endpoint is added.
 */
@RestController
public class StubSimulateController {

    @PostMapping("/api/matches/{id}/simulate")
    public Map<String, Object> simulate(@PathVariable String id) {
        return Map.of("started", true, "matchId", id);
    }
}
