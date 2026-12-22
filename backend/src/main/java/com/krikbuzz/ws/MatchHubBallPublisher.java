package com.krikbuzz.ws;

import com.krikbuzz.feed.BallPublisher;
import com.krikbuzz.feed.BallView;
import org.springframework.stereotype.Component;

/** Forwards every stored ball from the simulator to the WebSocket hub. */
@Component
public class MatchHubBallPublisher implements BallPublisher {

    private final MatchHub matchHub;

    public MatchHubBallPublisher(MatchHub matchHub) {
        this.matchHub = matchHub;
    }

    @Override
    public void publish(BallView ball) {
        matchHub.publish(ball);
    }
}
