# 100-round Continuum self-evolution sweep (harness2-style protocol):
#   refine (Propose-Probe-Compose) -> blind select -> judge (+ bases) -> gold verify / uplift
# Uses DeepSeek when DEEPSEEK_API_KEY is in .env / .env.local.
param(
    [int]$Rounds = 100,
    [int]$K = 1,
    [ValidateSet("deepseek", "demo", "auto")]
    [string]$Proposer = "deepseek"
)

$ErrorActionPreference = "Continue"
$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $Root

foreach ($envFile in @((Join-Path $Root ".env"), (Join-Path $Root ".env.local"))) {
    if (Test-Path $envFile) {
        Get-Content $envFile | ForEach-Object {
            if ($_ -match '^\s*#' -or $_ -notmatch '=') { return }
            $k, $v = $_.Split('=', 2)
            Set-Item -Path "Env:$($k.Trim())" -Value $v.Trim()
        }
    }
}

$env:JAVA_HOME = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot" }
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
if (-not (Test-Path "X:\")) { subst X: $Root | Out-Null }
Set-Location X:\

$out = Join-Path $Root "build\sweep100"
New-Item -ItemType Directory -Force -Path $out | Out-Null

Write-Host "SELF_EVO_SWEEP rounds=$Rounds k=$K proposer=$Proposer out=$out"
# Prefer the dedicated JavaExec (loads .env in doFirst). For custom rounds, call SweepMain directly after classes.
& .\gradlew.bat -q classes
$cp = & .\gradlew.bat -q printTestClasspath 2>$null
# Build runtime classpath via Gradle application helper
$runCp = (Get-ChildItem ".\build\libs\*.jar" -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
& .\gradlew.bat -q jar
$jar = (Get-ChildItem ".\build\libs\Continuum-*.jar" | Select-Object -First 1).FullName
$gson = (Get-ChildItem "$env:USERPROFILE\.gradle\caches\modules-2\files-2.1\com.google.code.gson\gson\2.11.0" -Recurse -Filter gson-2.11.0.jar | Select-Object -First 1).FullName
$stdlib = (Get-ChildItem "$env:USERPROFILE\.gradle\caches\modules-2\files-2.1\org.jetbrains.kotlin\kotlin-stdlib\2.0.21" -Recurse -Filter kotlin-stdlib-2.0.21.jar | Select-Object -First 1).FullName
$annotations = (Get-ChildItem "$env:USERPROFILE\.gradle\caches\modules-2\files-2.1\org.jetbrains\annotations" -Recurse -Filter annotations-*.jar | Select-Object -First 1).FullName
$cpAll = @($jar, $gson, $stdlib, $annotations) -join ";"
& java -cp $cpAll continuum.cli.SweepMainKt --rounds $Rounds --output $out --k $K --proposer $Proposer --force
$code = $LASTEXITCODE
Write-Host "SELF_EVO_SWEEP_EXIT=$code"
exit $code
