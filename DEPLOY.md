# Deploy Krikbuzz Live (Neon + Render + UptimeRobot, all free)

One Render web service runs everything: the REST API, the WebSocket at `/ws`,
and the built React app on the same origin. No CORS, no separate frontend host.

## 1. Neon Postgres (free)

1. Create a project at <https://neon.tech> (free plan).
2. Open **Connect** and copy the **DIRECT** connection string. It looks like
   `postgresql://user:password@ep-xxx.us-east-2.aws.neon.tech/neondb?sslmode=require`.
3. **Do not copy the pooled string** (the host containing `-pooler`).
   Reason: Flyway runs migrations on startup and needs a direct session
   connection. The app's HikariCP pool is capped at 5 connections
   (`maximumPoolSize(5)` in `DataSourceConfig`), so the direct connection stays
   well inside the Neon free limits.
4. Keep this string for the `DATABASE_URL` variable in step 2.

The app converts `postgresql://` to a JDBC URL itself (see `DataSourceConfig`).
Schema tables are created by Flyway (`backend/src/main/resources/db/migration`)
on boot, including the seeded `demo` match.

## 2. Render web service (free)

1. Push this repo to GitHub (public).
2. In Render: **New > Blueprint**, pick the repo. Render reads `render.yaml`
   and creates the Docker web service on the free plan with health check
   `/api/health`.
   (Manual alternative: **New > Web Service**, runtime **Docker**, plan **Free**,
   health check path `/api/health`.)
3. Set the environment variables in the Render dashboard:

   | Key | Value |
   | --- | --- |
   | `DATABASE_URL` | Neon **DIRECT** connection string from step 1 |
   | `JWT_SECRET` | At least 32 random characters (Render can generate it) |
   | `ADMIN_EMAIL` | Your admin login email |
   | `ADMIN_PASSWORD` | Strong password (8+ characters) |
   | `GROQ_API_KEY` | Optional (AI features fall back if empty) |
   | `GEMINI_API_KEY` | Optional |
   | `GROQ_MODEL` | Optional (default `llama-3.1-8b-instant`) |
   | `GEMINI_MODEL` | Optional (default `gemini-2.0-flash`) |
   | `LLM_MODERATION_ORDER` | Optional (default `groq,gemini`) |
   | `LLM_ASK_ORDER` | Optional (default `groq,gemini`) |
   | `LLM_COMMENTARY_ORDER` | Optional (default `gemini,groq`) |
   | `COMMENTARY_LLM_CALLS_PER_MINUTE` | Optional (default `20`; templates cover the rest) |
   | `COMMENTARY_QUEUE_CAPACITY` | Optional (default `200`) |
   | `COMMENTARY_TIMEOUT_MS` | Optional (default `2000`) |
   | `ASK_RATE_LIMIT_MAX` | Optional (default `20` per minute per user or IP) |
   | `ASK_LLM_TIMEOUT_MS` | Optional (default `2000`) |

   Do not set `PORT`; Render provides it and the app binds to `$PORT`.
   No frontend URL config is needed: the app uses relative URLs and derives
   `wss://` from `window.location`.
4. Deploy and wait for the first build. The multi-stage `Dockerfile` builds the
   frontend with `node:22`, copies `dist` into the jar as static files, builds
   the jar with `-DskipTests`, and runs it on a slim JRE 21 with
   `-Xmx350m -XX:+UseSerialGC`.
5. Open `https://<your-app>.onrender.com/api/health` -> `{"status":"ok"}`.
   Open `https://<your-app>.onrender.com/` -> the minimal page shows the latest
   seq arriving over the WebSocket.

## 3. UptimeRobot keep-alive (free)

1. Create a free account at <https://uptimerobot.com>.
2. **Add New Monitor**: type **HTTP(s)**, URL
   `https://<your-app>.onrender.com/api/health`, interval **5 minutes**.
3. Save. This pings the service often enough that the Render free instance
   does not sleep.

## 4. Smoke test the deployed URL

Use the smoke script with your Render URL:

```bash
# Git Bash / Linux / macOS
bash scripts/smoke.sh https://<your-app>.onrender.com

# PowerShell
powershell -ExecutionPolicy Bypass -File scripts/smoke.ps1 -BaseUrl https://<your-app>.onrender.com
```

It checks `/api/health`, signup, login, `GET /api/matches` (contains `demo`),
`GET /api/matches/demo/balls?since=0`, and that `POST /api/matches/demo/simulate`
returns 403 for a fan token.

## 5. Check WebSockets on the deployed URL

```bash
npx wscat -c "wss://<your-app>.onrender.com/ws?matchId=demo&since=0"
```

You should see JSON lines with `"type":"ball"` and increasing `seq`. A ping
frame is sent every 25 seconds when idle.

## AI checks and grounding

Run the provider check locally or from PowerShell in the repo root. It calls
each configured provider once with a trivial prompt and prints only the HTTP
status and the first 80 characters of the answer. API keys are never printed.

```powershell
powershell -ExecutionPolicy Bypass -File scripts/llm-check.ps1
```

- **Commentary:** async bounded queue (200), 2 workers, token bucket default 20
  LLM calls per minute, 2 s timeout, template fallback. Every ball gets a line.
- **Ask:** `POST /api/matches/:id/ask {question}` is public (optional token),
  returns `{"answer":"..."}`, rate limited to 20 per minute per user or IP.
  Unsupported questions get a fixed refusal; facts come only from stored balls.
- **Fallbacks:** with no keys or when the LLM fails/times out, templates and
  keyword moderation still work. Tests use fake clients and no network.

## Notes

- **Neon direct vs pooled:** use the direct string (no `-pooler`) for
  `DATABASE_URL`. The app pool is at most 5 connections.
- **Secrets:** keep real values in Render env vars only; `.env.example` has
  placeholders. `.env` is gitignored.
- **Local run:** `cd backend && mvn spring-boot:run` with no `DATABASE_URL`
  uses in-memory H2 (not production). Tests always use H2.
