package com.krikbuzz.feed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Default publisher until Phase 3 adds the WebSocket hub.
 */
@Component
public class NoopBallPublisher implements BallPublisher {

    private static final Logger log = LoggerFactory.getLogger(NoopBallPublisher.class);

    @Override
    public void publish(BallView ball) {
        log.debug("ball match={} seq={} innings={} over={} ball={}",
                ball.matchId(), ball.seq(), ball.innings(), ball.over(), ball.ballInOver());
    }
}
