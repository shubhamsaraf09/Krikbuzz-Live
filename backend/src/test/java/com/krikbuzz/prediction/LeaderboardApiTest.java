package com.krikbuzz.prediction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "app.simulator.enabled=false")
@AutoConfigureMockMvc
class LeaderboardApiTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    MatchRepository matches;

    @Autowired
    PredictionRepository predictions;

    @Autowired
    UserRepository users;

    private String newMatch() {
        String id = "lb-" + UUID.randomUUID();
        matches.save(new Match(id, "Leaderboard Test", "live"));
        return id;
    }

    private User newUser(String name) {
        return users.save(new User(
                name.toLowerCase().replace(" ", "-") + "-" + UUID.randomUUID() + "@test.local",
                "not-used",
                name,
                Role.FAN));
    }

    private void scored(User user, String matchId, int over, String bucket, int points) {
        Prediction prediction = new Prediction(user.getId(), matchId, 1, over, bucket);
        prediction.setPoints(points);
        predictions.save(prediction);
    }

    @Test
    void ordersByPointsThenCorrectThenNameAndExcludesUnscored() throws Exception {
        String id = newMatch();
        User zara = newUser("Zara");   // 30 pts, 3 exact hits
        User brian = newUser("Brian"); // 30 pts, 0 exact hits
        User amy = newUser("Amy");     // 10 pts, 1 exact hit
        User zed = newUser("Zed");     // 10 pts, 1 exact hit
        User zero = newUser("Zero");   // 0 pts
        User pending = newUser("Pending");

        scored(zara, id, 0, "0-5", 10);
        scored(zara, id, 1, "0-5", 10);
        scored(zara, id, 2, "0-5", 10);

        for (int over = 0; over < 10; over++) {
            scored(brian, id, over, "0-5", 3);
        }
        scored(amy, id, 0, "6-10", 10);
        scored(zed, id, 0, "11+", 10);
        scored(zero, id, 0, "0-5", 0);
        predictions.save(new Prediction(pending.getId(), id, 1, 0, "0-5"));

        mockMvc.perform(get("/api/matches/{id}/leaderboard", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leaderboard.length()").value(5))
                .andExpect(jsonPath("$.leaderboard[0].rank").value(1))
                .andExpect(jsonPath("$.leaderboard[0].name").value("Zara"))
                .andExpect(jsonPath("$.leaderboard[0].points").value(30))
                .andExpect(jsonPath("$.leaderboard[0].predictions").value(3))
                .andExpect(jsonPath("$.leaderboard[0].correct").value(3))
                .andExpect(jsonPath("$.leaderboard[0].userId").isNumber())
                .andExpect(jsonPath("$.leaderboard[1].rank").value(2))
                .andExpect(jsonPath("$.leaderboard[1].name").value("Brian"))
                .andExpect(jsonPath("$.leaderboard[1].points").value(30))
                .andExpect(jsonPath("$.leaderboard[1].correct").value(0))
                .andExpect(jsonPath("$.leaderboard[1].predictions").value(10))
                .andExpect(jsonPath("$.leaderboard[2].name").value("Amy"))
                .andExpect(jsonPath("$.leaderboard[3].name").value("Zed"))
                .andExpect(jsonPath("$.leaderboard[4].name").value("Zero"))
                .andExpect(jsonPath("$.leaderboard[4].points").value(0));

        // Scored predictions only: "Pending" is not on the board.
        String body = mockMvc.perform(get("/api/matches/{id}/leaderboard", id))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Pending");
    }

    @Test
    void leaderboardIsCappedAt50Entries() throws Exception {
        String id = newMatch();
        List<User> created = new ArrayList<>();
        List<Prediction> batch = new ArrayList<>();
        for (int i = 1; i <= 55; i++) {
            User user = newUser("Fan " + String.format("%02d", i));
            created.add(user);
            Prediction prediction = new Prediction(user.getId(), id, 1, 0, "0-5");
            prediction.setPoints(i);
            batch.add(prediction);
        }
        predictions.saveAll(batch);

        mockMvc.perform(get("/api/matches/{id}/leaderboard", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leaderboard.length()").value(50))
                .andExpect(jsonPath("$.leaderboard[0].rank").value(1))
                .andExpect(jsonPath("$.leaderboard[0].points").value(55))
                .andExpect(jsonPath("$.leaderboard[49].rank").value(50))
                .andExpect(jsonPath("$.leaderboard[49].points").value(6));
    }

    @Test
    void unknownMatchReturns404() throws Exception {
        mockMvc.perform(get("/api/matches/no-such-match/leaderboard"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Match not found"));
    }
}
