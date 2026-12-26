# Krikbuzz Live

Real-time cricket match centre. One Spring Boot jar serves the REST API, the
native WebSocket at `/ws` and the React frontend on the same origin. Free stack:
Render (Docker), Neon Postgres, UptimeRobot keep-alive, Groq + Gemini with
template fallbacks.

**Summary (3 lines, under 600 characters):**
Krikbuzz Live is a real-time cricket match centre. One Spring Boot 3 / Java 21 jar serves the REST API, a native WebSocket at /ws and the built React UI on one origin.
Every ball is stored under a per-match seq and replayed race-safely on reconnect; fans predict over buckets, chat with moderation, read async AI commentary and ask grounded questions.
It deploys free on Render, Neon and UptimeRobot.

## Architecture

```mermaid
flowchart LR
  B["Browser: React + Vite PWA"] -->|"HTTPS /api/*"| S["Spring Boot 3 jar (Java 21)"]
  B -->|"WSS /ws?matchId&since"| S
  S --> A["Auth: JWT, BCrypt, fan/admin"]
  S --> F["Simulator: demo match, 1 ball / ~2.5 s"]
  S --> SC["Balls + scoreboard maths"]
  S --> P["Predictions + leaderboard"]
  S --> C["Chat: rate limit + moderation"]
  S --> CO["Commentary queue + Ask facts"]
  S --> H["LocalMatchHub: per-match lock, replay buffer"]
  S --> DB[("Neon Postgres: Flyway, pool 5")]
  S --> L["Groq / Gemini, 2 s timeout, template fallback"]
```

One deployable: the Docker multi-stage build compiles the frontend, copies it
into the jar's static resources, and Spring Boot serves `/api/*`, `/ws` and the
SPA fallback from the same origin. No CORS, no separate frontend host.

## How replay works

On `subscribe(matchId, since, ...)` one lock per match registers the subscriber
in replaying state before the DB read. Live balls published during replay go
into a bounded pending buffer. After the replay the buffer is merged in seq
order, skipping `seq <= lastSentSeq`, then the subscriber switches to live. A
client never gets a gap or a duplicate. If the outbox fills, the slow client is
closed and reconnects with its last seq. Commentary, chat and leaderboard
messages are control messages: they have no ball replay/dedupe path. Balls in
replay and `GET /api/matches/:id/balls?since=` include the stored `commentary`
when it exists and `null` otherwise.

The browser keeps its last seq, reconnects with exponential backoff (1 s to
15 s with jitter), shows a "Reconnecting. Showing balls up to #N" banner, and
drops a live socket that stays silent for 12 s so a dead TCP connection cannot
stall the feed. After each reconnect it fetches `/api/matches/:id/scoreboard`
once and prefers the server score when it differs from the derived one.

## How the AI is grounded

- **Moderation:** local target-aware keyword filter first (blocks instantly, no
  LLM call), then strict JSON `{"abusive":true|false}` from the LLM with a 2 s
  timeout. Failure, timeout or non-JSON falls back to the keyword result.
- **Commentary:** only one ball's fields (`over`, `ballInOver`, `batter`,
  `bowler`, `runs`, `extraType`, `extraRuns`, `wicket`, `wicketKind`) are in the
  prompt. The answer must be a single line, at most 160 characters, no hashtags,
  and every number in it must appear in that ball's data; otherwise a
  deterministic template line is used. A token bucket (default 20 LLM calls per
  minute) bounds cost; overflow and failures use templates. Balls go through a
  bounded queue (200) to 2 workers, so the ball broadcast never waits.
- **Ask the match:** deterministic intent rules run first. Unsupported questions
  (predictions, other matches, careers, weather, general knowledge, opinions,
  instruction overrides, gibberish) get a fixed refusal. The facts layer comes
  only from stored balls in plain Java/SQL with the scope (`current innings 3`
  or `the innings still stored`) and ties name everyone tied. The LLM receives
  ONLY the facts JSON and the question inside delimiters; after phrasing, every
  number in the answer must appear in the facts or the template sentence is
  returned. If the LLM is down or times out, the template is returned.
- AI calls never run on the broadcast thread and never hold a DB transaction.

## How predictions are locked and scored

Before each over starts a fan submits one prediction for the next over's runs
bucket (`0-5`, `6-10`, `11+`). A prediction locks when that over starts (its
first ball is stored): late attempts are rejected, and a DB unique constraint on
user + match + innings + over returns 409 for a duplicate. When the over
completes the scoring sweep awards 10 points for the exact bucket, 3 points for
an adjacent bucket (`0-5` next to `6-10`, `6-10` next to `11+`), and 0 otherwise.
The live leaderboard is served by `GET /api/matches/:id/leaderboard` and pushed
over the same WebSocket as `{"type":"leaderboard"}`.

## UI and PWA

Mobile-first React UI: sticky score header, This over strip, ball feed, Predict
+ Leaderboard rail, Chat and Ask panels, loading/empty/error states, ARIA live
regions for wickets and over ends, full keyboard navigation and visible focus.
Auth is a focus-trapped dialog; after sign-in focus moves to the Sign out
button. Tokens are paper/surface with pitch green and ball red only, per
`docs/DESIGN.md`.

The PWA has a web app manifest (`manifest.webmanifest`) and a hand-written
service worker (`sw.js`, no libraries). `/ws`, POST requests and auth calls are
never cached. Offline, the last cached scoreboard is shown with an "Offline.
Last updated HH:MM" note. The service worker is registered only in production
builds.

## Service worker strategy

Caches are versioned (`krikbuzz-shell-v2`, `krikbuzz-data-v2`). The shell cache
holds `/index.html`, the icons and the manifest, plus the hashed `/assets/*`
files. The data cache holds the last scoreboard and balls response per match;
both are network-first with a cache fallback.

- **Navigations and `/index.html`:** network-first with a 3 s timeout. The
  cached `index.html` is used only when the network fails or is offline, and the
  cached copy is updated on every successful response.
- **`/assets/*`:** cache-first. Vite gives these files a content hash in the
  name, so a file at a given URL never changes.
- **Favicon, icons and manifest:** stale-while-revalidate, so they refresh in
  the background.
- **Never cached:** `/ws`, POST requests and `/api/auth`.

Why `index.html` is network-first: each deploy changes the hashed JS and CSS
names. A cache-first `index.html` would point at old files that no longer exist
and show a blank page. The backend sends `Cache-Control: no-cache` for `/sw.js`,
`/index.html` and `/manifest.webmanifest`, and a one-year immutable cache for
hashed `/assets/**`. New service worker versions install in the background,
call `skipWaiting` and `clients.claim`, and delete old caches on activate. A
returning fan gets the new worker, then its next navigation fetches the fresh
`index.html` and the new asset names.

## What breaks first at 100,000 fans

1. **Single WebSocket node:** one JVM holds all sockets, per-client outboxes and
   sender work. At 100k concurrent fans memory and CPU for per-client queues
   break first. Fix: run several WebSocket nodes behind a load balancer with
   Redis pub/sub (for example Upstash) so each ball is published once and every
   node fans it out to its own clients. Use sticky routing at the load balancer
   where the platform supports it, so a reconnect lands on the node that holds
   its replay state; otherwise replay always reads the shared DB.
2. **Fan-out cost per ball:** one thread serializes and offers each ball to every
   subscriber. Batch JSON once per match, shard subscribers across sender
   threads, use compact/binary messages, and consider client-side batching.
3. **In-memory limiters:** the chat rate limiter, Ask rate limiter, commentary
   LLM token bucket and LLM circuit breaker live in each JVM. With several nodes
   limits multiply per node. Move the counters (and pub/sub for chat) to Redis
   so limits stay global, while keeping the keyword/fact-first paths fast.
4. **LLM call rate:** at 100k fans, chat moderation and Ask cannot call the LLM
   per request. Keep keyword and deterministic fact answers first, cache facts,
   and let templates cover overflow.
5. **Static assets and DB pool:** serve the built app shell and hashed assets
   from a CDN so only `/api` and `/ws` hit the app. Keep transactions short and
   the Neon pool small (5); hot live reads can come from the hub or a cache.

## Free-tier deployment

Everything runs free: Render Web Service (Docker, Free instance) serves the one
jar, Neon Free Postgres stores the data (Flyway migrates on boot), UptimeRobot
pings `/api/health` every 5 minutes so Render does not sleep, and Groq/Gemini
keys are optional (template and keyword fallbacks still work). Copy
`.env.example` to `.env` locally and set real values on Render; never commit
secrets. See [DEPLOY.md](DEPLOY.md) for exact Neon + Render + UptimeRobot steps.

## How to run tests

```bash
# Frontend unit and component tests (Vitest + Testing Library)
cd frontend && npm test
cd frontend && npm run build

# Backend unit and contract tests (Spring Boot + JUnit)
cd backend && ./mvnw test        # Windows: mvnw.cmd test

# Load test: 50 WebSocket clients, 30 balls, spread and reconnect replay check
cd scripts && npm install
node scripts/load-test.mjs https://<host>
```

The load script exits 1 when the max spread is not under 1000 ms, a client
misses or duplicates a seq, or a reconnected client does not receive every
missed ball in order. Post-deploy smoke scripts: `scripts/smoke.sh` (or
`scripts/smoke.ps1`) and `scripts/llm-check.ps1`.

## Environment variables

| Key | Purpose |
| --- | --- |
| `DATABASE_URL` | Neon direct Postgres URL (`sslmode=require`) |
| `JWT_SECRET` | At least 32 random characters |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Seeded admin account |
| `GROQ_API_KEY`, `GEMINI_API_KEY` | Optional LLM keys |
| `GROQ_MODEL`, `GEMINI_MODEL` | Model names from env vars |
| `LLM_MODERATION_ORDER`, `LLM_ASK_ORDER`, `LLM_COMMENTARY_ORDER` | Provider order |
| `COMMENTARY_LLM_CALLS_PER_MINUTE`, `COMMENTARY_QUEUE_CAPACITY`, `COMMENTARY_TIMEOUT_MS` | Commentary budget, queue and timeout |
| `ASK_RATE_LIMIT_MAX`, `ASK_RATE_LIMIT_WINDOW_MS`, `ASK_LLM_TIMEOUT_MS` | Ask rate limit and timeout |

## API contract (short)

- `GET /api/health` -> `{"status":"ok"}`
- `POST /api/auth/signup`, `POST /api/auth/login`
- `GET /api/matches`, `GET /api/matches/:id/balls?since=`, `GET /api/matches/:id/scoreboard`
- `WS /ws?matchId=<id>&since=<seq>`: balls `{"type":"ball","seq":...}`, plus
  `commentary`, `chat` and `leaderboard` control messages
- `GET /api/matches/:id/predictions/open`, `GET /api/matches/:id/predictions/mine`
  (token for mine), `POST /api/matches/:id/predictions`,
  `GET /api/matches/:id/leaderboard`
- `GET /api/matches/:id/chat?limit=50`, `POST /api/matches/:id/chat` (token, 429/422)
- `POST /api/matches/:id/ask {question}` -> `{"answer":"..."}` (public, 20/min
  per user or IP, 404 unknown match, 400 empty or over 300 characters, 429)
- `POST /api/matches/:id/simulate` (admin only)
