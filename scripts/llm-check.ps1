# Calls each configured LLM provider once with a trivial prompt.
# Prints only the provider name, HTTP status and the first 80 characters of the
# answer. API keys are read from environment variables and are never printed.
# Usage: powershell -ExecutionPolicy Bypass -File scripts/llm-check.ps1
$ErrorActionPreference = "Continue"

function Show-Answer([string]$provider, [int]$status, [string]$answer) {
    if ($null -eq $answer) { $answer = "" }
    $clean = ($answer -replace "\s+", " ").Trim()
    if ($clean.Length -gt 80) { $clean = $clean.Substring(0, 80) }
    Write-Host "$provider HTTP $status : $clean"
}

function Read-Field($obj, [string]$name) {
    if ($null -eq $obj) { return $null }
    $prop = $obj.PSObject.Properties[$name]
    if ($null -eq $prop) { return $null }
    return $prop.Value
}

$prompt = "Reply with the single word OK."

# Groq
$groqKey = $env:GROQ_API_KEY
if ([string]::IsNullOrWhiteSpace($groqKey)) {
    Write-Host "groq skipped: GROQ_API_KEY is not set"
} else {
    $groqModel = if ([string]::IsNullOrWhiteSpace($env:GROQ_MODEL)) { "llama-3.1-8b-instant" } else { $env:GROQ_MODEL }
    $groqUrl = "https://api.groq.com/openai/v1/chat/completions"
    $groqBody = @{
        model = $groqModel
        temperature = 0
        messages = @(
            @{ role = "user"; content = $prompt }
        )
    } | ConvertTo-Json -Depth 5
    $headers = @{ Authorization = "Bearer $groqKey" }
    try {
        $resp = Invoke-WebRequest -Uri $groqUrl -Method Post -Headers $headers `
            -ContentType "application/json" -Body $groqBody -UseBasicParsing -TimeoutSec 15
        $status = [int]$resp.StatusCode
        $json = $resp.Content | ConvertFrom-Json
        $answer = $null
        if ($json.choices -and $json.choices.Count -gt 0) {
            $answer = Read-Field $json.choices[0].message "content"
        }
        Show-Answer "groq" $status $answer
    } catch {
        $status = 0
        if ($_.Exception.Response) {
            try { $status = [int]$_.Exception.Response.StatusCode } catch { $status = 0 }
        }
        Show-Answer "groq" $status ""
    }
}

# Gemini
$geminiKey = $env:GEMINI_API_KEY
if ([string]::IsNullOrWhiteSpace($geminiKey)) {
    Write-Host "gemini skipped: GEMINI_API_KEY is not set"
} else {
    $geminiModel = if ([string]::IsNullOrWhiteSpace($env:GEMINI_MODEL)) { "gemini-2.0-flash" } else { $env:GEMINI_MODEL }
    $geminiUrl = "https://generativelanguage.googleapis.com/v1beta/models/$geminiModel`:generateContent"
    $geminiBody = @{
        contents = @(
            @{ role = "user"; parts = @(@{ text = $prompt }) }
        )
        generationConfig = @{ temperature = 0 }
    } | ConvertTo-Json -Depth 6
    $headers = @{ "x-goog-api-key" = $geminiKey }
    try {
        $resp = Invoke-WebRequest -Uri $geminiUrl -Method Post -Headers $headers `
            -ContentType "application/json" -Body $geminiBody -UseBasicParsing -TimeoutSec 15
        $status = [int]$resp.StatusCode
        $json = $resp.Content | ConvertFrom-Json
        $answer = $null
        if ($json.candidates -and $json.candidates.Count -gt 0) {
            $parts = Read-Field $json.candidates[0].content "parts"
            if ($parts -and $parts.Count -gt 0) {
                $answer = Read-Field $parts[0] "text"
            }
        }
        Show-Answer "gemini" $status $answer
    } catch {
        $status = 0
        if ($_.Exception.Response) {
            try { $status = [int]$_.Exception.Response.StatusCode } catch { $status = 0 }
        }
        Show-Answer "gemini" $status ""
    }
}
