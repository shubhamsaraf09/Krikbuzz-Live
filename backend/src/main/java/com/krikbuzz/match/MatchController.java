package com.krikbuzz.match;

import com.krikbuzz.feed.BallView;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

    private final MatchService matchService;

    public MatchController(MatchService matchService) {
        this.matchService = matchService;
    }

    @GetMapping
    public List<MatchView> listMatches() {
        return matchService.listMatches();
    }

    @GetMapping("/{id}/balls")
    public Map<String, Object> balls(
            @PathVariable String id,
            @RequestParam(name = "since", defaultValue = "0") int since) {
        List<BallView> balls = matchService.getBallsSince(id, since);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("balls", balls);
        return body;
    }

    @GetMapping("/{id}/scoreboard")
    public MatchView scoreboard(@PathVariable String id) {
        return matchService.getMatchView(id);
    }
}
