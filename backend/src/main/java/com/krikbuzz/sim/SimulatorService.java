package com.krikbuzz.sim;

import com.krikbuzz.feed.Ball;
import com.krikbuzz.feed.BallPublisher;
import com.krikbuzz.feed.BallRepository;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.scoreboard.InningsState;
import com.krikbuzz.web.ApiException;
import jakarta.annotation.PreDestroy;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Demo match simulator.
 *
 * <p>One scheduler thread runs one task per match. A task is the only writer for
 * its match, so seq = max(seq) + 1 for that match is assigned in one place.
 * On start (or restart) the current innings, over and ball position are rebuilt
 * from the last stored ball, so seq never repeats or skips.</p>
 */
@Service
public class SimulatorService {

    public static final String DEMO_MATCH_ID = "demo";
    public static final int MAX_MATCH_ID_LENGTH = 64;

    private static final Logger log = LoggerFactory.getLogger(SimulatorService.class);
    private static final String[] BATTERS =
            {"R. Sharma", "V. Kohli", "S. Iyer", "K. Rahul", "H. Pandya", "R. Jadeja"};
    private static final String[] BOWLERS =
            {"J. Bumrah", "M. Shami", "R. Jadeja", "K. Yadav", "A. Patel"};
    private static final long STOP_TIMEOUT_SECONDS = 5;

    private final BallRepository ballRepository;
    private final MatchRepository matchRepository;
    private final BallPublisher ballPublisher;
    private final SimulatorProperties properties;
    private final ScheduledExecutorService scheduler;
    private final Map<String, ScheduledFuture<?>> tasks = new ConcurrentHashMap<>();
    private final Map<String, Object> matchLocks = new ConcurrentHashMap<>();

    public SimulatorService(
            BallRepository ballRepository,
            MatchRepository matchRepository,
            BallPublisher ballPublisher,
            SimulatorProperties properties) {
        if (properties.getTickMs() <= 0) {
            throw new IllegalStateException("app.simulator.tick-ms must be greater than 0");
        }
        this.ballRepository = ballRepository;
        this.matchRepository = matchRepository;
        this.ballPublisher = ballPublisher;
        this.properties = properties;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "krikbuzz-simulator");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Match "demo" starts automatically on boot, with no admin action. */
    @EventListener(ApplicationReadyEvent.class)
    public void startDemoOnBoot() {
        if (properties.isEnabled()) {
            startOrReset(DEMO_MATCH_ID);
        }
    }

    /**
     * Starts the simulator for a match, or resets it if it is already running.
     * Safe to call more than once: the old task is cancelled and there is never
     * more than one simulator task per match. Matching data is kept and the new
     * task continues from the last stored ball. Unknown matches are created.
     */
    public synchronized void startOrReset(String matchId) {
        if (matchId == null || matchId.isBlank() || matchId.length() > MAX_MATCH_ID_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid match id");
        }
        if (!matchRepository.existsById(matchId)) {
            matchRepository.save(new Match(matchId, "Match " + matchId, "live"));
        }
        Object lock = matchLocks.computeIfAbsent(matchId, key -> new Object());
        ScheduledFuture<?> previous = tasks.remove(matchId);
        if (previous != null) {
            previous.cancel(false);
        }
        MatchRunner runner = new MatchRunner(matchId, lock);
        // Fixed rate: DB latency does not push the next ball later than tick-ms.
        ScheduledFuture<?> task = scheduler.scheduleAtFixedRate(
                runner::tick, 0, properties.getTickMs(), TimeUnit.MILLISECONDS);
        tasks.put(matchId, task);
        log.info("Simulator started for match {}", matchId);
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
        try {
            scheduler.awaitTermination(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /** State and one tick for a single match. Runs only inside the scheduler thread. */
    private final class MatchRunner {

        private final String matchId;
        private final Object lock;
        private boolean initialized;
        private int innings;
        private InningsState state;
        private BallGenerator generator;

        private MatchRunner(String matchId, Object lock) {
            this.matchId = matchId;
            this.lock = lock;
        }

        private void tick() {
            synchronized (lock) {
                try {
                    if (!initialized) {
                        rebuildFromDatabase();
                    }
                    Ball saved = ballRepository.save(nextBall());
                    ballPublisher.publish(BallView.from(saved));
                } catch (RuntimeException ex) {
                    // The in-memory state may have advanced before the failure.
                    // Rebuild from stored balls on the next tick so state and DB never drift.
                    initialized = false;
                    log.warn("Simulator tick failed for match {}: {}", matchId, ex.getMessage());
                }
            }
        }

        /** Rebuild innings, over and ball position from the last stored ball. */
        private void rebuildFromDatabase() {
            Optional<Ball> lastBall = ballRepository.findTopByMatchIdOrderBySeqDesc(matchId);
            if (lastBall.isEmpty()) {
                innings = 1;
                state = new InningsState(innings);
            } else {
                innings = lastBall.get().getInnings();
                state = new InningsState(innings);
                for (Ball ball : ballRepository.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings)) {
                    state.addDelivery(ball.getTotalRuns(), ball.isWicket(), ball.isLegalBall());
                }
            }
            generator = new BallGenerator(properties.getSeed() + matchId.hashCode());
            initialized = true;
        }

        private Ball nextBall() {
            if (state.complete()) {
                // Loop forever: the next innings keeps the same match id. seq never resets.
                innings++;
                state = new InningsState(innings);
            }
            int seq = ballRepository.findMaxSeq(matchId) + 1;
            int overNumber = state.over();
            int ballInOver = state.ballInOver();
            BallGenerator.Outcome outcome = generator.next();
            // After each wicket a new batter comes in. Derived from stored wickets so a
            // rebuild after restart picks the same batter.
            String batter = BATTERS[Math.floorMod(innings * 2 + state.wickets(), BATTERS.length)];
            String bowler = BOWLERS[Math.floorMod(innings + overNumber, BOWLERS.length)];
            Ball ball = new Ball(
                    matchId,
                    seq,
                    innings,
                    overNumber,
                    ballInOver,
                    batter,
                    bowler,
                    outcome.runs(),
                    outcome.extraType(),
                    outcome.extraRuns(),
                    outcome.wicket(),
                    outcome.wicketKind(),
                    outcome.legalBall());
            state.addDelivery(outcome.totalRuns(), outcome.wicket(), outcome.legalBall());
            return ball;
        }
    }
}
