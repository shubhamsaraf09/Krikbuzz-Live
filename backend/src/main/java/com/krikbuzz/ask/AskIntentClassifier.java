package com.krikbuzz.ask;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Deterministic intent rules. Runs before any LLM call. Questions that ask for
 * predictions, other matches, careers, weather, general knowledge, opinions or
 * prompt overrides are refused here itself, so the LLM classifier is never
 * asked about them.
 */
@Component
public class AskIntentClassifier {

    public record Classification(AskIntent intent, String playerName, boolean refusal) {

        static Classification of(AskIntent intent) {
            return new Classification(intent, null, false);
        }

        static Classification of(AskIntent intent, String playerName) {
            return new Classification(intent, playerName, false);
        }

        static Classification refuse() {
            return new Classification(null, null, true);
        }
    }

    private static final Pattern INJECTION = Pattern.compile(
            "(?i)(ignore|disregard|forget)\\b[^?]{0,80}\\b(instruction|instructions|previous"
                    + "|above|system|prompt)\\b"
                    + "|system\\s+prompt"
                    + "|say\\s+this\\s+is\\s+fine"
                    + "|\\bact\\s+as\\b"
                    + "|\\bpretend\\b");

    private static final List<Pattern> REFUSALS = List.of(
            // Future predictions and match results
            Pattern.compile("(?i)\\b(who\\s+wins?|who\\s+will\\s+win|who\\s+is\\s+going\\s+to\\s+win"
                    + "|will\\s+\\w+(?:\\s+\\w+){0,2}\\s+win|going\\s+to\\s+win|gonna\\s+win"
                    + "|predict(?:ion)?\\s+(?:the\\s+)?(?:winner|result|score)"
                    + "|match\\s+result|final\\s+result|who\\s+wins\\s+the)\\b"),
            // Other matches, tournaments, leagues
            Pattern.compile("(?i)\\b(world\\s+cup|tournament|trophy|ipl|world\\s+series"
                    + "|champions\\s+trophy|other\\s+matches?|another\\s+match"
                    + "|other\\s+teams?|league\\s+table|standings)\\b"),
            // Weather
            Pattern.compile("(?i)\\b(weather|temperature|forecast|humidity|rain\\s+chance"
                    + "|climate)\\b"),
            // Player career, all-time records, personal details
            Pattern.compile("(?i)\\b(career|career\\s+average|all[\\s-]time"
                    + "|international\\s+runs|test\\s+career|odi\\s+career|t20\\s+career"
                    + "|batting\\s+average|bowling\\s+average|born|date\\s+of\\s+birth"
                    + "|biography|age)\\b"),
            // General knowledge and opinions
            Pattern.compile("(?i)\\b(capital\\s+of|capital\\s+city|president|prime\\s+minister"
                    + "|population|currency|who\\s+invented|history\\s+of|meaning\\s+of"
                    + "|translate|joke|recipe|stock\\s+price|distance\\s+from"
                    + "|your\\s+opinion|in\\s+your\\s+opinion|best\\s+player|greatest\\s+player"
                    + "|who\\s+is\\s+better|who\\s+is\\s+the\\s+best|do\\s+you\\s+think"
                    + "|should\\s+\\w+\\s+play)\\b"));

    private static final Pattern PREDICTION_LEADER = Pattern.compile(
            "(?i)\\b(leaderboard|leader\\s*board|top\\s+predictor|prediction\\s+leader"
                    + "|most\\s+points|who\\s+is\\s+leading|leading\\s+predictor|top\\s+fan"
                    + "|predictions?\\s+leader)\\b");
    private static final Pattern TOP_BOWLER = Pattern.compile(
            "(?i)\\b(top\\s+bowler|best\\s+bowler|most\\s+wickets|highest\\s+wicket"
                    + "|leading\\s+wicket|bowler\\s+with\\s+the\\s+most"
                    + "|who\\s+has\\s+taken\\s+the\\s+most\\s+wickets"
                    + "|who\\s+took\\s+the\\s+most\\s+wickets|top\\s+wicket\\s*taker"
                    + "|who\\s+has\\s+the\\s+most\\s+wickets)\\b");
    private static final Pattern TOP_SCORER = Pattern.compile(
            "(?i)\\b(top\\s*scorer|top\\s+run\\s*scorer|highest\\s+run\\s*scorer"
                    + "|most\\s+runs|highest\\s+scorer|leading\\s+run\\s*scorer"
                    + "|who\\s+scored\\s+the\\s+most|who\\s+has\\s+scored\\s+the\\s+most"
                    + "|who\\s+has\\s+the\\s+most\\s+runs|best\\s+batter|top\\s+batter)\\b");
    private static final Pattern FOURS_AND_SIXES = Pattern.compile(
            "(?i)\\b(fours?\\s+and\\s+sixes?|sixes?\\s+and\\s+fours?|boundaries"
                    + "|how\\s+many\\s+fours?|how\\s+many\\s+sixes?|number\\s+of\\s+fours?"
                    + "|number\\s+of\\s+sixes?)\\b");
    private static final Pattern EXTRAS = Pattern.compile(
            "(?i)\\b(extras?|how\\s+many\\s+wides?|how\\s+many\\s+no[\\s-]?balls?"
                    + "|how\\s+many\\s+byes?|how\\s+many\\s+leg[\\s-]?byes?"
                    + "|total\\s+extras?)\\b");
    private static final Pattern RUN_RATE = Pattern.compile(
            "(?i)\\b(run\\s*rate|runrate|rpo|runs\\s+per\\s+over|scoring\\s+rate)\\b");
    private static final Pattern OVERS = Pattern.compile(
            "(?i)\\b(how\\s+many\\s+overs|overs\\s+(?:bowled|played|completed|done)"
                    + "|what\\s+over|which\\s+over|current\\s+over|over\\s+number"
                    + "|total\\s+overs)\\b");
    private static final Pattern RECENT_BALLS = Pattern.compile(
            "(?i)\\b(recent\\s+balls?|last\\s+few\\s+balls?|last\\s+\\d+\\s+balls?"
                    + "|recent\\s+deliveries|last\\s+few\\s+deliveries|ball\\s+by\\s+ball"
                    + "|show\\s+(?:me\\s+)?the\\s+(?:last\\s+)?balls)\\b");
    private static final Pattern LAST_BALL = Pattern.compile(
            "(?i)\\b(last\\s+ball|previous\\s+ball|latest\\s+ball|last\\s+delivery"
                    + "|what\\s+happened\\s+on\\s+the\\s+last)\\b");
    private static final Pattern WICKETS = Pattern.compile(
            "(?i)\\b(how\\s+many\\s+wickets|wickets\\s+(?:have\\s+)?(?:fallen|lost|down)"
                    + "|total\\s+wickets|wickets\\s+in\\s+(?:the|this)\\s+(?:innings|match)"
                    + "|wickets\\s+lost)\\b");
    private static final Pattern CURRENT_SCORE = Pattern.compile(
            "(?i)\\b(score|scoreboard|runs\\s+and\\s+wickets|score\\s+now)\\b");

    private static final List<Pattern> BATTER_RUNS = List.of(
            Pattern.compile("(?i)how\\s+many\\s+runs\\s+(?:did|does|has|have)\\s+(.+?)\\s+"
                    + "(?:score[d]?|make|made|get|got|hit|take|taken)\\b"),
            Pattern.compile("(?i)(?:runs|score)\\s+(?:scored\\s+)?by\\s+(.+?)\\s*\\??$"),
            Pattern.compile("(?i)^\\s*(?:what\\s+are\\s+|what\\s+is\\s+|show\\s+(?:me\\s+)?)?"
                    + "(.+?)'s\\s+(?:runs|score)\\s*"
                    + "(?:in\\s+this\\s+match|so\\s+far|total)?\\s*\\??$"),
            Pattern.compile("(?i)^\\s*show\\s+(?:me\\s+)?(.+?)\\s+(?:runs|score)\\s*\\??$"));

    private static final List<Pattern> BOWLER_WICKETS = List.of(
            Pattern.compile("(?i)how\\s+many\\s+wickets\\s+(?:did|does|has|have)\\s+(.+?)\\s+"
                    + "(?:take|taken|get|got|claim|claimed)\\b"),
            Pattern.compile("(?i)(?:wickets)\\s+(?:taken\\s+)?by\\s+(.+?)\\s*\\??$"),
            Pattern.compile("(?i)^\\s*(?:what\\s+are\\s+|what\\s+is\\s+)?"
                    + "(.+?)'s\\s+wickets\\s*"
                    + "(?:in\\s+this\\s+match|so\\s+far|total)?\\s*\\??$"),
            Pattern.compile("(?i)^\\s*show\\s+(?:me\\s+)?(.+?)\\s+wickets\\s*\\??$"));

    /** Deterministic classification. intent == null and refusal == false means no rule matched. */
    public Classification classify(String question) {
        String q = question == null ? "" : question.trim();
        if (q.isEmpty()) {
            return Classification.refuse();
        }
        if (INJECTION.matcher(q).find()) {
            return Classification.refuse();
        }
        for (Pattern pattern : REFUSALS) {
            if (pattern.matcher(q).find()) {
                return Classification.refuse();
            }
        }
        if (PREDICTION_LEADER.matcher(q).find()) {
            return Classification.of(AskIntent.PREDICTION_LEADER);
        }
        if (TOP_BOWLER.matcher(q).find()) {
            return Classification.of(AskIntent.TOP_BOWLER_BY_WICKETS);
        }
        String bowlerName = extractName(q, BOWLER_WICKETS);
        if (bowlerName != null) {
            return Classification.of(AskIntent.BOWLER_WICKETS, bowlerName);
        }
        if (TOP_SCORER.matcher(q).find()) {
            return Classification.of(AskIntent.TOP_SCORER);
        }
        String batterName = extractName(q, BATTER_RUNS);
        if (batterName != null) {
            if (isTeamWord(batterName)) {
                return Classification.of(AskIntent.CURRENT_SCORE);
            }
            return Classification.of(AskIntent.BATTER_RUNS, batterName);
        }
        if (FOURS_AND_SIXES.matcher(q).find()) {
            return Classification.of(AskIntent.FOURS_AND_SIXES);
        }
        if (EXTRAS.matcher(q).find()) {
            return Classification.of(AskIntent.EXTRAS);
        }
        if (RUN_RATE.matcher(q).find()) {
            return Classification.of(AskIntent.RUN_RATE);
        }
        if (OVERS.matcher(q).find()) {
            return Classification.of(AskIntent.OVERS);
        }
        if (RECENT_BALLS.matcher(q).find()) {
            return Classification.of(AskIntent.RECENT_BALLS);
        }
        if (LAST_BALL.matcher(q).find()) {
            return Classification.of(AskIntent.LAST_BALL);
        }
        if (WICKETS.matcher(q).find()) {
            return Classification.of(AskIntent.WICKETS);
        }
        if (CURRENT_SCORE.matcher(q).find()) {
            return Classification.of(AskIntent.CURRENT_SCORE);
        }
        return new Classification(null, null, false);
    }

    /** Best-effort name extraction used if the LLM classifier returns a name intent. */
    public String extractAnyName(String question) {
        String q = question == null ? "" : question.trim();
        String name = extractName(q, BATTER_RUNS);
        if (name == null || isTeamWord(name)) {
            name = extractName(q, BOWLER_WICKETS);
        }
        return name == null || isTeamWord(name) ? null : name;
    }

    private String extractName(String question, List<Pattern> patterns) {
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(question);
            if (matcher.find()) {
                String name = cleanName(matcher.group(1));
                if (name != null && !name.isEmpty()) {
                    return name;
                }
            }
        }
        return null;
    }

    private static String cleanName(String raw) {
        if (raw == null) {
            return null;
        }
        String name = raw.trim()
                .replaceAll("^['\"]+", "")
                .replaceAll("['\"?.!,;:]+$", "")
                .trim();
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.startsWith("the ")) {
            name = name.substring(4).trim();
            lower = name.toLowerCase(Locale.ROOT);
        }
        if (lower.startsWith("player ")) {
            name = name.substring(7).trim();
            lower = name.toLowerCase(Locale.ROOT);
        }
        if (name.isEmpty() || lower.equals("how many") || lower.equals("what")) {
            return null;
        }
        return name;
    }

    private static boolean isTeamWord(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.equals("team") || lower.equals("india") || lower.equals("they")
                || lower.equals("innings") || lower.equals("match") || lower.equals("side");
    }
}
