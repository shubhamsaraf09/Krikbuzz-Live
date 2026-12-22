# Post-deploy smoke test for Krikbuzz Live.
# Usage: powershell -ExecutionPolicy Bypass -File scripts/smoke.ps1 [-BaseUrl https://app.onrender.com]
param(
    [string]$BaseUrl = $(if ($env:BASE_URL) { $env:BASE_URL } else { "http://localhost:8080" })
)

$ErrorActionPreference = "Stop"
$BaseUrl = $BaseUrl.TrimEnd("/")
$email = "smoke-$(Get-Date -UFormat %s)-$PID@test.local"
$password = "SmokePass123!"
$failed = $false

function Pass($msg) { Write-Host "PASS: $msg" }
function Fail($msg) { Write-Host "FAIL: $msg" -ForegroundColor Red; $script:failed = $true }

# 1. Health
try {
    $health = Invoke-RestMethod -Uri "$BaseUrl/api/health" -Method Get
    if ($health.status -eq "ok") { Pass "GET /api/health" }
    else { Fail "GET /api/health -> $($health | ConvertTo-Json -Compress)" }
} catch {
    Fail "GET /api/health -> $($_.Exception.Message)"
}

# 2. Signup
$signup = $null
try {
    $body = @{ email = $email; password = $password; name = "Smoke Fan" } | ConvertTo-Json
    $signup = Invoke-RestMethod -Uri "$BaseUrl/api/auth/signup" -Method Post `
        -ContentType "application/json" -Body $body
    if ($signup.token) { Pass "POST /api/auth/signup" }
    else { Fail "POST /api/auth/signup -> no token" }
} catch {
    Fail "POST /api/auth/signup -> $($_.Exception.Message)"
}

# 3. Login
$login = $null
try {
    $body = @{ email = $email; password = $password } | ConvertTo-Json
    $login = Invoke-RestMethod -Uri "$BaseUrl/api/auth/login" -Method Post `
        -ContentType "application/json" -Body $body
    if ($login.token) { Pass "POST /api/auth/login" }
    else { Fail "POST /api/auth/login -> no token" }
} catch {
    Fail "POST /api/auth/login -> $($_.Exception.Message)"
}

# 4. Matches includes demo
try {
    $matches = @(Invoke-RestMethod -Uri "$BaseUrl/api/matches" -Method Get)
    $demo = $matches | Where-Object { $_.id -eq "demo" }
    if ($demo) { Pass "GET /api/matches includes demo" }
    else { Fail "GET /api/matches -> no demo match" }
} catch {
    Fail "GET /api/matches -> $($_.Exception.Message)"
}

# 5. Balls since=0
try {
    $balls = Invoke-RestMethod -Uri "$BaseUrl/api/matches/demo/balls?since=0" -Method Get
    if ($null -ne $balls.balls) { Pass "GET /api/matches/demo/balls?since=0" }
    else { Fail "GET /api/matches/demo/balls?since=0 -> no balls field" }
} catch {
    Fail "GET /api/matches/demo/balls?since=0 -> $($_.Exception.Message)"
}

# 6. Simulate as fan -> 403
try {
    $headers = @{ Authorization = "Bearer $($login.token)" }
    Invoke-WebRequest -Uri "$BaseUrl/api/matches/demo/simulate" -Method Post `
        -Headers $headers -UseBasicParsing | Out-Null
    Fail "POST /api/matches/demo/simulate as fan -> expected 403, got success"
} catch {
    $code = 0
    if ($_.Exception.Response) {
        $code = [int]$_.Exception.Response.StatusCode
    }
    if ($code -eq 403) { Pass "POST /api/matches/demo/simulate as fan returns 403" }
    else { Fail "POST /api/matches/demo/simulate as fan -> $code (expected 403)" }
}

if ($failed) {
    Write-Host "Smoke test FAILED" -ForegroundColor Red
    exit 1
}
Write-Host "Smoke test PASSED for $BaseUrl"
