package com.krikbuzz.sim;

import com.krikbuzz.feed.BallRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the database small: for each match only the last N innings (default 3)
 * of balls and their commentary are kept. Older rows are deleted hourly.
 *
 * <p>Deleting old rows never changes the max seq of a match, so the simulator
 * still continues from max(seq) + 1 and seq never resets.</p>
 */
@Service
public class RetentionService {

    private static final Logger log = LoggerFactory.getLogger(RetentionService.class);

    private final BallRepository ballRepository;
    private final RetentionProperties properties;

    public RetentionService(BallRepository ballRepository, RetentionProperties properties) {
        this.ballRepository = ballRepository;
        this.properties = properties;
    }

    @Scheduled(
            fixedDelayString = "${app.retention.interval-ms:3600000}",
            initialDelayString = "${app.retention.initial-delay-ms:60000}")
    @Transactional
    public void prune() {
        int keepInnings = Math.max(1, properties.getKeepInnings());
        for (String matchId : ballRepository.findMatchIdsWithBalls()) {
            int maxInnings = ballRepository.findMaxInnings(matchId);
            int cutoffInnings = maxInnings - keepInnings + 1;
            if (cutoffInnings <= 1) {
                continue;
            }
            int deletedBalls = ballRepository.deleteInningsBefore(matchId, cutoffInnings);
            int minKeptSeq = ballRepository.findMinSeq(matchId);
            int deletedCommentary = minKeptSeq > 0
                    ? ballRepository.deleteCommentaryBeforeSeq(matchId, minKeptSeq)
                    : 0;
            log.info("Retention for match {}: deleted {} balls from innings < {} and {} commentary rows",
                    matchId, deletedBalls, cutoffInnings, deletedCommentary);
        }
    }
}
