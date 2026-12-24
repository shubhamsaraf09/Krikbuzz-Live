package com.krikbuzz.prediction;

import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.web.ApiException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leaderboard from scored predictions only.
 * Order: points desc, correct (exact bucket hits) desc, name asc, then userId.
 */
@Service
public class LeaderboardService {

    public static final int MAX_ENTRIES = 50;
    public static final int WS_TOP = 10;

    private static final Comparator<LeaderboardRow> ORDER =
            Comparator.comparing(LeaderboardRow::points, Comparator.reverseOrder())
                    .thenComparing(LeaderboardRow::correct, Comparator.reverseOrder())
                    .thenComparing(LeaderboardRow::name,
                            Comparator.nullsLast(String::compareTo))
                    .thenComparing(LeaderboardRow::userId);

    private final PredictionRepository predictions;
    private final MatchRepository matches;

    public LeaderboardService(
            PredictionRepository predictions, MatchRepository matches) {
        this.predictions = predictions;
        this.matches = matches;
    }

    @Transactional(readOnly = true)
    public List<LeaderboardEntry> leaderboard(String matchId) {
        return leaderboard(matchId, MAX_ENTRIES);
    }

    @Transactional(readOnly = true)
    public List<LeaderboardEntry> leaderboard(String matchId, int limit) {
        if (!matches.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Match not found");
        }
        List<LeaderboardRow> rows = new ArrayList<>(predictions.findLeaderboardRows(matchId));
        rows.sort(ORDER);
        int count = Math.min(Math.max(limit, 0), rows.size());
        List<LeaderboardEntry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            LeaderboardRow row = rows.get(i);
            entries.add(new LeaderboardEntry(
                    i + 1,
                    row.userId(),
                    row.name(),
                    row.points() == null ? 0L : row.points(),
                    row.predictions() == null ? 0L : row.predictions(),
                    row.correct() == null ? 0L : row.correct()));
        }
        return entries;
    }
}
