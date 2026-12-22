package com.krikbuzz.feed;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "balls")
public class Ball {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(nullable = false)
    private int seq;

    @Column(nullable = false)
    private int innings;

    @Column(name = "over_number", nullable = false)
    private int overNumber;

    @Column(name = "ball_in_over", nullable = false)
    private int ballInOver;

    @Column(nullable = false, length = 100)
    private String batter;

    @Column(nullable = false, length = 100)
    private String bowler;

    @Column(nullable = false)
    private int runs;

    @Convert(converter = ExtraTypeConverter.class)
    @Column(name = "extra_type", nullable = false, length = 10)
    private ExtraType extraType;

    @Column(name = "extra_runs", nullable = false)
    private int extraRuns;

    @Column(nullable = false)
    private boolean wicket;

    @Column(name = "wicket_kind", length = 50)
    private String wicketKind;

    @Column(name = "legal_ball", nullable = false)
    private boolean legalBall;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Ball() {
        // JPA
    }

    public Ball(
            String matchId,
            int seq,
            int innings,
            int overNumber,
            int ballInOver,
            String batter,
            String bowler,
            int runs,
            ExtraType extraType,
            int extraRuns,
            boolean wicket,
            String wicketKind,
            boolean legalBall) {
        this.matchId = matchId;
        this.seq = seq;
        this.innings = innings;
        this.overNumber = overNumber;
        this.ballInOver = ballInOver;
        this.batter = batter;
        this.bowler = bowler;
        this.runs = runs;
        this.extraType = extraType;
        this.extraRuns = extraRuns;
        this.wicket = wicket;
        this.wicketKind = wicketKind;
        this.legalBall = legalBall;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public String getMatchId() {
        return matchId;
    }

    public int getSeq() {
        return seq;
    }

    public int getInnings() {
        return innings;
    }

    public int getOverNumber() {
        return overNumber;
    }

    public int getBallInOver() {
        return ballInOver;
    }

    public String getBatter() {
        return batter;
    }

    public String getBowler() {
        return bowler;
    }

    public int getRuns() {
        return runs;
    }

    public ExtraType getExtraType() {
        return extraType;
    }

    public int getExtraRuns() {
        return extraRuns;
    }

    public boolean isWicket() {
        return wicket;
    }

    public String getWicketKind() {
        return wicketKind;
    }

    public boolean isLegalBall() {
        return legalBall;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    /** Total runs on the ball: runs + extraRuns. */
    public int getTotalRuns() {
        return runs + extraRuns;
    }
}
