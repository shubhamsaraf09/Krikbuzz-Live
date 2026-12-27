package com.krikbuzz.prediction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = "app.simulator.enabled=false")
@AutoConfigureMockMvc
class PredictionApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    MatchRepository matches;

    @Autowired
    BallRepository balls;

    private String newMatch() {
        String id = "pred-" + UUID.randomUUID();
        matches.save(new Match(id, "Prediction Test", "live"));
        return id;
    }

    private String signup(String name) throws Exception {
        String email = name.toLowerCase().replace(" ", "-") + "-" + UUID.randomUUID()
                + "@test.local";
        MvcResult result = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123!","name":"%s"}
                                """.formatted(email, name)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return json.get("token").asText();
    }

    private static Ball ball(
            String matchId, int seq, int innings, int over, int ballInOver,
            int runs, ExtraType extraType, int extraRuns, boolean wicket, boolean legal) {
        return new Ball(matchId, seq, innings, over, ballInOver, "A. Batter", "B. Bowler",
                runs, extraType, extraRuns, wicket, wicket ? "bowled" : null, legal);
    }

    private MvcResult postPrediction(
            String matchId, String token, int innings, int over, String bucket) throws Exception {
        var request = post("/api/matches/{id}/predictions", matchId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"innings":%d,"over":%d,"bucket":"%s"}
                        """.formatted(innings, over, bucket));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mockMvc.perform(request).andReturn();
    }

    @Test
    void predictionRequiresBearerToken() throws Exception {
        String id = newMatch();
        mockMvc.perform(post("/api/matches/{id}/predictions", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"0-5\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void badBucketReturns400() throws Exception {
        String id = newMatch();
        String token = signup("Bad Bucket");
        postPredictionExpect(id, token, 1, 0, "12+", 400);
        postPredictionExpect(id, token, 1, 0, "6-10 ", 400);
        postPredictionExpect(id, token, 1, 0, "", 400);
        postPredictionExpect(id, token, 1, 0, "0-5", 201);
    }

    @Test
    void happyPathReturns201WithNullPoints() throws Exception {
        String id = newMatch();
        String token = signup("Happy Fan");
        mockMvc.perform(post("/api/matches/{id}/predictions", id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"6-10\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.matchId").value(id))
                .andExpect(jsonPath("$.innings").value(1))
                .andExpect(jsonPath("$.over").value(0))
                .andExpect(jsonPath("$.bucket").value("6-10"))
                .andExpect(jsonPath("$.points").value(nullValue()));

        mockMvc.perform(get("/api/matches/{id}/predictions/open", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.innings").value(1))
                .andExpect(jsonPath("$.over").value(0))
                .andExpect(jsonPath("$.open").value(true));

        mockMvc.perform(get("/api/matches/{id}/predictions/mine", id))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/matches/{id}/predictions/mine", id)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.predictions.length()").value(1))
                .andExpect(jsonPath("$.predictions[0].over").value(0))
                .andExpect(jsonPath("$.predictions[0].points").value(nullValue()));
    }

    @Test
    void duplicatePredictionReturns409() throws Exception {
        String id = newMatch();
        String token = signup("Dup Fan");
        postPredictionExpect(id, token, 1, 0, "0-5", 201);
        mockMvc.perform(post("/api/matches/{id}/predictions", id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"11+\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("already predicted"));
    }

    @Test
    void concurrentDuplicateRequestsGiveExactlyOne201() throws Exception {
        String id = newMatch();
        String token = signup("Race Fan");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                Callable<Integer> task = () -> {
                    start.await(5, TimeUnit.SECONDS);
                    return postPrediction(id, token, 1, 0, "6-10")
                            .getResponse().getStatus();
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(10, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void overIsLockedAfterItsFirstDelivery() throws Exception {
        String id = newMatch();
        String first = signup("First Fan");
        String second = signup("Second Fan");
        postPredictionExpect(id, first, 1, 0, "0-5", 201);

        // A wide is the first delivery: it starts the over.
        balls.save(ball(id, 1, 1, 0, 1, 0, ExtraType.WIDE, 1, false, false));

        mockMvc.perform(post("/api/matches/{id}/predictions", id)
                        .header("Authorization", "Bearer " + second)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"0-5\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("over is locked"));

        // The next over is now open.
        mockMvc.perform(get("/api/matches/{id}/predictions/open", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.innings").value(1))
                .andExpect(jsonPath("$.over").value(1))
                .andExpect(jsonPath("$.open").value(true));
        postPredictionExpect(id, second, 1, 1, "11+", 201);
    }

    @Test
    void startedOrCompletedOversReturn409AndInvalidInputReturns400() throws Exception {
        String id = newMatch();
        String token = signup("Range Fan");
        // Over 0 complete, over 1 has started. Open over is 2.
        for (int i = 1; i <= 6; i++) {
            balls.save(ball(id, i, 1, 0, i, 0, ExtraType.NONE, 0, false, true));
        }
        balls.save(ball(id, 7, 1, 1, 1, 0, ExtraType.NONE, 0, false, true));

        mockMvc.perform(post("/api/matches/{id}/predictions", id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":1,\"bucket\":\"0-5\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("over is locked"));

        postPredictionExpect(id, token, 1, 0, "0-5", 409); // completed over
        postPredictionExpect(id, token, 1, 1, "0-5", 409); // started over
        postPredictionExpect(id, token, 1, 2, "0-5", 201); // next over
        postPredictionExpect(id, token, 1, 10, "6-10", 201); // later unstarted over
        postPredictionExpect(id, token, 1, 19, "11+", 201); // last possible over
        postPredictionExpect(id, token, 1, 20, "0-5", 400); // over > 19
        postPredictionExpect(id, token, 2, 0, "0-5", 400); // later innings
    }

    @Test
    void anyUnstartedOverInCurrentInningsIsAllowed() throws Exception {
        String id = newMatch();
        String token = signup("Ahead Fan");
        // No balls yet: every over 0..19 of innings 1 has not started.
        postPredictionExpect(id, token, 1, 0, "0-5", 201);
        postPredictionExpect(id, token, 1, 5, "6-10", 201);
        postPredictionExpect(id, token, 1, 19, "11+", 201);
        postPredictionExpect(id, token, 1, 20, "0-5", 400);
        postPredictionExpect(id, token, 2, 0, "0-5", 400);

        // Duplicate on a future over is still 409 from the unique constraint.
        mockMvc.perform(post("/api/matches/{id}/predictions", id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":5,\"bucket\":\"0-5\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("already predicted"));

        // Once over 0 starts, over 0 is locked but 1..19 stay open.
        balls.save(ball(id, 1, 1, 0, 1, 0, ExtraType.NONE, 0, false, true));
        mockMvc.perform(post("/api/matches/{id}/predictions", id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"0-5\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("over is locked"));
        postPredictionExpect(id, token, 1, 1, "0-5", 201);
        postPredictionExpect(id, token, 1, 12, "11+", 201);

        // /predictions/open still returns the next over.
        mockMvc.perform(get("/api/matches/{id}/predictions/open", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.innings").value(1))
                .andExpect(jsonPath("$.over").value(1))
                .andExpect(jsonPath("$.open").value(true));
    }

    @Test
    void openOverMovesToNextInningsAfterTenWickets() throws Exception {
        String id = newMatch();
        int seq = 1;
        for (int i = 1; i <= 6; i++) {
            balls.save(ball(id, seq++, 1, 0, i, 0, ExtraType.NONE, 0, true, true));
        }
        for (int i = 1; i <= 4; i++) {
            balls.save(ball(id, seq++, 1, 1, i, 0, ExtraType.NONE, 0, true, true));
        }
        mockMvc.perform(get("/api/matches/{id}/predictions/open", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.innings").value(2))
                .andExpect(jsonPath("$.over").value(0))
                .andExpect(jsonPath("$.open").value(true));

        String token = signup("Next Innings Fan");
        postPredictionExpect(id, token, 2, 0, "6-10", 201);
        postPredictionExpect(id, token, 2, 7, "11+", 201); // any unstarted over
        // A finished over in an earlier innings is also locked.
        postPredictionExpect(id, token, 1, 1, "6-10", 409);
        postPredictionExpect(id, token, 1, 0, "6-10", 409);
        postPredictionExpect(id, token, 1, 5, "6-10", 409);
    }

    @Test
    void unknownMatchReturns404() throws Exception {
        String token = signup("Lost Fan");
        postPredictionExpect("no-such-match", token, 1, 0, "0-5", 404);
        mockMvc.perform(get("/api/matches/no-such-match/predictions/open"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/matches/no-such-match/predictions/mine")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    private void postPredictionExpect(
            String matchId, String token, int innings, int over, String bucket, int expected)
            throws Exception {
        MvcResult result = postPrediction(matchId, token, innings, over, bucket);
        assertThat(result.getResponse().getStatus())
                .as("status for over %d bucket %s", over, bucket)
                .isEqualTo(expected);
    }
}
