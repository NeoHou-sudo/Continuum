# Force 100 Continuum test rounds. Loads DeepSeek key from .env.local for optional probe.
# Usage: powershell -File scripts/run-100-rounds.ps1 [-Rounds 100] [-Full]
param(
    [int]$Rounds = 100,
    [switch]$Full,
    [switch]$SkipDsProbe
)

$ErrorActionPreference = "Continue"
$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $Root

foreach ($envLocal in @((Join-Path $Root ".env"), (Join-Path $Root ".env.local"))) {
    if (Test-Path $envLocal) {
        Get-Content $envLocal | ForEach-Object {
            if ($_ -match '^\s*#' -or $_ -notmatch '=') { return }
            $k, $v = $_.Split('=', 2)
            Set-Item -Path "Env:$($k.Trim())" -Value $v.Trim()
        }
    }
}

$env:JAVA_HOME = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot" }
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
if (-not (Test-Path "X:\")) {
    subst X: $Root | Out-Null
}
Set-Location X:\

$outDir = Join-Path $Root "build\stress-100"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$summaryPath = Join-Path $outDir "summary.jsonl"
$finalPath = Join-Path $outDir "final.json"
$progressPath = Join-Path $outDir "progress.txt"
Remove-Item $summaryPath -ErrorAction SilentlyContinue

$gradleArgs = if ($Full) {
    @("test", "--no-daemon")
} else {
    @(
        "test", "--no-daemon",
        "--tests", "continuum.SelfEvolutionTest",
        "--tests", "continuum.EvalScoreTest",
        "--tests", "continuum.WorkflowTest",
        "--tests", "continuum.JudgeTest"
    )
}

$passed = 0
$failed = 0
$dsOk = 0
$dsFail = 0
$started = Get-Date

function Probe-DeepSeek {
    if ($SkipDsProbe) { return $true }
    if (-not $env:DEEPSEEK_API_KEY) { return $false }
    $body = @{
        model = $(if ($env:DEEPSEEK_MODEL) { $env:DEEPSEEK_MODEL } else { "deepseek-chat" })
        messages = @(@{ role = "user"; content = "Reply with exactly: PONG" })
        max_tokens = 8
        temperature = 0
    } | ConvertTo-Json -Depth 5
    $base = if ($env:DEEPSEEK_BASE_URL) { $env:DEEPSEEK_BASE_URL } else { "https://api.deepseek.com" }
    try {
        $resp = Invoke-RestMethod -Uri "$base/chat/completions" -Method Post -Headers @{
            Authorization = "Bearer $($env:DEEPSEEK_API_KEY)"
            "Content-Type" = "application/json"
        } -Body $body -TimeoutSec 60
        return ($resp.choices[0].message.content -match "PONG")
    } catch {
        return $false
    }
}

for ($i = 1; $i -le $Rounds; $i++) {
    $t0 = Get-Date
    $ds = Probe-DeepSeek
    if ($ds) { $dsOk++ } else { $dsFail++ }

    $log = Join-Path $outDir ("round-{0:D3}.log" -f $i)
    & .\gradlew.bat @gradleArgs *> $log
    $code = $LASTEXITCODE
    $sec = [math]::Round(((Get-Date) - $t0).TotalSeconds, 1)
    if ($code -eq 0) { $passed++ } else { $failed++ }

    $row = [ordered]@{
        round = $i
        exit_code = $code
        ok = ($code -eq 0)
        seconds = $sec
        deepseek_probe = $ds
        at = (Get-Date).ToString("o")
    }
    ($row | ConvertTo-Json -Compress) | Add-Content -Path $summaryPath -Encoding UTF8
    $line = "ROUND $i/$Rounds ok=$($code -eq 0) exit=$code sec=$sec ds=$ds passed=$passed failed=$failed"
    Set-Content -Path $progressPath -Value $line -Encoding UTF8
    Write-Output "AGENT_LOOP_TICK_continuum-stress100 {`"prompt`":`"100轮测试进度`",`"round`":$i,`"total`":$Rounds,`"passed`":$passed,`"failed`":$failed,`"ok`":$($code -eq 0)}"
    Write-Host $line
}

$final = [ordered]@{
    rounds = $Rounds
    passed = $passed
    failed = $failed
    deepseek_probe_ok = $dsOk
    deepseek_probe_fail = $dsFail
    elapsed_sec = [math]::Round(((Get-Date) - $started).TotalSeconds, 1)
    full_suite = [bool]$Full
    finished_at = (Get-Date).ToString("o")
    summary = $summaryPath
}
$final | ConvertTo-Json | Set-Content -Path $finalPath -Encoding UTF8
Write-Output "AGENT_LOOP_TICK_continuum-stress100 {`"prompt`":`"100轮测试完成`",`"done`":true,`"passed`":$passed,`"failed`":$failed}"
Write-Host "DONE passed=$passed failed=$failed final=$finalPath"
exit $(if ($failed -eq 0) { 0 } else { 1 })
