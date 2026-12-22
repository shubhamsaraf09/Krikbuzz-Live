package com.krikbuzz.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.feed.ExtraType;
import com.krikbuzz.match.MatchService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Deterministic tests for replay ordering, dedupe, the replay/live race,
 * fan-out isolation and idle pings. No Spring context, no database.
 */
class LocalMatchHubTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static BallView ball(String matchId, int seq) {
        return new BallView("ball", seq, matchId, 1, (seq - 1) / 6, (seq - 1) % 6 + 1,
                "A. Batter", "B. Bowler", seq % 4 == 0 ? 4 : 1, ExtraType.NONE, 0, false, null, true);
    }

    private static List<BallView> balls(String matchId, int from, int to) {
        List<BallView> list = new ArrayList<>();
        for (int seq = from; seq <= to; seq++) {
            list.add(ball(matchId, seq));
        }
        return list;
    }

    /** Records every text message as its seq; tracks close and ping. */
    static final class RecordingSink implements BallSink {

        final List<Integer> seqs = new CopyOnWriteArrayList<>();
        final CountDownLatch closed = new CountDownLatch(1);
        final AtomicInteger pings = new AtomicInteger();
        volatile int closeCode = -1;
        volatile CountDownLatch blockOnText;

        @Override
        public void sendText(String json) throws Exception {
            CountDownLatch block = blockOnText;
            if (block != null) {
                block.await();
            }
            seqs.add(MAPPER.readTree(json).get("seq").asInt());
        }

        @Override
        public void sendPing() {
            pings.incrementAndGet();
        }

        @Override
        public void close(int code, String reason) {
            closeCode = code;
            closed.countDown();
        }
    }

    private static void awaitCount(RecordingSink sink, int count, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (sink.seqs.size() < count && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }

    @Test
    void liveBallPublishedDuringReplayIsBufferedThenFlushedInOrderWithoutDuplicates() throws Exception {
        String matchId = "race";
        MatchService matchService = mock(MatchService.class);
        CountDownLatch replayStarted = new CountDownLatch(1);
        CountDownLatch releaseReplay = new CountDownLatch(1);
        when(matchService.getBallsSince(anyString(), anyInt())).thenAnswer(invocation -> {
            replayStarted.countDown();
            releaseReplay.await(5, TimeUnit.SECONDS);
            return balls(matchId, 1, 5);
        });

        LocalMatchHub hub = new LocalMatchHub(matchService, MAPPER, 25_000);
        try {
            RecordingSink sink = new RecordingSink();
            hub.subscribe(matchId, 0, sink);
            assertThat(replayStarted.await(2, TimeUnit.SECONDS)).isTrue();

            // Balls 6 and 7 are published while the replay read is still blocked.
            hub.publish(ball(matchId, 6));
            hub.publish(ball(matchId, 7));
            // A duplicate of an already replayed seq must be ignored.
            hub.publish(ball(matchId, 3));

            releaseReplay.countDown();
            awaitCount(sink, 7, 2000);

            // Ball 8 arrives after the switch to live.
            hub.publish(ball(matchId, 8));
            awaitCount(sink, 8, 2000);

            assertThat(sink.seqs).containsExactly(1, 2, 3, 4, 5, 6, 7, 8);
        } finally {
            hub.shutdown();
        }
    }

    @Test
    void replayDedupesBallsThatWereBothStoredAndPublishedDuringReplay() throws Exception {
        String matchId = "dedupe";
        MatchService matchService = mock(MatchService.class);
        CountDownLatch replayStarted = new CountDownLatch(1);
        CountDownLatch releaseReplay = new CountDownLatch(1);
        when(matchService.getBallsSince(anyString(), anyInt())).thenAnswer(invocation -> {
            replayStarted.countDown();
            releaseReplay.await(5, TimeUnit.SECONDS);
            // DB read sees ball 6 too (stored before the publish).
            return balls(matchId, 1, 6);
        });

        LocalMatchHub hub = new LocalMatchHub(matchService, MAPPER, 25_000);
        try {
            RecordingSink sink = new RecordingSink();
            hub.subscribe(matchId, 0, sink);
            assertThat(replayStarted.await(2, TimeUnit.SECONDS)).isTrue();
            // Ball 6 is published while replaying AND appears in the replay result.
            hub.publish(ball(matchId, 6));
            releaseReplay.countDown();
            awaitCount(sink, 6, 2000);
            Thread.sleep(100);
            assertThat(sink.seqs).containsExactly(1, 2, 3, 4, 5, 6);
        } finally {
            hub.shutdown();
        }
    }

    @Test
    void missingSinceStartsLiveAfterLatestSeq() throws Exception {
        String matchId = "live";
        MatchService matchService = mock(MatchService.class);
        when(matchService.latestSeq(matchId)).thenReturn(10);

        LocalMatchHub hub = new LocalMatchHub(matchService, MAPPER, 25_000);
        try {
            RecordingSink sink = new RecordingSink();
            hub.subscribe(matchId, null, sink);
            hub.publish(ball(matchId, 10)); // already stored before connect: skipped
            hub.publish(ball(matchId, 11));
            awaitCount(sink, 1, 2000);
            Thread.sleep(100);
            assertThat(sink.seqs).containsExactly(11);
        } finally {
            hub.shutdown();
        }
    }

    @Test
    void fiftyConcurrentClientsAllGetEveryBallInOrder() throws Exception {
        String matchId = "fanout";
        MatchService matchService = mock(MatchService.class);
        when(matchService.latestSeq(matchId)).thenReturn(0);

        LocalMatchHub hub = new LocalMatchHub(matchService, MAPPER, 25_000);
        try {
            List<RecordingSink> sinks = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                RecordingSink sink = new RecordingSink();
                sinks.add(sink);
                hub.subscribe(matchId, null, sink);
            }
            int total = 30;
            for (int seq = 1; seq <= total; seq++) {
                hub.publish(ball(matchId, seq));
            }
            for (RecordingSink sink : sinks) {
                awaitCount(sink, total, 5000);
                assertThat(sink.seqs).hasSize(total);
                for (int seq = 1; seq <= total; seq++) {
                    assertThat(sink.seqs.get(seq - 1)).isEqualTo(seq);
                }
            }
        } finally {
            hub.shutdown();
        }
    }

    @Test
    void slowClientIsClosedAndDoesNotBlockOtherClients() throws Exception {
        String matchId = "slow";
        MatchService matchService = mock(MatchService.class);
        when(matchService.latestSeq(matchId)).thenReturn(0);

        // Small outbox so the slow client overflows quickly.
        LocalMatchHub hub = new LocalMatchHub(matchService, MAPPER, 25_000, 4, 4);
        try {
            RecordingSink slow = new RecordingSink();
            slow.blockOnText = new CountDownLatch(1); // blocks forever in sendText
            hub.subscribe(matchId, null, slow);

            RecordingSink fast = new RecordingSink();
            hub.subscribe(matchId, null, fast);

            int total = 30;
            for (int seq = 1; seq <= total; seq++) {
                hub.publish(ball(matchId, seq));
                // Give the fast client's sender thread time to drain its small outbox.
                Thread.sleep(5);
            }
            assertThat(slow.closed.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(slow.closeCode).isEqualTo(LocalMatchHub.CLOSE_SLOW_CLIENT);
            awaitCount(fast, total, 3000);
            assertThat(fast.seqs).hasSize(total);
            assertThat(fast.seqs.get(total - 1)).isEqualTo(total);
        } finally {
            hub.shutdown();
        }
    }

    @Test
    void sendsPingWhenIdle() throws Exception {
        String matchId = "ping";
        MatchService matchService = mock(MatchService.class);
        when(matchService.latestSeq(matchId)).thenReturn(0);

        LocalMatchHub hub = new LocalMatchHub(matchService, MAPPER, 30);
        try {
            RecordingSink sink = new RecordingSink();
            hub.subscribe(matchId, null, sink);
            long deadline = System.currentTimeMillis() + 2000;
            while (sink.pings.get() < 3 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
            assertThat(sink.pings.get()).isGreaterThanOrEqualTo(3);
        } finally {
            hub.shutdown();
        }
    }
}
