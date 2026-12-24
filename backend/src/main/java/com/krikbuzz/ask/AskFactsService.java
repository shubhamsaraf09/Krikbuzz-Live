package com.krikbuzz.ask;

import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.feed.ExtraType;
import com.krikbuzz.prediction.LeaderboardEntry;
import com.krikbuzz.prediction.LeaderboardService;
import com.krikbuzz.scoreboard.InningsScore;
import com.krikbuzz.scoreboard.ScoreboardService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fact layer for Ask. Every intent is a plain method that reads the stored
 * balls with Java/SQL and returns labelled facts plus the scope. No LLM is used
 * here and no number is invented.
 */
@Service
public class AskFactsService {

    static final String NO_DELIVERIES_TEMPLATE =
            "There are no deliveries recorded yet for this match.";
    static final String ALL_SCOPE = "the innings still stored";
    static final int RECENT_LIMIT = 6;

    private final BallRepository ballRepository;
    private final LeaderboardService leaderboardService;

    public AskFactsService(BallRepository ballRepository, LeaderboardService leaderboardService) {
        this.ballRepository = ballRepository;
        this.leaderboardService = leaderboardService;
    }

    @Transactional(readOnly = true)
    public AskFacts factsFor(String matchId, AskIntent intent, String playerName) {
        return switch (intent) {
            case TOP_SCORER -> topScorer(matchId);
            case TOP_BOWLER_BY_WICKETS -> topBowlerByWickets(matchId);
            case CURRENT_SCORE -> currentScore(matchId);
            case WICKETS -> wickets(matchId);
            case RUN_RATE -> runRate(matchId);
            case OVERS -> overs(matchId);
            case LAST_BALL -> lastBall(matchId);
            case RECENT_BALLS -> recentBalls(matchId);
            case FOURS_AND_SIXES -> foursAndSixes(matchId);
            case EXTRAS -> extras(matchId);
            case BATTER_RUNS -> batterRuns(matchId, playerName);
            case BOWLER_WICKETS -> bowlerWickets(matchId, playerName);
            case PREDICTION_LEADER -> predictionLeader(matchId);
        };
    }

    @Transactional(readOnly = true)
    public AskFacts topScorer(String matchId) {
        List<Ball> balls = storedBalls(matchId);
        if (balls.isEmpty()) {
            return noDeliveries();
        }
        Map<String, Integer> runs = new LinkedHashMap<>();
        for (Ball ball : balls) {
            runs.merge(ball.getBatter(), ball.getRuns(), Integer::sum);
        }
        int max = runs.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        List<String> leaders = runs.entrySet().stream()
                .filter(entry -> entry.getValue() == max)
                .map(Map.Entry::getKey)
                .sorted(Comparator.naturalOrder())
                .toList();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Players", leaders);
        facts.put("Runs", max);
        String names = joinNames(leaders);
        String template = leaders.size() == 1
                ? "In " + ALL_SCOPE + ", " + names + " is the top scorer with " + max + " runs."
                : "In " + ALL_SCOPE + ", " + names + " are tied as top scorer with " + max
                        + " runs each.";
        return new AskFacts(ALL_SCOPE, facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts topBowlerByWickets(String matchId) {
        List<Ball> balls = storedBalls(matchId);
        if (balls.isEmpty()) {
            return noDeliveries();
        }
        Map<String, Integer> wickets = new LinkedHashMap<>();
        for (Ball ball : balls) {
            if (ball.isWicket()) {
                wickets.merge(ball.getBowler(), 1, Integer::sum);
            }
        }
        if (wickets.isEmpty()) {
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("Message", "no wickets recorded");
            return new AskFacts(ALL_SCOPE, facts,
                    "No wickets have been recorded in " + ALL_SCOPE + ".", false);
        }
        int max = wickets.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        List<String> leaders = wickets.entrySet().stream()
                .filter(entry -> entry.getValue() == max)
                .map(Map.Entry::getKey)
                .sorted(Comparator.naturalOrder())
                .toList();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Players", leaders);
        facts.put("Wickets", max);
        String names = joinNames(leaders);
        String wicketWord = max == 1 ? " wicket" : " wickets";
        String template = leaders.size() == 1
                ? "In " + ALL_SCOPE + ", " + names + " is the top bowler with " + max
                        + wicketWord + "."
                : "In " + ALL_SCOPE + ", " + names + " are tied as top bowler with " + max
                        + wicketWord + " each.";
        return new AskFacts(ALL_SCOPE, facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts currentScore(String matchId) {
        InningsContext ctx = currentInnings(matchId);
        if (ctx == null) {
            return noDeliveries();
        }
        InningsScore score = ScoreboardService.score(ctx.innings(), ctx.balls());
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Innings", score.innings());
        facts.put("Runs", score.runs());
        facts.put("Wickets", score.wickets());
        facts.put("Overs", score.overs());
        facts.put("Run rate", score.runRate());
        String template = "In " + ctx.scope() + ", the score is " + score.runs() + "/"
                + score.wickets() + " after " + score.overs() + " overs.";
        return new AskFacts(ctx.scope(), facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts wickets(String matchId) {
        InningsContext ctx = currentInnings(matchId);
        if (ctx == null) {
            return noDeliveries();
        }
        InningsScore score = ScoreboardService.score(ctx.innings(), ctx.balls());
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Innings", score.innings());
        facts.put("Wickets", score.wickets());
        String template = score.wickets() == 1
                ? "In " + ctx.scope() + ", 1 wicket has fallen."
                : "In " + ctx.scope() + ", " + score.wickets() + " wickets have fallen.";
        return new AskFacts(ctx.scope(), facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts runRate(String matchId) {
        InningsContext ctx = currentInnings(matchId);
        if (ctx == null) {
            return noDeliveries();
        }
        InningsScore score = ScoreboardService.score(ctx.innings(), ctx.balls());
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Innings", score.innings());
        facts.put("Run rate", score.runRate());
        String template = "In " + ctx.scope() + ", the run rate is " + score.runRate() + ".";
        return new AskFacts(ctx.scope(), facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts overs(String matchId) {
        InningsContext ctx = currentInnings(matchId);
        if (ctx == null) {
            return noDeliveries();
        }
        InningsScore score = ScoreboardService.score(ctx.innings(), ctx.balls());
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Innings", score.innings());
        facts.put("Overs", score.overs());
        facts.put("Legal balls", score.legalBalls());
        String template = "In " + ctx.scope() + ", " + score.overs()
                + " overs have been bowled.";
        return new AskFacts(ctx.scope(), facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts lastBall(String matchId) {
        List<Ball> balls = storedBalls(matchId);
        if (balls.isEmpty()) {
            return noDeliveries();
        }
        Ball ball = balls.get(balls.size() - 1);
        String scope = currentScope(ball.getInnings());
        Map<String, Object> facts = ballFacts(ball);
        StringBuilder template = new StringBuilder("In ").append(scope).append(", ball ")
                .append(ball.getSeq()).append(": ").append(ball.getBatter())
                .append(" scored ").append(ball.getRuns()).append(" runs off ")
                .append(ball.getBowler());
        appendExtras(template, ball);
        if (ball.isWicket()) {
            template.append(", wicket");
            if (ball.getWicketKind() != null && !ball.getWicketKind().isBlank()) {
                template.append(" (").append(ball.getWicketKind()).append(")");
            }
        }
        template.append(".");
        return new AskFacts(scope, facts, template.toString(), false);
    }

    @Transactional(readOnly = true)
    public AskFacts recentBalls(String matchId) {
        InningsContext ctx = currentInnings(matchId);
        if (ctx == null) {
            return noDeliveries();
        }
        List<Ball> balls = ctx.balls();
        int from = Math.max(0, balls.size() - RECENT_LIMIT);
        List<Ball> recent = balls.subList(from, balls.size());
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> parts = new ArrayList<>();
        for (Ball ball : recent) {
            rows.add(ballFacts(ball));
            String part = "ball " + ball.getSeq() + " to " + ball.getBatter()
                    + " off " + ball.getBowler() + ": " + ball.getRuns() + " runs";
            if (ball.getExtraType() != null && ball.getExtraType() != ExtraType.NONE) {
                part += " plus " + ball.getExtraRuns() + " " + ball.getExtraType().value();
            }
            if (ball.isWicket()) {
                part += ", wicket";
            }
            parts.add(part);
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Innings", ctx.innings());
        facts.put("Balls", rows);
        String template = "In " + ctx.scope() + ", the last " + recent.size()
                + " balls: " + String.join("; ", parts) + ".";
        return new AskFacts(ctx.scope(), facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts foursAndSixes(String matchId) {
        List<Ball> balls = storedBalls(matchId);
        if (balls.isEmpty()) {
            return noDeliveries();
        }
        int fours = 0;
        int sixes = 0;
        for (Ball ball : balls) {
            if (ball.getRuns() == 4) {
                fours++;
            } else if (ball.getRuns() == 6) {
                sixes++;
            }
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Fours", fours);
        facts.put("Sixes", sixes);
        String template = "In " + ALL_SCOPE + ", there have been " + fours
                + " fours and " + sixes + " sixes.";
        return new AskFacts(ALL_SCOPE, facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts extras(String matchId) {
        List<Ball> balls = storedBalls(matchId);
        if (balls.isEmpty()) {
            return noDeliveries();
        }
        int total = 0;
        int wides = 0;
        int noballs = 0;
        int byes = 0;
        int legbyes = 0;
        for (Ball ball : balls) {
            int extra = ball.getExtraRuns();
            total += extra;
            ExtraType type = ball.getExtraType();
            if (type == ExtraType.WIDE) {
                wides += extra;
            } else if (type == ExtraType.NOBALL) {
                noballs += extra;
            } else if (type == ExtraType.BYE) {
                byes += extra;
            } else if (type == ExtraType.LEGBYE) {
                legbyes += extra;
            }
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Extras", total);
        facts.put("Wides", wides);
        facts.put("No-balls", noballs);
        facts.put("Byes", byes);
        facts.put("Leg-byes", legbyes);
        String template = "In " + ALL_SCOPE + ", there are " + total + " extras.";
        return new AskFacts(ALL_SCOPE, facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts batterRuns(String matchId, String playerName) {
        List<Ball> balls = storedBalls(matchId);
        if (balls.isEmpty()) {
            return noDeliveries();
        }
        String resolved = resolveName(playerName,
                balls.stream().map(Ball::getBatter).distinct().toList());
        if (resolved == null) {
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("Message", "no runs recorded for that batter");
            return new AskFacts(ALL_SCOPE, facts,
                    "No runs are recorded for that batter in " + ALL_SCOPE + ".", false);
        }
        int runs = 0;
        int count = 0;
        for (Ball ball : balls) {
            if (resolved.equals(ball.getBatter())) {
                // Bat runs only, not extras.
                runs += ball.getRuns();
                count++;
            }
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Batter", resolved);
        facts.put("Runs", runs);
        facts.put("Balls", count);
        String template = "In " + ALL_SCOPE + ", " + resolved + " has " + runs + " runs.";
        return new AskFacts(ALL_SCOPE, facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts bowlerWickets(String matchId, String playerName) {
        List<Ball> balls = storedBalls(matchId);
        if (balls.isEmpty()) {
            return noDeliveries();
        }
        String resolved = resolveName(playerName,
                balls.stream().map(Ball::getBowler).distinct().toList());
        if (resolved == null) {
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("Message", "no wickets recorded for that bowler");
            return new AskFacts(ALL_SCOPE, facts,
                    "No wickets are recorded for that bowler in " + ALL_SCOPE + ".", false);
        }
        int wickets = 0;
        for (Ball ball : balls) {
            if (resolved.equals(ball.getBowler()) && ball.isWicket()) {
                wickets++;
            }
        }
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Bowler", resolved);
        facts.put("Wickets", wickets);
        String template = "In " + ALL_SCOPE + ", " + resolved + " has taken " + wickets
                + (wickets == 1 ? " wicket." : " wickets.");
        return new AskFacts(ALL_SCOPE, facts, template, false);
    }

    @Transactional(readOnly = true)
    public AskFacts predictionLeader(String matchId) {
        List<Ball> balls = storedBalls(matchId);
        if (balls.isEmpty()) {
            return noDeliveries();
        }
        List<LeaderboardEntry> entries = leaderboardService.leaderboard(matchId, 10);
        if (entries.isEmpty()) {
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("Message", "no scored predictions yet");
            return new AskFacts(ALL_SCOPE, facts,
                    "In " + ALL_SCOPE + ", no scored predictions are recorded yet.", false);
        }
        LeaderboardEntry top = entries.get(0);
        List<String> leaders = entries.stream()
                .filter(entry -> entry.points() == top.points() && entry.correct() == top.correct())
                .map(LeaderboardEntry::name)
                .sorted(Comparator.naturalOrder())
                .toList();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Leaders", leaders);
        facts.put("Points", top.points());
        facts.put("Correct predictions", top.correct());
        String names = joinNames(leaders);
        String verb = leaders.size() == 1 ? "leads" : "lead";
        String template = "In " + ALL_SCOPE + ", " + names + " " + verb
                + " the prediction leaderboard with " + top.points() + " points.";
        return new AskFacts(ALL_SCOPE, facts, template, false);
    }

    private List<Ball> storedBalls(String matchId) {
        return ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, 0);
    }

    private InningsContext currentInnings(String matchId) {
        Optional<Ball> last = ballRepository.findTopByMatchIdOrderBySeqDesc(matchId);
        if (last.isEmpty()) {
            return null;
        }
        int innings = last.get().getInnings();
        List<Ball> balls =
                ballRepository.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings);
        return new InningsContext(innings, balls);
    }

    private static String currentScope(int innings) {
        return "current innings " + innings;
    }

    private static AskFacts noDeliveries() {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Message", "no deliveries recorded yet");
        return new AskFacts(ALL_SCOPE, facts, NO_DELIVERIES_TEMPLATE, true);
    }

    private static Map<String, Object> ballFacts(Ball ball) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("Seq", ball.getSeq());
        facts.put("Innings", ball.getInnings());
        facts.put("Over", ball.getOverNumber());
        facts.put("Ball in over", ball.getBallInOver());
        facts.put("Batter", ball.getBatter());
        facts.put("Bowler", ball.getBowler());
        facts.put("Runs", ball.getRuns());
        facts.put("Extra type",
                ball.getExtraType() == null ? ExtraType.NONE.value() : ball.getExtraType().value());
        facts.put("Extra runs", ball.getExtraRuns());
        facts.put("Wicket", ball.isWicket());
        facts.put("Wicket kind", ball.getWicketKind());
        return facts;
    }

    private static void appendExtras(StringBuilder template, Ball ball) {
        ExtraType type = ball.getExtraType();
        if (type != null && type != ExtraType.NONE) {
            template.append(", plus ").append(ball.getExtraRuns()).append(" ")
                    .append(type.value());
        }
    }

    private static String resolveName(String query, List<String> candidates) {
        if (query == null) {
            return null;
        }
        String wanted = query.trim().replaceAll("[?.!,]+$", "").trim();
        if (wanted.isEmpty()) {
            return null;
        }
        for (String candidate : candidates) {
            if (candidate.equalsIgnoreCase(wanted)) {
                return candidate;
            }
        }
        String wantedLower = wanted.toLowerCase(Locale.ROOT);
        List<String> partial = candidates.stream()
                .filter(candidate -> {
                    String lower = candidate.toLowerCase(Locale.ROOT);
                    return lower.contains(wantedLower) || wantedLower.contains(lower)
                            || lastToken(lower).equals(lastToken(wantedLower));
                })
                .toList();
        return partial.size() == 1 ? partial.get(0) : null;
    }

    private static String lastToken(String value) {
        String[] parts = value.split("\\s+");
        return parts.length == 0 ? "" : parts[parts.length - 1];
    }

    private static String joinNames(List<String> names) {
        if (names.isEmpty()) {
            return "";
        }
        if (names.size() == 1) {
            return names.get(0);
        }
        if (names.size() == 2) {
            return names.get(0) + " and " + names.get(1);
        }
        return String.join(", ", names.subList(0, names.size() - 1))
                + " and " + names.get(names.size() - 1);
    }

    private record InningsContext(int innings, List<Ball> balls) {
        String scope() {
            return currentScope(innings);
        }
    }
}
