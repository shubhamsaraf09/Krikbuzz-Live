# Krikbuzz Live

Real-time cricket match centre. One Spring Boot jar serves the REST API, the
native WebSocket at `/ws` and the React frontend on the same origin. Free stack:
Render (Docker), Neon Postgres, UptimeRobot keep-alive, Groq + Gemini with
template fallbacks.

**Summary (under 600 characters):**
Krikbuzz Live is a real-time cricket match centre. A Spring Boot 3 / Java 21 jar
serves the REST API, a native WebSocket at /ws and the built React UI on one
origin. Balls are stored with a per-match seq, replayed on reconnect with
race-safe buffering, and fanned out to clients. Fans predict over buckets, chat
with moderation, read async AI commentary and ask match questions grounded in a
deterministic fact layer. Free deploy: Render + Neon + UptimeRobot.

## Architecture

```
Browser (React + Vite, mobile-first)
   |  HTTP /api/*            WS /ws?matchId=&since=
   v                             v
Spring Boot 3 (Java 21, one jar)
   |- Auth (JWT Bearer, BCrypt, fan/admin)
   |- Simulator (demo match, 1 ball / ~2.5 s, resumes from max seq)
   |- Balls + Scoreboard (legal-ball maths, seq per match)
   |- Predictions + Leaderboard (locks, scoring, WS push)
   |- Chat (rate limit, keyword + LLM moderation)
   |- Commentary (bounded queue, 2 workers, LLM budget, templates)
   |- Ask (deterministic intents + fact service + grounded LLM phrasing)
   |- LocalMatchHub (per-match lock, replay buffer, per-client outbox)
   v
Neon Postgres (Hikari pool max 5, Flyway migrations on boot)
Groq / Gemini (2 s timeouts, circuit breaker, template fallback)
```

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
- **Ask:** deterministic intent rules run first. Unsupported questions
  (predictions, other matches, careers, weather, general knowledge, opinions,
  instruction overrides, gibberish) get a fixed refusal. Facts come only from
  stored balls in plain Java/SQL with the scope (`current innings 3` or `the
  innings still stored`) and ties name everyone tied. The LLM receives ONLY the
  facts JSON and the question inside delimiters; after phrasing, every number in
  the answer must appear in the facts or the template sentence is returned. If
  the LLM is down or times out, the template is returned.
- AI calls never run on the broadcast thread and never hold a DB transaction.

## UI

**Screens**

- **Live:** sticky score header (live dot, match title, innings, big score, overs,
  run rate), the This over chip strip and a ball-by-ball feed grouped by over with
  commentary lines. Empty, skeleton and connection-error states.
- **Predict + Leaderboard:** open over form (`Predict over N+1, innings I`) with
  three bucket radios, saved/locked/duplicate messages and the fan's own
  predictions. Top 10 leaderboard from the real table markup, with the signed-in
  fan highlighted.
- **Chat:** history from `GET /chat?limit=50` plus live WS messages, deduped by id
  with a compact name/time/text list. 500-character counter, Enter to send,
  Shift+Enter for a newline, rate-limit countdown and moderation message.
- **Ask:** question input, quick chips, answer card with a recorded-deliveries
  caption, pending skeleton, retry and 429 states. Voice input appears only when
  the browser has the Web Speech API.
- **Auth:** sign in / sign up dialog opened from the header. The session is stored
  in `localStorage` inside try/catch; any 401 clears it and reopens the panel.

**Design decisions**

- Layout is mobile first: sticky score header, fixed bottom tabs at 360 px, and at
  1024 px or wider two columns with the Predict, Leaderboard, Chat and Ask panels
  visible together in a right rail. Tokens follow `docs/DESIGN.md`: paper/surface,
  pitch green and ball red only, Barlow Condensed for scores and labels, Source
  Sans 3 for body, tabular numbers, 1 px rules and 2-3 px corners.
- The score is computed from replayed balls with the same legal-ball rules as the
  backend, so reconnect and retention gaps rebuild the innings without an error.
  The page announces only wickets and completed overs in its polite live region.
  Chat and leaderboard state are merged by id/seq so history, WS replay and
  optimistic responses never duplicate or reorder rows.

**Accessibility**

- Landmarks, skip link, 2 px green focus ring with offset, and 44 px minimum tap
  targets. Mobile tabs use the ARIA tabs pattern (tablist/tab/tabpanel, arrow keys,
  Home and End). Auth dialog traps focus, closes on Escape and returns focus to its
  trigger; field errors use `aria-describedby` and `role="alert"`.
- Chat uses a polite `role="log"`; score announcements are limited to wickets and
  over ends. Text/token pairs were checked at 4.5:1 or better in light and dark
  themes, and all motion is disabled under `prefers-reduced-motion`.

## What breaks first at 100,000 fans

1. **Single WebSocket node:** one JVM holds all sockets and outboxes. At 100k
   concurrent fans memory and CPU for per-client queues break first. Fix:
   multiple WS nodes behind a load balancer with Redis pub/sub (for example
   Upstash) so each node fans out to its own clients, mixed with client-side
   batching.
2. **Fan-out cost per ball:** one thread serializes and offers each ball to every
   subscriber. Batch JSON once per match and shard subscribers across sender
   threads; use binary/compact messages.
3. **Rate of LLM calls:** at 100k fans, chat moderation and Ask cannot call the
   LLM per request. Keep keyword/fact-first paths, cache facts, and raise queue
   and token-bucket limits carefully; templates cover the rest.
4. **Database pool (5 connections):** Neon free plan allows few connections.
   Keep short transactions (moderation runs outside transactions), read from
   the in-memory hub for live score, and move hot reads to a cache or read
   replicas if needed.

## Deploy

See [DEPLOY.md](DEPLOY.md) for exact Neon + Render + UptimeRobot steps. Copy
`.env.example` to `.env` locally and never commit real keys. Use
`scripts/smoke.sh` or `scripts/smoke.ps1` after deploy, and
`scripts/llm-check.ps1` to check each configured provider once (prints only the
HTTP status and the first 80 characters, never keys).

## Environment variables

| Key | Purpose |
| --- | --- |
| `DATABASE_URL` | Neon direct Postgres URL (`sslmode=require`) |
| `JWT_SECRET` | At least 32 random characters |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Seeded admin account |
| `GROQ_API_KEY`, `GEMINI_API_KEY` | Optional LLM keys |
| `GROQ_MODEL`, `GEMINI_MODEL` | Model names from env vars |
| `LLM_MODERATION_ORDER`, `LLM_ASK_ORDER`, `LLM_COMMENTARY_ORDER` | Provider order (defaults: `groq,gemini`; `groq,gemini`; `gemini,groq`) |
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
