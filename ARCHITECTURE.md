# Krikbuzz Live - Architecture

Krikbuzz Live is one Spring Boot 3 / Java 21 application. It serves the REST API,
the native WebSocket at `/ws` and the built React app on the same origin. It runs
free on Render (Docker) with Neon Postgres, optional Groq and Gemini keys, and an
UptimeRobot keep-alive ping.

## Component diagram

```mermaid
flowchart LR
  subgraph Client["Browser (phone or desktop)"]
    RC["React client (Vite SPA, PWA)<br/>scoreboard, ball feed, predictions, leaderboard,<br/>chat, Ask + voice input, reconnect banner<br/>service worker offline scoreboard"]
  end

  subgraph Render["Render free Web Service (Docker, TLS proxy)"]
    subgraph JAR["One Spring Boot 3 / Java 21 jar (same origin)"]
      SEC["Spring Security + JWT filter<br/>roles: fan, admin"]
      REST["REST API<br/>/api/auth, /api/matches/*, /api/health"]
      SPA["Static React build + SPA fallback<br/>Cache-Control rules for sw.js, index.html, assets"]
      WS["Native WebSocket endpoint /ws<br/>BallWebSocketHandler"]
      HUB["LocalMatchHub<br/>MatchHub implementation<br/>per-match lock, replay buffer, per-client outbox"]
      SIM["Simulator<br/>demo match, fixed 2500 ms rate<br/>resumes from max seq"]
      PRED["Predictions + scoring + leaderboard<br/>PredictionSweep every 60 s"]
      CHAT["Chat service<br/>rate limiter 5 / 10 s per user"]
      MOD["Moderation<br/>keyword filter + LLM JSON check"]
      COM["Commentary worker<br/>queue 200, 2 workers, token bucket 20 / min,<br/>template fallback, backfill"]
      ASK["Ask the match<br/>deterministic intent rules + facts service +<br/>LLM phrasing with number check + rate limiter"]
      RET["Retention<br/>last 3 innings, 500 chat rows"]
      LLM["LlmRouter<br/>Groq / Gemini per purpose, 2 s timeout,<br/>circuit breaker 3 failures / 30 s"]
    end
  end

  NEON[("Neon Postgres<br/>Flyway V1 + V2 on boot<br/>Hikari pool 5")]
  GROQ["Groq API"]
  GEMINI["Gemini API"]

  RC -->|"HTTPS /api/*"| SEC
  RC -->|"WSS /ws?matchId&since"| WS
  RC -->|"HTTPS static files"| SPA
  SEC --> REST
  WS --> HUB
  REST --> CHAT
  REST --> ASK
  REST --> PRED
  REST --> RET
  SIM -->|"save ball"| NEON
  SIM -->|"publish BallView"| HUB
  SIM -->|"onBall (async hand-off)"| COM
  SIM -->|"after publish: score completed overs"| PRED
  HUB -->|"replay balls seq > since<br/>+ latest commentary"| NEON
  REST --> NEON
  PRED --> NEON
  CHAT --> NEON
  CHAT --> MOD
  COM --> NEON
  COM --> LLM
  MOD --> LLM
  ASK --> LLM
  RET --> NEON
  LLM --> GROQ
  LLM --> GEMINI
```

Key points:

- Render terminates TLS and forwards HTTPS and WSS to the single container. The
  app uses `server.forward-headers-strategy=framework` so it sees the public
  scheme and host behind Render's proxy. The Docker image runs Java 21 with
  `-Xmx350m -XX:+UseSerialGC` and binds to `$PORT`.
- Neon Postgres is the only external store. Flyway runs `V1__init.sql` and
  `V2__prediction_points_nullable.sql` on boot. Locally, with no `DATABASE_URL`,
  `DataSourceConfig` falls back to in-memory H2 in PostgreSQL mode.
- The simulator is the only ball writer for a match. It saves the ball, then
  `MatchHubBallPublisher` calls `MatchHub.publish(ball)`, hands the ball to the
  commentary queue, and scores completed overs (publishing a leaderboard update
  if anything was scored).
- `MatchHub` is an interface. The current implementation, `LocalMatchHub`, is
  in-memory and lives in one JVM. A Redis pub/sub implementation can replace it
  without changing `BallWebSocketHandler`.

## Reconnect replay

A client connects with `since=<last seq it has>`. If `since` is missing, it gets
live balls only, starting after the current latest seq.

```mermaid
sequenceDiagram
  participant C as React client
  participant WS as BallWebSocketHandler
  participant H as LocalMatchHub
  participant DB as Neon Postgres
  participant SIM as Simulator

  C->>WS: WSS /ws?matchId=demo&since=N (last seen seq)
  WS->>DB: check match exists, load top-10 leaderboard, recent 50 chat
  WS->>H: subscribe(matchId, N, sink, leaderboard, recentChat)
  H->>H: under match lock: lastSentSeq = N, live = false,<br/>enqueue leaderboard + chat, add subscriber
  H-->>C: {"type":"leaderboard"} then {"type":"chat"} (oldest first)
  par Replay from database
    H->>DB: getBallsSince(matchId, N) (seq > N ascending, with commentary)
    DB-->>H: balls
  and Live balls during replay
    SIM->>H: publish(ball S)
    H->>H: S <= lastSentSeq ? drop : buffer in pending (max 1024)
  end
  loop Each replayed ball in seq order
    H-->>C: {"type":"ball","seq":S,...} (skipped if S <= lastSentSeq), lastSentSeq = S
  end
  H->>H: finishReplay under subscriber lock:<br/>sort pending, skip seq <= lastSentSeq,<br/>offer to outbox, clear pending, live = true
  H-->>C: buffered live balls in seq order
  SIM->>H: publish(next ball)
  H-->>C: live ball via outbox (capacity 2048;<br/>full or send failure => close 1013, client reconnects with last seq)
  Note over C,H: Client backoff 1 s to 15 s with jitter, 12 s silence watchdog,<br/>banner "Reconnecting. Showing balls up to #N".<br/>After reconnect it fetches /scoreboard once.
```

Why this is race-safe: the subscriber is registered in replaying state under the
per-match lock **before** the database read starts. Live balls published during
the read are buffered for that subscriber. After the read, the buffer is merged
in seq order and duplicates (`seq <= lastSentSeq`) are skipped. Every subscriber
tracks `lastSentSeq`, so it never gets a gap or a duplicate. If the pending
buffer (1024) or outbox (2048) fills, the client is closed with code 1013 and
reconnects with its last seq. `GET /api/matches/:id/balls?since=0` returns at
most the latest 1000 balls in ascending order; `since > 0` returns every ball
with `seq > since`.

## Data model

Schema comes from Flyway migrations `V1__init.sql` and
`V2__prediction_points_nullable.sql`. Both run on H2 (PostgreSQL mode) and
PostgreSQL.

### `users`

| Column | Type | Key / constraint |
| --- | --- | --- |
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | Primary key |
| `email` | `VARCHAR(255)` | `NOT NULL`, unique constraint `uq_users_email`; stored lower-case |
| `password_hash` | `VARCHAR(100)` | `NOT NULL`; BCrypt hash |
| `name` | `VARCHAR(100)` | `NOT NULL` |
| `role` | `VARCHAR(10)` | `NOT NULL`, default `'fan'`, check `ck_users_role`: `fan` or `admin` |
| `created_at` | `TIMESTAMP` | `NOT NULL`, default `CURRENT_TIMESTAMP` |

### `matches`

| Column | Type | Key / constraint |
| --- | --- | --- |
| `id` | `VARCHAR(64)` | Primary key |
| `title` | `VARCHAR(200)` | `NOT NULL` |
| `status` | `VARCHAR(20)` | `NOT NULL`, default `'live'` |
| `created_at` | `TIMESTAMP` | `NOT NULL`, default `CURRENT_TIMESTAMP` |

`V1` seeds the row `('demo', 'Demo Match', 'live')`. The simulator starts it on
boot and `POST /api/matches/:id/simulate` (admin) creates or restarts others.

### `balls`

| Column | Type | Key / constraint |
| --- | --- | --- |
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | Primary key |
| `match_id` | `VARCHAR(64)` | `NOT NULL`, FK `fk_balls_match` to `matches(id)` |
| `seq` | `INTEGER` | `NOT NULL`; per match strictly increasing |
| `innings` | `INTEGER` | `NOT NULL` |
| `over_number` | `INTEGER` | `NOT NULL` (JSON field `over`) |
| `ball_in_over` | `INTEGER` | `NOT NULL` |
| `batter` | `VARCHAR(100)` | `NOT NULL` |
| `bowler` | `VARCHAR(100)` | `NOT NULL` |
| `runs` | `INTEGER` | `NOT NULL` |
| `extra_type` | `VARCHAR(10)` | `NOT NULL`, default `'none'`, check `ck_balls_extra_type`: `none`, `wide`, `noball`, `bye`, `legbye` |
| `extra_runs` | `INTEGER` | `NOT NULL`, default `0` |
| `wicket` | `BOOLEAN` | `NOT NULL`, default `FALSE` |
| `wicket_kind` | `VARCHAR(50)` | Nullable |
| `legal_ball` | `BOOLEAN` | `NOT NULL`, default `TRUE`; wides and no-balls are `FALSE` |
| `created_at` | `TIMESTAMP` | `NOT NULL`, default `CURRENT_TIMESTAMP` |

Constraint `uq_balls_match_seq` is `UNIQUE (match_id, seq)`.

### `predictions`

| Column | Type | Key / constraint |
| --- | --- | --- |
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | Primary key |
| `user_id` | `BIGINT` | `NOT NULL`, FK `fk_predictions_user` to `users(id)` |
| `match_id` | `VARCHAR(64)` | `NOT NULL`, FK `fk_predictions_match` to `matches(id)` |
| `innings` | `INTEGER` | `NOT NULL` |
| `over_number` | `INTEGER` | `NOT NULL` (JSON field `over`) |
| `bucket` | `VARCHAR(8)` | `NOT NULL`, check `ck_predictions_bucket`: `0-5`, `6-10`, `11+` |
| `points` | `INTEGER` | Nullable since `V2` (was `NOT NULL DEFAULT 0`); `NULL` until the over is scored |
| `created_at` | `TIMESTAMP` | `NOT NULL`, default `CURRENT_TIMESTAMP` |

Constraints and indexes: `uq_predictions_user_match_innings_over` is
`UNIQUE (user_id, match_id, innings, over_number)`; index
`idx_predictions_match (match_id)` from `V1`; index
`idx_predictions_match_innings_over (match_id, innings, over_number)` from `V2`
(used by the scoring sweep).

### `chat_messages`

| Column | Type | Key / constraint |
| --- | --- | --- |
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | Primary key |
| `match_id` | `VARCHAR(64)` | `NOT NULL`, FK `fk_chat_messages_match` to `matches(id)` |
| `user_id` | `BIGINT` | `NOT NULL`, FK `fk_chat_messages_user` to `users(id)` |
| `text` | `VARCHAR(500)` | `NOT NULL` |
| `created_at` | `TIMESTAMP` | `NOT NULL`, default `CURRENT_TIMESTAMP` |

Index `idx_chat_messages_match_created (match_id, created_at)`.

### `commentary`

| Column | Type | Key / constraint |
| --- | --- | --- |
| `id` | `BIGINT GENERATED BY DEFAULT AS IDENTITY` | Primary key |
| `match_id` | `VARCHAR(64)` | `NOT NULL`, FK `fk_commentary_match` to `matches(id)` |
| `seq` | `INTEGER` | `NOT NULL`; the ball seq this line describes |
| `text` | `VARCHAR(1000)` | `NOT NULL` |
| `created_at` | `TIMESTAMP` | `NOT NULL`, default `CURRENT_TIMESTAMP` |

Constraint `uq_commentary_match_seq` is `UNIQUE (match_id, seq)`, plus index
`idx_commentary_match (match_id, seq)`.

### ER diagram

```mermaid
erDiagram
  users ||--o{ predictions : makes
  users ||--o{ chat_messages : writes
  matches ||--o{ balls : has
  matches ||--o{ predictions : has
  matches ||--o{ chat_messages : has
  matches ||--o{ commentary : has

  users {
    BIGINT id PK
    VARCHAR email UK "not null, unique"
    VARCHAR password_hash "not null"
    VARCHAR name "not null"
    VARCHAR role "fan or admin, default fan"
    TIMESTAMP created_at "default now"
  }
  matches {
    VARCHAR id PK "64"
    VARCHAR title "not null, 200"
    VARCHAR status "not null, default live"
    TIMESTAMP created_at "default now"
  }
  balls {
    BIGINT id PK
    VARCHAR match_id FK "not null, 64"
    INTEGER seq "not null, unique per match"
    INTEGER innings "not null"
    INTEGER over_number "not null"
    INTEGER ball_in_over "not null"
    VARCHAR batter "not null, 100"
    VARCHAR bowler "not null, 100"
    INTEGER runs "not null"
    VARCHAR extra_type "none|wide|noball|bye|legbye"
    INTEGER extra_runs "default 0"
    BOOLEAN wicket "default false"
    VARCHAR wicket_kind "nullable, 50"
    BOOLEAN legal_ball "default true"
    TIMESTAMP created_at "default now"
  }
  predictions {
    BIGINT id PK
    BIGINT user_id FK "not null"
    VARCHAR match_id FK "not null, 64"
    INTEGER innings "not null"
    INTEGER over_number "not null"
    VARCHAR bucket "0-5|6-10|11+"
    INTEGER points "nullable until scored"
    TIMESTAMP created_at "default now"
  }
  chat_messages {
    BIGINT id PK
    VARCHAR match_id FK "not null, 64"
    BIGINT user_id FK "not null"
    VARCHAR text "not null, 500"
    TIMESTAMP created_at "default now"
  }
  commentary {
    BIGINT id PK
    VARCHAR match_id FK "not null, 64"
    INTEGER seq "not null, unique per match"
    VARCHAR text "not null, 1000"
    TIMESTAMP created_at "default now"
  }
```

## WebSocket messages

Endpoint: `WS /ws?matchId=<id>&since=<seq>`. It is public, read-only (client
text messages are ignored) and same origin. A missing `since` means live only.
Missing or invalid `matchId`, invalid `since` or an unknown match closes the
socket with code 1008. The hub sends a protocol ping frame every 25 s when a
client is idle.

| `type` | Carries `seq`? | Shape | Path and guarantees |
| --- | --- | --- | --- |
| `ball` | **Yes** | `type`, `seq`, `matchId`, `innings`, `over`, `ballInOver`, `batter`, `bowler`, `runs`, `extraType`, `extraRuns`, `wicket`, `wicketKind`, `legalBall`, `commentary` (string or `null`) | Published by the simulator after the ball is stored. Replayed, ordered and deduped by `seq`. `seq` is strictly increasing per match. |
| `commentary` | **Yes** (the ball `seq` it describes) | `type: "commentary"`, `seq`, `text` | Control message: queued to the outbox like chat/leaderboard, so it bypasses ball replay/dedupe and is **not** replayed as its own message. Stored in `commentary` so a later ball replay includes it in `ball.commentary`. Can arrive after later balls; the client attaches it by `seq`. |
| `leaderboard` | **No** | `type: "leaderboard"`, `leaderboard: [{rank, userId, name, points, predictions, correct}]` | Control message. Top 10 sent once on connect (before chat and replay balls) and pushed after scoring awards points. REST `GET /leaderboard` returns up to 50. |
| `chat` | **No** | `type: "chat"`, `id`, `matchId`, `userId`, `name`, `text`, `createdAt` | Control message. Broadcast after the DB commit. The last 50 messages are sent oldest-first on connect; `GET /api/matches/:id/chat?limit=50` serves history (max 200). |

## Request order

### Chat: `POST /api/matches/:id/chat`

1. Bearer token required (401 if missing or invalid).
2. Validate text: trim, length 1 to 500 (400).
3. Check the match exists (404).
4. Load the user (401 if the token's user is gone).
5. In-memory sliding-window rate limit: 5 messages per 10 s per user; every
   attempt counts, including blocked ones (429 with `Retry-After`).
6. Moderation runs **outside any DB transaction**: local keyword filter first,
   then LLM strict JSON `{"abusive":true|false}` with a 2 s timeout. Blocked
   text returns 422 `message blocked by moderation`. If the LLM is down,
   times out or returns non-JSON, the keyword result alone decides.
7. Save in a short transaction and commit (201 with the saved message view).
8. Broadcast `{"type":"chat",...}` over the hub **after** the commit.

Moderation is outside the transaction because the DB pool has only 5
connections and an LLM call can take up to 2 s; holding a connection there would
starve the simulator and feed.

### Predictions: `POST /api/matches/:id/predictions`

1. Bearer token required (401).
2. Validate body: bucket in `0-5`, `6-10`, `11+` (400); `innings >= 1` (400);
   `over` between 0 and 19 (400).
3. Check the match exists (404).
4. Compute the **current innings** and the **last started over** from stored
   balls:
   - no balls: current innings 1, last started over -1;
   - last stored ball's innings is complete (10 wickets or 20 overs):
     current innings is the next innings, last started over -1;
   - otherwise: current innings is the last ball's innings, last started over is
     the highest `over_number` stored in that innings.
5. Rules:
   - earlier innings (`innings < current innings`) -> 409
     `{"error":"over is locked"}`;
   - later innings (`innings > current innings`) -> 400;
   - started or completed over in the current innings
     (`over <= last started over`) -> 409 `{"error":"over is locked"}`;
   - **any unstarted over in the current innings** (`over > last started over`,
     up to 19) is accepted, not only the next over.
6. Load the user (401).
7. Insert with `saveAndFlush`; the DB unique constraint on
   `(user_id, match_id, innings, over_number)` returns 409
   `{"error":"already predicted"}` for a duplicate, including concurrent races
   (201 with `points: null`).

`GET /api/matches/:id/predictions/open` still returns only the next over that
has not started (innings 1 over 0; the next over in the current innings; the
next innings over 0 after an innings completes; `open: false` when the next over
would be 20).

Scoring: after each stored ball is published, `MatchHubBallPublisher` calls
`PredictionScoringService.scoreCompletedOvers`. An over is complete when it has
6 legal balls or when the innings' 10th wicket falls in it. Its runs are
`runs + extraRuns` of all deliveries in that over (extras included). Points are
written with a conditional `UPDATE ... WHERE points IS NULL` (10 exact bucket, 3
adjacent bucket, else 0), so scoring is idempotent. `PredictionSweep` repeats
this on startup and every 60 s so a restart never loses points. When points
change, the top 10 leaderboard is pushed over the WebSocket.

## How the AI is grounded

All model calls go through `LlmRouter` (`LlmClient` interface; Groq and Gemini
implementations). Per purpose, providers are tried in the configured order
(`LLM_MODERATION_ORDER`, `LLM_ASK_ORDER`, `LLM_COMMENTARY_ORDER`). Calls have a
2 s timeout, run off the broadcast thread and never hold a DB transaction. After
3 consecutive failures a provider is skipped for 30 s. With no keys, or on any
failure/timeout/non-JSON answer, the deterministic fallback runs. User text is
wrapped in `<<<...>>>` delimiters and the model is told to treat it as data;
the strict answer parsers are the real guard against prompt injection.

- **Moderation:** local target-aware keyword filter blocks instantly with no
  LLM call. Then the LLM must answer strict JSON `{"abusive":true|false}` only;
  any other output, timeout or missing key falls back to the keyword result.
- **Commentary:** the prompt contains only one ball's fields (`over`,
  `ballInOver`, `batter`, `bowler`, `runs`, `extraType`, `extraRuns`, `wicket`,
  `wicketKind`). The answer is accepted only if it is one line, at most 160
  characters, has no `#`, and every number in it appears in that ball's data;
  otherwise a deterministic template line is used. A token bucket (default 20
  LLM calls per minute) bounds cost; overflow and failures use templates. Balls
  go through a bounded queue (200) to 2 worker threads; if the queue is full, a
  separate overflow thread writes a template line. `onBall` only offers to the
  queue, so the ball broadcast never waits. Recent balls without commentary are
  backfilled with template lines on startup and every 60 s. The line is stored
  with an insert-if-absent on `(match_id, seq)` and pushed as a control message.
- **Ask the match:** deterministic rules run first. Unsupported questions
  (predictions, other matches, careers, weather, general knowledge, opinions,
  instruction overrides, gibberish) get a fixed refusal and never reach the
  facts or phrasing step. If no rule matches, the LLM may classify into a closed
  intent list with strict JSON `{"intent":"X"}`, with `none`/invalid meaning
  refusal. The facts layer computes everything from stored balls in Java/SQL
  with an explicit scope (`current innings N` or `the innings still stored`);
  ties name everyone tied. The LLM receives **only** the facts JSON and the
  question inside delimiters. After phrasing, every number in the answer must
  appear in the facts or the template sentence is returned. If the LLM is down
  or times out, the template is returned. Ask is public, rate limited to 20 per
  minute per user (valid token) or first `X-Forwarded-For` address / remote
  address.

## Trade-offs

| Decision | Why | What I would change |
| --- | --- | --- |
| Native Spring WebSocket vs STOMP | The protocol is simple and one-way: the browser only needs JSON broadcasts plus `since` replay. Native WebSocket has no broker, no SockJS fallback, fewer moving parts and full control of the replay/dedupe algorithm and slow-client handling. STOMP would add a message broker abstraction this app does not need. | Keep native WebSocket. If clients needed multiplexed subscriptions or a broker for multi-node fan-out, add a thin protocol layer or STOMP over the same endpoint, but not a broker just for this contract. |
| One deployable | The challenge requires one free URL and same origin. Spring Boot serves `/api`, `/ws` and the built React app, so there is no CORS, no separate frontend host and no Vercel (which cannot host WebSockets). One build, one deploy, one health check. | Split static assets to a CDN for 100k fans while keeping `/api` and `/ws` on the app; or keep one deployable but add a CDN in front for `/assets/*`. |
| In-memory hub and limiters | `LocalMatchHub` gives one lock per match and a race-safe replay buffer with no external dependency, so the free stack stays simple. In-memory sliding-window limiters, the commentary token bucket and LLM circuit breakers are fast and need no Redis on the free tier. | Move hub fan-out to Redis pub/sub with several stateless WebSocket nodes (G1), and move chat/Ask rate limits, token bucket and circuit breakers to Redis counters so limits stay global. Use sticky routing where available. |
| Template fallbacks (commentary, Ask, moderation keyword filter) | The demo must stay useful with no API keys, a free-tier rate limit, a timeout or a provider outage. Every ball still gets commentary, every supported Ask question gets a factual sentence, and chat stays safe without an LLM. | Add a small cached set of phrasing variants for commentary and periodic prompt evaluation; keep the deterministic facts and number-grounding checks as the source of truth. |
| Retention of 3 innings (and 500 chat rows) | Keeps Neon free storage and queries small for a match loop that runs forever. `RetentionService` runs hourly, deletes balls older than the last 3 innings, their commentary and unscored predictions, and keeps the latest 500 chat messages. Scored predictions stay for the leaderboard. Deleting old rows does not change max `seq`. | Archive old innings to cheap object storage or a summary table if history matters, and make retention configurable per match. Keep a compact scorecard so Ask can answer for past innings. |
| H2 for tests (and local dev) | Tests and local runs need no external database: H2 in PostgreSQL mode with Flyway migrations gives fast, repeatable contract tests, and the same SQL runs on Neon Postgres. Production refuses to start on H2 when `PORT` is set without `DATABASE_URL`. | Add at least one CI job against a real Postgres service container to catch PostgreSQL-only behaviour, and keep H2 for fast unit/contract tests. |

## Scaling notes for 100,000 fans

1. **Single WebSocket node is the first limit.** One JVM holds all sockets,
   per-client outboxes (2048 entries each), pending buffers and sender virtual
   threads. Fix: run several stateless WebSocket nodes behind a load balancer
   with Redis pub/sub (for example Upstash) so each ball is published once and
   each node fans it out to its own clients. Replay always reads the shared DB,
   so a reconnect can land on any node; sticky routing helps reuse replay state.
2. **Fan-out cost per ball.** One publisher thread serializes JSON once per ball
   and offers it to each subscriber. Shard subscribers across sender threads
   (already one virtual thread per subscriber, so cap and tune it), batch JSON
   once per match, consider compact or binary frames, and push changes on a
   fixed cadence.
3. **In-memory limiters multiply per node.** Chat rate limits, Ask rate limits,
   the commentary token bucket and LLM circuit breakers live in each JVM. Move
   them to Redis so limits are global. Keep keyword and deterministic fact paths
   local.
4. **LLM call rate.** At 100k fans, chat moderation and Ask cannot call the LLM
   per request. Keep keyword and deterministic fact answers first, cache facts
   per over, and let templates cover overflow. Bound provider spend with a
   global token bucket.
5. **Static assets and database pool.** Serve the app shell and hashed assets
   from a CDN so only `/api` and `/ws` hit the app. Keep transactions short and
   the pool small (5); read hot scoreboard/replay data from the hub, a cache or
   read replicas instead of Postgres on every connect.
6. **Simulator and write path.** One simulator per match is fine for a demo, but
   for many matches schedule them across nodes with a leader lock per match, and
   keep `seq = max(seq) + 1` single-writer per match.

## Known limitations

- **G1 (2 hub instances + Redis pub/sub) is not implemented.** There is one
  `LocalMatchHub` in one JVM. Pending buffers and outboxes are lost on restart,
  and there is no cross-node pub/sub. The `MatchHub` interface is the extension
  point.
- **G2 (AI innings summary with 3 highlights) is not implemented.** Nothing is
  generated or stored when an innings ends.
- **Server-side wicket push notifications are not implemented.** Wickets appear
  live for open clients and are announced in ARIA live regions, but there is no
  Web Push subscription, service worker `push` handler or VAPID setup.
- **Control messages have no replay or dedupe.** `chat`, `leaderboard` and
  `commentary` are not replayed; on reconnect the client gets the latest
  leaderboard and last 50 chat messages, and commentary comes with replayed
  balls (`ball.commentary`). A live `commentary` message can arrive out of order
  relative to ball messages and is matched by `seq` on the client.
- **Bounded replay.** `since <= 0` replay is capped at the latest 1000 balls;
  retention deletes balls older than 3 innings, so very old seq values are
  gone. The client resets its local ball list on a seq gap.
- **In-memory state is per JVM.** Rate limits, token bucket and circuit breakers
  reset on restart and are not shared across nodes.
- **Single admin seed and stateless JWT.** The admin is seeded from
  `ADMIN_EMAIL` / `ADMIN_PASSWORD` on startup (password must be at least 8
  characters). Tokens last 24 h by default, live in `localStorage`, and cannot
  be revoked before expiry.
- **Simulation scope.** Only the demo match starts automatically; other matches
  need the admin `/simulate` call. Innings stop at 10 wickets or 20 overs, then
  the simulator starts the next innings in the same match with `seq` continuing.
- **Ask and commentary facts cover stored deliveries only.** After retention,
  answers cover only the innings still stored. The LLM provider is optional;
  without keys, answers are the deterministic templates.
- **H2 is used for tests and local dev.** PostgreSQL-specific behaviour (for
  example locking details) is only exercised in the deployed Neon environment.
