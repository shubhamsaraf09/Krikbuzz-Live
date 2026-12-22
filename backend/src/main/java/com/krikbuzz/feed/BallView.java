package com.krikbuzz.feed;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Ball as it appears in REST responses and live WS messages.
 * Uses "over" in JSON even though the DB column is over_number.
 */
@JsonPropertyOrder({
        "type", "seq", "matchId", "innings", "over", "ballInOver", "batter", "bowler",
        "runs", "extraType", "extraRuns", "wicket", "wicketKind", "legalBall"
})
public record BallView(
        String type,
        int seq,
        String matchId,
        int innings,
        int over,
        int ballInOver,
        String batter,
        String bowler,
        int runs,
        ExtraType extraType,
        int extraRuns,
        boolean wicket,
        String wicketKind,
        boolean legalBall) {

    public static final String TYPE_BALL = "ball";

    public static BallView from(Ball ball) {
        return new BallView(
                TYPE_BALL,
                ball.getSeq(),
                ball.getMatchId(),
                ball.getInnings(),
                ball.getOverNumber(),
                ball.getBallInOver(),
                ball.getBatter(),
                ball.getBowler(),
                ball.getRuns(),
                ball.getExtraType(),
                ball.getExtraRuns(),
                ball.isWicket(),
                ball.getWicketKind(),
                ball.isLegalBall());
    }
}
