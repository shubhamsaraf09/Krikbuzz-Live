package com.krikbuzz.sim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallPublisher;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.match.MatchRepository;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SimulatorServiceTest {

    @Test
    void publishesEachStoredBallThroughBallPublisherWithIncreasingSeq() {
        BallRepository ballRepository = mock(BallRepository.class);
        MatchRepository matchRepository = mock(MatchRepository.class);
        BallPublisher publisher = mock(BallPublisher.class);
        SimulatorProperties properties = new SimulatorProperties();
        properties.setTickMs(10);
        properties.setSeed(42);

        when(matchRepository.existsById("demo")).thenReturn(true);
        when(ballRepository.findTopByMatchIdOrderBySeqDesc("demo")).thenReturn(Optional.empty());
        AtomicInteger maxSeq = new AtomicInteger();
        when(ballRepository.findMaxSeq("demo")).thenAnswer(invocation -> maxSeq.get());
        when(ballRepository.save(any(Ball.class))).thenAnswer(invocation -> {
            Ball ball = invocation.getArgument(0);
            maxSeq.set(ball.getSeq());
            return ball;
        });

        SimulatorService service =
                new SimulatorService(ballRepository, matchRepository, publisher, properties);
        try {
            service.startOrReset("demo");
            ArgumentCaptor<BallView> captor = ArgumentCaptor.forClass(BallView.class);
            verify(publisher, timeout(2000).atLeast(3)).publish(captor.capture());

            List<BallView> published = captor.getAllValues();
            int expectedSeq = 1;
            for (BallView ball : published) {
                assertThat(ball.type()).isEqualTo("ball");
                assertThat(ball.matchId()).isEqualTo("demo");
                assertThat(ball.seq()).isEqualTo(expectedSeq++);
            }
        } finally {
            service.shutdown();
        }
    }

    @Test
    void rebuildsFromDatabaseAndReusesSeqAfterTickFailure() {
        BallRepository ballRepository = mock(BallRepository.class);
        MatchRepository matchRepository = mock(MatchRepository.class);
        BallPublisher publisher = mock(BallPublisher.class);
        SimulatorProperties properties = new SimulatorProperties();
        properties.setTickMs(10);
        properties.setSeed(42);

        when(matchRepository.existsById("demo")).thenReturn(true);
        when(ballRepository.findTopByMatchIdOrderBySeqDesc("demo")).thenReturn(Optional.empty());
        AtomicInteger maxSeq = new AtomicInteger();
        when(ballRepository.findMaxSeq("demo")).thenAnswer(invocation -> maxSeq.get());
        when(ballRepository.save(any(Ball.class)))
                .thenThrow(new RuntimeException("database down"))
                .thenAnswer(invocation -> {
                    Ball ball = invocation.getArgument(0);
                    maxSeq.set(ball.getSeq());
                    return ball;
                });

        SimulatorService service =
                new SimulatorService(ballRepository, matchRepository, publisher, properties);
        try {
            service.startOrReset("demo");
            ArgumentCaptor<BallView> captor = ArgumentCaptor.forClass(BallView.class);
            verify(publisher, timeout(2000).atLeast(2)).publish(captor.capture());

            // The first save failed, so the runner must rebuild from the DB.
            verify(ballRepository, atLeast(2)).findTopByMatchIdOrderBySeqDesc("demo");
            // seq must not drift: the first stored ball is still seq 1.
            assertThat(captor.getAllValues().get(0).seq()).isEqualTo(1);
            assertThat(captor.getAllValues().get(1).seq()).isEqualTo(2);
        } finally {
            service.shutdown();
        }
    }
}
