package com.krikbuzz.feed;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class MatchApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    MatchRepository matchRepository;

    @Autowired
    BallRepository ballRepository;

    private String newMatch(String prefix) {
        String id = prefix + "-" + UUID.randomUUID();
        matchRepository.save(new Match(id, "Test Match", "live"));
        return id;
    }

    private static Ball ball(
            String matchId, int seq, int innings, int over, int ballInOver, int runs,
            ExtraType extraType, int extraRuns, boolean wicket, boolean legalBall) {
        return new Ball(matchId, seq, innings, over, ballInOver, "A. Batter", "B. Bowler", runs,
                extraType, extraRuns, wicket, wicket ? "bowled" : null, legalBall);
    }

    @Test
    void matchesListIncludesDemoWithScoreboard() throws Exception {
        mockMvc.perform(get("/api/matches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem("demo")));

        mockMvc.perform(get("/api/matches/demo/scoreboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("demo"))
                .andExpect(jsonPath("$.title").value("Demo Match"))
                .andExpect(jsonPath("$.status").value("live"))
                .andExpect(jsonPath("$.scoreboard.innings").isNumber())
                .andExpect(jsonPath("$.scoreboard.runs").isNumber())
                .andExpect(jsonPath("$.scoreboard.wickets").isNumber())
                .andExpect(jsonPath("$.scoreboard.overs").isString())
                .andExpect(jsonPath("$.scoreboard.runRate").isNumber())
                .andExpect(jsonPath("$.scoreboard.complete").isBoolean());
    }

    @Test
    void ballsSinceReturnsBallsAfterSinceWithContractFields() throws Exception {
        String id = newMatch("feed");
        ballRepository.save(ball(id, 1, 1, 0, 1, 1, ExtraType.NONE, 0, false, true));
        ballRepository.save(ball(id, 2, 1, 0, 1, 0, ExtraType.WIDE, 1, false, false));
        ballRepository.save(ball(id, 3, 1, 0, 2, 4, ExtraType.NONE, 0, false, true));
        ballRepository.save(ball(id, 4, 1, 0, 3, 0, ExtraType.NONE, 0, true, true));
        ballRepository.save(ball(id, 5, 1, 0, 4, 0, ExtraType.BYE, 1, false, true));

        // since defaults to 0: every ball, ascending.
        mockMvc.perform(get("/api/matches/{id}/balls", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls", hasSize(5)))
                .andExpect(jsonPath("$.balls[*].seq", contains(1, 2, 3, 4, 5)))
                .andExpect(jsonPath("$.balls[1].type").value("ball"))
                .andExpect(jsonPath("$.balls[1].matchId").value(id))
                .andExpect(jsonPath("$.balls[1].innings").value(1))
                .andExpect(jsonPath("$.balls[1].over").value(0))
                .andExpect(jsonPath("$.balls[1].overNumber").doesNotExist())
                .andExpect(jsonPath("$.balls[1].ballInOver").value(1))
                .andExpect(jsonPath("$.balls[1].batter").value("A. Batter"))
                .andExpect(jsonPath("$.balls[1].bowler").value("B. Bowler"))
                .andExpect(jsonPath("$.balls[1].runs").value(0))
                .andExpect(jsonPath("$.balls[1].extraType").value("wide"))
                .andExpect(jsonPath("$.balls[1].extraRuns").value(1))
                .andExpect(jsonPath("$.balls[1].wicket").value(false))
                .andExpect(jsonPath("$.balls[1].wicketKind").value(nullValue()))
                .andExpect(jsonPath("$.balls[1].legalBall").value(false))
                .andExpect(jsonPath("$.balls[3].wicket").value(true))
                .andExpect(jsonPath("$.balls[3].wicketKind").value("bowled"))
                .andExpect(jsonPath("$.balls[4].extraType").value("bye"))
                .andExpect(jsonPath("$.balls[4].legalBall").value(true));

        mockMvc.perform(get("/api/matches/{id}/balls", id).param("since", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls", hasSize(3)))
                .andExpect(jsonPath("$.balls[*].seq", contains(3, 4, 5)));

        mockMvc.perform(get("/api/matches/{id}/balls", id).param("since", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls", hasSize(0)));

        mockMvc.perform(get("/api/matches/{id}/balls", id).param("since", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls", hasSize(0)));
    }

    @Test
    void ballsSinceZeroIsCappedAtTheLatest1000Balls() throws Exception {
        String id = newMatch("cap");
        java.util.List<Ball> balls = new java.util.ArrayList<>();
        for (int seq = 1; seq <= 1005; seq++) {
            balls.add(ball(id, seq, 1, (seq - 1) / 6, (seq - 1) % 6 + 1, 0,
                    ExtraType.NONE, 0, false, true));
        }
        ballRepository.saveAll(balls);

        mockMvc.perform(get("/api/matches/{id}/balls", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls", hasSize(1000)))
                .andExpect(jsonPath("$.balls[0].seq").value(6))
                .andExpect(jsonPath("$.balls[999].seq").value(1005));

        mockMvc.perform(get("/api/matches/{id}/balls", id).param("since", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls", hasSize(1000)))
                .andExpect(jsonPath("$.balls[0].seq").value(6));
    }

    @Test
    void unknownMatchReturns404ForBallsAndScoreboard() throws Exception {
        mockMvc.perform(get("/api/matches/does-not-exist/balls"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Match not found"));

        mockMvc.perform(get("/api/matches/does-not-exist/scoreboard"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Match not found"));
    }

    @Test
    void badSinceParameterReturns400() throws Exception {
        mockMvc.perform(get("/api/matches/demo/balls").param("since", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid parameter: since"));
    }

    @Test
    void scoreboardComputesRunsWicketsOversAndRunRate() throws Exception {
        String id = newMatch("score");
        ballRepository.save(ball(id, 1, 1, 0, 1, 4, ExtraType.NONE, 0, false, true));
        ballRepository.save(ball(id, 2, 1, 0, 1, 0, ExtraType.WIDE, 1, false, false));
        ballRepository.save(ball(id, 3, 1, 0, 2, 1, ExtraType.NONE, 0, false, true));
        ballRepository.save(ball(id, 4, 1, 0, 3, 0, ExtraType.NONE, 0, true, true));
        ballRepository.save(ball(id, 5, 1, 0, 4, 0, ExtraType.BYE, 1, false, true));
        ballRepository.save(ball(id, 6, 1, 0, 5, 1, ExtraType.NONE, 0, false, true));

        mockMvc.perform(get("/api/matches/{id}/scoreboard", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.title").value("Test Match"))
                .andExpect(jsonPath("$.status").value("live"))
                .andExpect(jsonPath("$.scoreboard.innings").value(1))
                .andExpect(jsonPath("$.scoreboard.runs").value(8))
                .andExpect(jsonPath("$.scoreboard.wickets").value(1))
                .andExpect(jsonPath("$.scoreboard.legalBalls").value(5))
                .andExpect(jsonPath("$.scoreboard.overs").value("0.5"))
                .andExpect(jsonPath("$.scoreboard.runRate").value(9.6))
                .andExpect(jsonPath("$.scoreboard.complete").value(false));
    }
}
