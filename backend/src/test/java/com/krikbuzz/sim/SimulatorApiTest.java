package com.krikbuzz.sim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.feed.ExtraType;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class SimulatorApiTest {

    // Must match src/test/resources/application.yml
    private static final String ADMIN_EMAIL = "admin@krikbuzz.test";
    private static final String ADMIN_PASSWORD = "AdminPass123!";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    MatchRepository matchRepository;

    @Autowired
    BallRepository ballRepository;

    @Autowired
    RetentionService retentionService;

    private String freshMatchId(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    private String adminToken() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(ADMIN_EMAIL, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private void startSimulator(String matchId) throws Exception {
        mockMvc.perform(post("/api/matches/{id}/simulate", matchId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.started").value(true))
                .andExpect(jsonPath("$.matchId").value(matchId));
    }

    private void awaitMaxSeq(String matchId, int minSeq) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (ballRepository.findMaxSeq(matchId) >= minSeq) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError(
                "Match " + matchId + " did not reach seq " + minSeq + " in time");
    }

    @Test
    void demoMatchStartsOnBootWithoutAdminAction() throws Exception {
        awaitMaxSeq("demo", 1);

        mockMvc.perform(get("/api/matches/demo/balls").param("since", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls[0].type").value("ball"))
                .andExpect(jsonPath("$.balls[0].matchId").value("demo"))
                .andExpect(jsonPath("$.balls[0].seq").value(1));
    }

    @Test
    void simulateReturns401WithoutTokenAnd403ForFan() throws Exception {
        mockMvc.perform(post("/api/matches/demo/simulate"))
                .andExpect(status().isUnauthorized());

        String email = "fan-" + UUID.randomUUID() + "@test.local";
        MvcResult signup = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123!","name":"Fan"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn();
        String fanToken = objectMapper.readTree(signup.getResponse().getContentAsString())
                .get("token").asText();

        mockMvc.perform(post("/api/matches/demo/simulate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fanToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminSimulateStartsAnExtraMatch() throws Exception {
        String id = freshMatchId("sim");
        startSimulator(id);
        awaitMaxSeq(id, 3);

        mockMvc.perform(get("/api/matches/{id}/scoreboard", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.scoreboard.innings").value(1));

        mockMvc.perform(get("/api/matches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(id)));
    }

    @Test
    void seqStrictlyIncreasesWithoutGaps() throws Exception {
        String id = freshMatchId("seq");
        startSimulator(id);
        awaitMaxSeq(id, 15);

        MvcResult result = mockMvc.perform(get("/api/matches/{id}/balls", id).param("since", "0"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode balls = objectMapper.readTree(result.getResponse().getContentAsString()).get("balls");
        int size = balls.size();
        assertThat(size).isGreaterThanOrEqualTo(15);
        for (int i = 0; i < size; i++) {
            assertThat(balls.get(i).get("seq").asInt()).isEqualTo(i + 1);
            assertThat(balls.get(i).get("type").asText()).isEqualTo("ball");
        }

        // The since filter works on the live feed too.
        int lastSeq = size;
        mockMvc.perform(get("/api/matches/{id}/balls", id)
                        .param("since", String.valueOf(lastSeq - 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls[0].seq").value(lastSeq - 1));
    }

    @Test
    void simulateIsSafeToCallTwiceAndNeverResetsOrDuplicatesSeq() throws Exception {
        String id = freshMatchId("twice");
        startSimulator(id);
        awaitMaxSeq(id, 3);
        startSimulator(id);
        startSimulator(id);
        awaitMaxSeq(id, 12);

        MvcResult result = mockMvc.perform(get("/api/matches/{id}/balls", id).param("since", "0"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode balls = objectMapper.readTree(result.getResponse().getContentAsString()).get("balls");
        int previous = 0;
        for (JsonNode ball : balls) {
            int seq = ball.get("seq").asInt();
            assertThat(seq).isEqualTo(previous + 1); // starts at 1, no gaps, no duplicates
            previous = seq;
        }
        assertThat(previous).isGreaterThanOrEqualTo(12);
    }

    @Test
    void simulatorResumesFromLastStoredBall() throws Exception {
        String id = freshMatchId("resume");
        matchRepository.save(new Match(id, "Resume Match", "live"));
        // Six legal balls and one wide: the wide does not advance the over.
        ballRepository.save(ball(id, 1, 1, 0, 1, 1, ExtraType.NONE, 0, false, true));
        ballRepository.save(ball(id, 2, 1, 0, 2, 0, ExtraType.WIDE, 1, false, false));
        ballRepository.save(ball(id, 3, 1, 0, 2, 0, ExtraType.NONE, 0, false, true));
        ballRepository.save(ball(id, 4, 1, 0, 3, 4, ExtraType.NONE, 0, false, true));
        ballRepository.save(ball(id, 5, 1, 0, 4, 0, ExtraType.NONE, 0, false, true));
        ballRepository.save(ball(id, 6, 1, 0, 5, 1, ExtraType.NONE, 0, false, true));
        ballRepository.save(ball(id, 7, 1, 0, 6, 0, ExtraType.NONE, 0, false, true));

        startSimulator(id);
        awaitMaxSeq(id, 8);

        mockMvc.perform(get("/api/matches/{id}/balls", id).param("since", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls[0].seq").value(8))
                .andExpect(jsonPath("$.balls[0].innings").value(1))
                .andExpect(jsonPath("$.balls[0].over").value(1))
                .andExpect(jsonPath("$.balls[0].ballInOver").value(1));
    }

    @Test
    void simulatorStartsNextInningsWhenLastInningsEnded() throws Exception {
        String id = freshMatchId("rollover");
        matchRepository.save(new Match(id, "Rollover Match", "live"));
        // Ten wickets in innings 1: the next ball must start innings 2.
        for (int i = 1; i <= 10; i++) {
            int over = (i - 1) / 6;
            int ballInOver = (i - 1) % 6 + 1;
            ballRepository.save(new Ball(id, i, 1, over, ballInOver, "A. Batter", "B. Bowler",
                    0, ExtraType.NONE, 0, true, "bowled", true));
        }

        startSimulator(id);
        awaitMaxSeq(id, 11);

        mockMvc.perform(get("/api/matches/{id}/balls", id).param("since", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls[0].seq").value(11))
                .andExpect(jsonPath("$.balls[0].innings").value(2))
                .andExpect(jsonPath("$.balls[0].over").value(0))
                .andExpect(jsonPath("$.balls[0].ballInOver").value(1));
    }

    @Test
    void simulatorContinuesMaxSeqAfterRetentionDeletesOldInnings() throws Exception {
        String id = freshMatchId("retain");
        matchRepository.save(new Match(id, "Retention Sim", "live"));
        // Four innings with 2 balls each: seq 1..8. Retention keeps innings 2, 3, 4.
        int seq = 0;
        for (int innings = 1; innings <= 4; innings++) {
            for (int b = 1; b <= 2; b++) {
                seq++;
                ballRepository.save(ball(id, seq, innings, 0, b, 0,
                        ExtraType.NONE, 0, false, true));
            }
        }

        retentionService.prune();
        assertThat(ballRepository.findMaxSeq(id)).isEqualTo(8);

        startSimulator(id);
        awaitMaxSeq(id, 9);

        // The next ball must be seq 9, not 3 or 1: seq never resets after deletion.
        mockMvc.perform(get("/api/matches/{id}/balls", id).param("since", "8"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls[0].seq").value(9))
                .andExpect(jsonPath("$.balls[0].innings").value(4));
    }

    private static Ball ball(
            String matchId, int seq, int innings, int over, int ballInOver, int runs,
            ExtraType extraType, int extraRuns, boolean wicket, boolean legalBall) {
        return new Ball(matchId, seq, innings, over, ballInOver, "A. Batter", "B. Bowler", runs,
                extraType, extraRuns, wicket, wicket ? "bowled" : null, legalBall);
    }
}
