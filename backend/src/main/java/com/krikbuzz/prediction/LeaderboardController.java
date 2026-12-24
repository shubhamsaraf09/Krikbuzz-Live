package com.krikbuzz.prediction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches/{id}")
public class LeaderboardController {

    private final LeaderboardService leaderboardService;

    public LeaderboardController(LeaderboardService leaderboardService) {
        this.leaderboardService = leaderboardService;
    }

    @GetMapping("/leaderboard")
    public Map<String, Object> leaderboard(@PathVariable String id) {
        List<LeaderboardEntry> entries = leaderboardService.leaderboard(id);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("leaderboard", entries);
        return body;
    }
}
