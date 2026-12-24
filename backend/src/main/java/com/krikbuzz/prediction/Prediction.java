package com.krikbuzz.prediction;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "predictions")
public class Prediction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(nullable = false)
    private int innings;

    @Column(name = "over_number", nullable = false)
    private int overNumber;

    @Column(nullable = false, length = 8)
    private String bucket;

    /** NULL until the over is scored. */
    @Column(name = "points")
    private Integer points;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Prediction() {
        // JPA
    }

    public Prediction(Long userId, String matchId, int innings, int overNumber, String bucket) {
        this.userId = userId;
        this.matchId = matchId;
        this.innings = innings;
        this.overNumber = overNumber;
        this.bucket = bucket;
        this.points = null;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getMatchId() {
        return matchId;
    }

    public int getInnings() {
        return innings;
    }

    public int getOverNumber() {
        return overNumber;
    }

    public String getBucket() {
        return bucket;
    }

    public Integer getPoints() {
        return points;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setPoints(Integer points) {
        this.points = points;
    }
}
