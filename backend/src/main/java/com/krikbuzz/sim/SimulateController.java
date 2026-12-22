package com.krikbuzz.sim;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SimulateController {

    private final SimulatorService simulatorService;

    public SimulateController(SimulatorService simulatorService) {
        this.simulatorService = simulatorService;
    }

    /** Admin only (enforced in SecurityConfig): starts or resets the simulator for a match. */
    @PostMapping("/api/matches/{id}/simulate")
    public Map<String, Object> simulate(@PathVariable String id) {
        simulatorService.startOrReset(id);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("started", true);
        body.put("matchId", id);
        return body;
    }
}
