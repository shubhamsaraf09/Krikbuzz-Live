You are my senior full-stack engineer. We are building "Krikbuzz Live", a real-time
cricket match centre, for a hiring challenge. Work in phases, write tests, make small
meaningful git commits (conventional commits, no backdating). Ask before changing
architecture. After each phase: run tests, summarise, propose the commit message,
then review your own code for bugs vs this spec and list risks.
Explain key design decisions in 2-3 lines so I can defend them in an interview.

## HARD CONSTRAINTS
- Everything must deploy for FREE. No paid services.
- ONE deployable: Spring Boot serves the API, the WebSocket at /ws AND the built React
  app (static files from the jar, SPA fallback to index.html for non-/api, non-/ws
  paths). Same origin, so no CORS and no Vercel. The live link is this one URL.
- Must stay up unattended until 31 Jan. Public repo, no secrets in git, .env.example.

## Stack
- Backend: Spring Boot 3, Java 21, Spring Web, native Spring WebSocket (NOT STOMP),
  Spring Data JPA, Flyway, Postgres, JWT (Bearer), BCrypt, Bucket4j or in-memory limiter.
- Frontend: React + Vite + TypeScript, mobile-first, built into the Docker image.
- LLM: `LlmClient` interface; Groq primary, Gemini secondary, deterministic template
  fallback. All calls have a 2 s timeout and run off the broadcast thread.

## EXACT API CONTRACT (automated tests use this; do not rename or reshape)
GET  /api/health                      -> {"status":"ok"}  (public)
POST /api/auth/signup {email,password,name} -> {"token":"...","user":{...}}
POST /api/auth/login  {email,password}      -> {"token":"...","user":{...}}
Auth: Authorization: Bearer <token>
GET  /api/matches                     -> list of matches, must include id "demo"
GET  /api/matches/:id/balls?since=<seq> -> {"balls":[...]} every ball with seq > since,
                                         ascending. since defaults to 0.
WS   /ws?matchId=<id>&since=<seq>     -> every ball is JSON {"type":"ball","seq":<int>,...}
                                         seq strictly increasing per match.
POST /api/matches/:id/predictions {innings,over,bucket}  bucket in "0-5","6-10","11+"
GET  /api/matches/:id/leaderboard
POST /api/matches/:id/chat {text}
POST /api/matches/:id/ask {question}  -> {"answer":"..."}
POST /api/matches/:id/simulate        -> ADMIN ONLY (401 no token, 403 fan)
Status codes: 400 validation, 401 unauthenticated, 403 forbidden, 409 duplicate
prediction, 422 chat blocked by moderation, 429 chat rate limit.

## Requirements
M1 Auth/roles: roles fan and admin enforced on the server. Signup NEVER accepts a role
   from the body (always fan). Admin seeded from env vars ADMIN_EMAIL/ADMIN_PASSWORD.
M2 Live feed: every delivery stored with a per-match strictly increasing integer seq.
   Ball fields: seq, matchId, innings, over, ballInOver, batter, bowler, runs,
   extraType (none|wide|noball|bye|legbye), extraRuns, wicket(bool), wicketKind,
   legalBall(bool). Scoreboard: runs, wickets, overs (LEGAL balls only, e.g. 4.3),
   run rate. Exactly correct to the ball. Wides/no-balls are not legal balls.
M3 Realtime: fan-out to all clients of a match within 1 s. On connect with since=N, send
   all balls with seq>N in order BEFORE live ones. Race-safe: buffer live balls during
   replay, then flush deduped by seq. No gaps, no duplicates. Client reconnects
   automatically with its last seq and shows a "Reconnecting..." banner.
M4 Predictions: before each over, a fan predicts the runs bucket for the next over.
   Locked when that over starts (first ball bowled). One per fan per over (DB unique
   constraint on user+match+innings+over, return 409). Score after the over completes:
   10 for the right bucket, 3 for the adjacent bucket, else 0. Live leaderboard
   (also pushed over WS as {"type":"leaderboard"}).
M5 Chat: realtime per match over the same WS ({"type":"chat"}), rate limit 5 messages
   per 10 s per user (429), AI moderation blocks abuse with 422. If the LLM is down,
   fall back to a keyword filter.
M6a Commentary: one line per ball, generated ONLY from that ball's data, async via a
    bounded queue, never blocking the ball broadcast. Push {"type":"commentary",
    "seq":N,"text":"..."}. Drop or template-fallback if the queue is full or the LLM
    fails/times out. Store it so replays include it.
M6b Ask the match: classify the question into known intents (top scorer, wickets, run
    rate, score, over summary, etc.), compute facts with deterministic SQL/service
    code, give the LLM ONLY those facts, and have it phrase the answer. If no intent
    matches or the data cannot answer, reply that it can't answer. Never invent a
    number. If the LLM fails, return the templated fact sentence. Include tests with
    questions that MUST be refused (e.g. "Who will win the World Cup?").
M7 UI: responsive mobile-first; live scoreboard, ball-by-ball feed, predictions,
    leaderboard, fan chat, Ask box; loading, empty and error states; aria-labels, live
    regions for score updates, full keyboard navigation, visible focus.
G1 (if time) 2 hub instances + Redis pub/sub (Upstash). G2 (if time) AI innings summary
    with 3 highlights when an innings ends (facts computed in code).
Bonus (if time, in this order): voice Ask via the browser Web Speech API, PWA with
offline scorecard (service worker caching last scoreboard), wicket push notifications.

## Simulator
Match "demo" always live, >=1 ball every 3 s, loops forever (new innings, then a new
match; seq never resets). Seeded realistic distribution (dots, 1s, 2s, 4s, 6s, wickets,
wides, no-balls). On startup continue from max seq in the DB. Starts automatically on
boot with no admin action. /simulate (admin) can start/reset extra matches.

## Tests and docs
- Unit: scoreboard maths, legal-ball/over logic, prediction scoring and locking, rate
  limiter, replay ordering/dedupe, Ask refusals.
- Contract/integration tests for every endpoint above, including 401/403/409/422/429.
- Load script: 50 WS clients, measure per-ball latency, assert <1 s, plus a
  disconnect/reconnect replay check.
- README: architecture diagram, how replay works, how AI is grounded, what breaks first
  at 100,000 fans (single WS node; fix with multiple nodes + Redis pub/sub + batching),
  deploy steps, env vars, and a 3-line summary under 600 characters.

## DEPLOYMENT (free, do this by Day 3, not at the end)
1. Dockerfile, multi-stage: (a) node stage builds the frontend, (b) maven/gradle stage
   builds the jar with the frontend output copied into src/main/resources/static,
   (c) slim JRE 21 runtime. ENTRYPOINT with -Xmx350m -XX:+UseSerialGC, bind to $PORT.
2. Database: Neon free Postgres. Use the pooled connection string, sslmode=require.
   Flyway runs migrations on boot. Env var DATABASE_URL (convert to JDBC URL in config).
3. Render: new Web Service from the GitHub repo, runtime Docker, Free instance, health
   check path /api/health. Env vars: DATABASE_URL, JWT_SECRET, ADMIN_EMAIL,
   ADMIN_PASSWORD, GROQ_API_KEY, GEMINI_API_KEY. Frontend uses relative URLs and
   wss:// derived from window.location, so no config is needed.
4. Keep-alive: UptimeRobot HTTP monitor on https://<app>.onrender.com/api/health every
   5 minutes so Render never sleeps.
5. Provide a render.yaml and a DEPLOY.md with exact steps. Confirm WebSockets work on
   the deployed URL with wscat or the load script.
6. Post-deploy smoke script: curl /api/health, signup, login, GET /api/matches,
   GET balls?since=0, 403 on /simulate as fan.

## PHASES (I will say "go phase N")
1 Scaffold repo (backend/, frontend/), schema (users, matches, balls, predictions,
  chat_messages, commentary), health, auth, roles, admin seed, tests.
2 Ball model, scoreboard service, GET balls?since, simulator for "demo", unit tests.
3 WS hub, since-replay, race-safe buffering, reconnect test. Then Dockerfile and a
  first deploy to Render + Neon.
4 Predictions, locking, scoring, leaderboard.
5 Chat, rate limiter, moderation + fallback.
6 Async commentary + Ask the match with refusal tests.
7 React UI complete with a11y and reconnect banner.
8 Load test, README, DEPLOY.md, UptimeRobot, final smoke test, one bonus.

Start by proposing the folder structure and DB schema. Wait for my OK.
