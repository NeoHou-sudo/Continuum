# Continuum

Kotlin JVM port of [Harness²](https://github.com/google-research/harness2) recursive agent harnessing.

Project name follows the parent directory: **Continuum**.

## Requirements

- JDK 21+
- Python 3.x on `PATH` (demo adapter executes `scripts/summarize.py`)

## Build & test

On Windows, if the Unicode path breaks the test classloader, use a drive subst:

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
subst X: "c:\代码\开源项目\Continuum"
X:
.\gradlew.bat test
.\gradlew.bat runDemo
# or: .\gradlew.bat run --args="--output builds/demo --k 1"
```

## Layout

- `src/main/kotlin/continuum/core/` — method core (tree, ledger, recursion, schedule, selection, library, judge, report, …)
- `src/main/kotlin/continuum/substrate/` — OpenCode surface
- `src/main/kotlin/continuum/cli/` — `continuum-demo` entrypoint
- `src/main/kotlin/continuum/Demo.kt` — local ledger demo adapter/proposer
- `src/test/kotlin/continuum/` — portable regressions vs `harness2/tests`
- `harness2/` — upstream Python reference (read-only for parity)

## Status

Portable core + demo path is green (**44 tests**): budget/selection/library, recursion, schedule/resume, judge/report, Codex+OpenCode surfaces, dotenv/scrubEnv, stale-selection clearing, library-add failure USD preservation, CLI demo/report/help (`gradlew runDemo`, `gradlew runReport`).

Still deferred vs full harness2 (needs external deps): real OpenCode/Codex proposers, JobBench/LAB/WorkBuddy adapters, install/preflight.
