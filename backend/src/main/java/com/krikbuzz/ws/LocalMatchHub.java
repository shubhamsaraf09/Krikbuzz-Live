package com.krikbuzz.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.chat.ChatMessageView;
import com.krikbuzz.chat.ChatWsMessage;
import com.krikbuzz.commentary.CommentaryMessage;
import com.krikbuzz.feed.BallView;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.prediction.LeaderboardEntry;
import com.krikbuzz.prediction.LeaderboardMessage;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * In-memory match hub.
 *
 * <p>Race-safe replay: there is one lock per match. A new subscriber is added
 * under that lock in "replaying" state BEFORE the database read starts, so any
 * live ball published during the replay is buffered for it. After the replay the
 * buffer is merged in seq order, skipping seq <= lastSentSeq, and the subscriber
 * switches to live under the same lock. Every subscriber tracks lastSentSeq, so
 * a seq is never sent twice.</p>
 *
 * <p>Slow clients: each subscriber has a bounded outbox queue drained by its own
 * virtual thread. publish() only offers to the queue and never blocks. If the
 * queue is full (or the send fails) the client is closed; it reconnects with its
 * last seq and gets the missed balls from the replay.</p>
 */
@Component
public class LocalMatchHub implements MatchHub {

    static final int DEFAULT_OUTBOX_CAPACITY = 2048;
    static final int DEFAULT_MAX_PENDING = 1024;
    static final int CLOSE_SLOW_CLIENT = 1013;
    static final int CLOSE_INTERNAL_ERROR = 1011;

    private static final Logger log = LoggerFactory.getLogger(LocalMatchHub.class);

    private final MatchService matchService;
    private final ObjectMapper objectMapper;
    private final long pingIntervalMs;
    private final int outboxCapacity;
    private final int maxPending;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, MatchState> matches = new ConcurrentHashMap<>();

    @Autowired
    public LocalMatchHub(
            MatchService matchService,
            ObjectMapper objectMapper,
            @Value("${app.ws.ping-interval-ms:25000}") long pingIntervalMs) {
        this(matchService, objectMapper, pingIntervalMs, DEFAULT_OUTBOX_CAPACITY, DEFAULT_MAX_PENDING);
    }

    LocalMatchHub(
            MatchService matchService,
            ObjectMapper objectMapper,
            long pingIntervalMs,
            int outboxCapacity,
            int maxPending) {
        this.matchService = matchService;
        this.objectMapper = objectMapper;
        this.pingIntervalMs = Math.max(1, pingIntervalMs);
        this.outboxCapacity = Math.max(1, outboxCapacity);
        this.maxPending = Math.max(1, maxPending);
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    @Override
    public void publish(BallView ball) {
        MatchState state = matches.get(ball.matchId());
        if (state == null || state.subscribers.isEmpty()) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(ball);
        } catch (JsonProcessingException ex) {
            log.warn("Cannot serialize ball match={} seq={}: {}",
                    ball.matchId(), ball.seq(), ex.getMessage());
            return;
        }
        for (Subscriber subscriber : state.subscribers) {
            subscriber.onLiveBall(ball.seq(), json);
        }
    }

    @Override
    public void publishLeaderboard(String matchId, List<LeaderboardEntry> leaderboard) {
        MatchState state = matches.get(matchId);
        if (state == null || state.subscribers.isEmpty()) {
            return;
        }
        String json = serializeLeaderboard(matchId, leaderboard);
        if (json == null) {
            return;
        }
        for (Subscriber subscriber : state.subscribers) {
            subscriber.onControl(json);
        }
    }

    @Override
    public void publishChat(String matchId, ChatMessageView message) {
        MatchState state = matches.get(matchId);
        if (state == null || state.subscribers.isEmpty()) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(ChatWsMessage.of(message));
        } catch (JsonProcessingException ex) {
            log.warn("Cannot serialize chat message match={} id={}: {}",
                    matchId, message.id(), ex.getMessage());
            return;
        }
        for (Subscriber subscriber : state.subscribers) {
            subscriber.onControl(json);
        }
    }

    @Override
    public void publishCommentary(String matchId, int seq, String text) {
        MatchState state = matches.get(matchId);
        if (state == null || state.subscribers.isEmpty()) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(CommentaryMessage.of(seq, text));
        } catch (JsonProcessingException ex) {
            log.warn("Cannot serialize commentary match={} seq={}: {}",
                    matchId, seq, ex.getMessage());
            return;
        }
        for (Subscriber subscriber : state.subscribers) {
            subscriber.onControl(json);
        }
    }

    private String serializeLeaderboard(
            String matchId, List<LeaderboardEntry> leaderboard) {
        if (leaderboard == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(LeaderboardMessage.of(leaderboard));
        } catch (JsonProcessingException ex) {
            log.warn("Cannot serialize leaderboard match={}: {}", matchId, ex.getMessage());
            return null;
        }
    }

    @Override
    public Subscription subscribe(
            String matchId,
            Integer since,
            BallSink sink,
            List<LeaderboardEntry> initialLeaderboard,
            List<ChatMessageView> initialChat) {
        String initialJson = serializeLeaderboard(matchId, initialLeaderboard);
        List<String> initialChatJson = serializeChat(initialChat);
        MatchState state = matches.computeIfAbsent(matchId, MatchState::new);
        Subscriber subscriber = new Subscriber(state, sink);
        synchronized (state.lock) {
            if (since == null) {
                // Live only: start after the current latest seq. This read is inside the
                // match lock, so no stored ball can slip between the read and registration.
                subscriber.lastSentSeq = matchService.latestSeq(matchId);
                subscriber.live = true;
            } else {
                subscriber.lastSentSeq = since;
                subscriber.live = false;
            }
            if (initialJson != null) {
                // Queued before the sender and replay start, so it is always first.
                subscriber.enqueueControl(initialJson);
            }
            for (String chatJson : initialChatJson) {
                // Recent chat history follows the leaderboard, oldest first.
                subscriber.enqueueControl(chatJson);
            }
            state.subscribers.add(subscriber);
        }
        executor.execute(subscriber::runSender);
        if (since != null) {
            int from = since;
            executor.execute(() -> replay(subscriber, matchId, from));
        }
        return subscriber;
    }

    private List<String> serializeChat(List<ChatMessageView> initialChat) {
        if (initialChat == null || initialChat.isEmpty()) {
            return List.of();
        }
        List<String> serialized = new ArrayList<>(initialChat.size());
        for (ChatMessageView message : initialChat) {
            try {
                serialized.add(objectMapper.writeValueAsString(ChatWsMessage.of(message)));
            } catch (JsonProcessingException ex) {
                log.warn("Cannot serialize chat message id={}: {}",
                        message.id(), ex.getMessage());
            }
        }
        return serialized;
    }

    private void replay(Subscriber subscriber, String matchId, int since) {
        try {
            List<BallView> balls = matchService.getBallsSince(matchId, since);
            for (BallView ball : balls) {
                String json = objectMapper.writeValueAsString(ball);
                if (!subscriber.onReplayBall(ball.seq(), json)) {
                    return;
                }
            }
        } catch (Exception ex) {
            log.warn("Replay failed for match {} since {}: {}", matchId, since, ex.getMessage());
            subscriber.close(CLOSE_INTERNAL_ERROR, "Replay failed");
            return;
        }
        subscriber.finishReplay();
    }

    private static final class MatchState {

        private final String matchId;
        private final Object lock = new Object();
        private final Set<Subscriber> subscribers = ConcurrentHashMap.newKeySet();

        private MatchState(String matchId) {
            this.matchId = matchId;
        }
    }

    private record Pending(int seq, String json) {
    }

    private final class Subscriber implements Subscription {

        private final MatchState state;
        private final BallSink sink;
        private final BlockingQueue<String> outbox = new LinkedBlockingQueue<>(outboxCapacity);
        private final Object lock = new Object();
        private final List<Pending> pending = new ArrayList<>();
        private int lastSentSeq;
        private boolean live;
        private boolean closed;

        private Subscriber(MatchState state, BallSink sink) {
            this.state = state;
            this.sink = sink;
        }

        /** Called by publish() for every subscriber. Never waits on network I/O. */
        private void onLiveBall(int seq, String json) {
            synchronized (lock) {
                if (closed || seq <= lastSentSeq) {
                    return;
                }
                if (!live) {
                    if (pending.size() >= maxPending) {
                        closeLocked(CLOSE_SLOW_CLIENT, "Slow client");
                        return;
                    }
                    pending.add(new Pending(seq, json));
                    return;
                }
                if (!outbox.offer(json)) {
                    closeLocked(CLOSE_SLOW_CLIENT, "Slow client");
                    return;
                }
                lastSentSeq = seq;
            }
        }

        /** Control messages (leaderboard) skip seq tracking and dedupe. */
        private void onControl(String json) {
            synchronized (lock) {
                if (closed) {
                    return;
                }
                if (!outbox.offer(json)) {
                    closeLocked(CLOSE_SLOW_CLIENT, "Slow client");
                }
            }
        }

        /** Caller must not hold the subscriber lock (safe before sender starts). */
        private void enqueueControl(String json) {
            synchronized (lock) {
                if (!closed && !outbox.offer(json)) {
                    closeLocked(CLOSE_SLOW_CLIENT, "Slow client");
                }
            }
        }

        /** Called by the replay thread only, in ascending seq order. */
        private boolean onReplayBall(int seq, String json) {
            synchronized (lock) {
                if (closed) {
                    return false;
                }
                if (seq <= lastSentSeq) {
                    return true;
                }
                if (!outbox.offer(json)) {
                    closeLocked(CLOSE_SLOW_CLIENT, "Slow client");
                    return false;
                }
                lastSentSeq = seq;
                return true;
            }
        }

        /** Merges buffered live balls, switches to live, and keeps order under the lock. */
        private void finishReplay() {
            synchronized (lock) {
                if (closed) {
                    return;
                }
                pending.sort(Comparator.comparingInt(Pending::seq));
                for (Pending entry : pending) {
                    if (entry.seq() <= lastSentSeq) {
                        continue;
                    }
                    if (!outbox.offer(entry.json())) {
                        closeLocked(CLOSE_SLOW_CLIENT, "Slow client");
                        return;
                    }
                    lastSentSeq = entry.seq();
                }
                pending.clear();
                live = true;
            }
        }

        /** One sender thread per subscriber: drains the outbox and pings when idle. */
        private void runSender() {
            try {
                while (true) {
                    synchronized (lock) {
                        if (closed) {
                            return;
                        }
                    }
                    String json = outbox.poll(pingIntervalMs, TimeUnit.MILLISECONDS);
                    synchronized (lock) {
                        if (closed) {
                            return;
                        }
                    }
                    if (json == null) {
                        sink.sendPing();
                    } else {
                        sink.sendText(json);
                    }
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (Exception ex) {
                log.debug("Sender for match {} stopped: {}", state.matchId, ex.getMessage());
            } finally {
                close(1001, "Closed");
            }
        }

        @Override
        public void close() {
            close(1000, "Normal closure");
        }

        private void close(int code, String reason) {
            synchronized (lock) {
                closeLocked(code, reason);
            }
        }

        /** Caller must hold lock. Idempotent. */
        private void closeLocked(int code, String reason) {
            if (closed) {
                return;
            }
            closed = true;
            pending.clear();
            state.subscribers.remove(this);
            try {
                sink.close(code, reason);
            } catch (RuntimeException ex) {
                log.debug("Close failed for match {}: {}", state.matchId, ex.getMessage());
            }
        }
    }
}
