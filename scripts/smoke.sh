#!/usr/bin/env bash
# Post-deploy smoke test for Krikbuzz Live.
# Usage: bash scripts/smoke.sh [base-url]
# Default base URL: $BASE_URL or http://localhost:8080
set -euo pipefail

BASE_URL="${1:-${BASE_URL:-http://localhost:8080}}"
BASE_URL="${BASE_URL%/}"
EMAIL="smoke-$(date +%s)-$$@test.local"
PASSWORD="SmokePass123!"
FAILED=0

pass() { echo "PASS: $1"; }
fail() { echo "FAIL: $1" >&2; FAILED=1; }

json_field() {
  # json_field <json> <field> -> first string value of "field"
  printf '%s' "$1" | sed -n "s/.*\"$2\":\"\([^\"]*\)\".*/\1/p" | head -n 1
}

# 1. Health
HEALTH="$(curl -fsS "$BASE_URL/api/health" || true)"
if printf '%s' "$HEALTH" | grep -q '"status"[[:space:]]*:[[:space:]]*"ok"'; then
  pass "GET /api/health"
else
  fail "GET /api/health -> $HEALTH"
fi

# 2. Signup
SIGNUP="$(curl -sS -X POST "$BASE_URL/api/auth/signup" \
  -H 'Content-Type: application/json' \
  -d "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\",\"name\":\"Smoke Fan\"}" || true)"
SIGNUP_TOKEN="$(json_field "$SIGNUP" token)"
if [ -n "$SIGNUP_TOKEN" ]; then
  pass "POST /api/auth/signup"
else
  fail "POST /api/auth/signup -> $SIGNUP"
fi

# 3. Login
LOGIN="$(curl -sS -X POST "$BASE_URL/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\"}" || true)"
LOGIN_TOKEN="$(json_field "$LOGIN" token)"
if [ -n "$LOGIN_TOKEN" ]; then
  pass "POST /api/auth/login"
else
  fail "POST /api/auth/login -> $LOGIN"
fi

# 4. Matches includes demo
MATCHES="$(curl -fsS "$BASE_URL/api/matches" || true)"
if printf '%s' "$MATCHES" | grep -q '"id"[[:space:]]*:[[:space:]]*"demo"'; then
  pass "GET /api/matches includes demo"
else
  fail "GET /api/matches -> $MATCHES"
fi

# 5. Balls since=0
BALLS="$(curl -fsS "$BASE_URL/api/matches/demo/balls?since=0" || true)"
if printf '%s' "$BALLS" | grep -q '"balls"[[:space:]]*:[[:space:]]*\['; then
  pass "GET /api/matches/demo/balls?since=0"
else
  fail "GET /api/matches/demo/balls?since=0 -> $BALLS"
fi

# 6. Simulate as fan -> 403
SIM_CODE="$(curl -sS -o /dev/null -w '%{http_code}' -X POST \
  -H "Authorization: Bearer $LOGIN_TOKEN" \
  "$BASE_URL/api/matches/demo/simulate" || true)"
if [ "$SIM_CODE" = "403" ]; then
  pass "POST /api/matches/demo/simulate as fan returns 403"
else
  fail "POST /api/matches/demo/simulate as fan -> $SIM_CODE (expected 403)"
fi

if [ "$FAILED" -ne 0 ]; then
  echo "Smoke test FAILED" >&2
  exit 1
fi
echo "Smoke test PASSED for $BASE_URL"
