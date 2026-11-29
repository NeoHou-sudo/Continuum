<p align="center">
  <img src="docs/assets/continuum-mark.svg" alt="Continuum" width="96" height="96" />
</p>

<h1 align="center">Continuum</h1>

<p align="center">
  <strong>Recursive agent harnessing on the JVM</strong><br/>
  Keep the model weights fixed. Improve everything around it.<br/>
  Grow a domain library from evidence — not guesses.
</p>

<p align="center">
  <a href="README.md">English</a> ·
  <a href="docs/i18n/README.zh-CN.md">简体中文</a> ·
  <a href="docs/i18n/README.ja.md">日本語</a> ·
  <a href="docs/i18n/README.ko.md">한국어</a> ·
  <a href="docs/i18n/README.es.md">Español</a> ·
  <a href="docs/i18n/README.fr.md">Français</a> ·
  <a href="docs/i18n/README.de.md">Deutsch</a> ·
  <a href="docs/i18n/README.pt-BR.md">Português</a>
</p>

<p align="center">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white" />
  <img alt="JDK" src="https://img.shields.io/badge/JDK-21+-orange?logo=openjdk&logoColor=white" />
  <img alt="Gradle" src="https://img.shields.io/badge/Gradle-8.10-02303A?logo=gradle&logoColor=white" />
  <img alt="License" src="https://img.shields.io/badge/License-Apache%202.0-blue.svg" />
  <img alt="Demo uplift" src="https://img.shields.io/badge/demo%20uplift-%2B100%20pt-brightgreen" />
  <img alt="Self-evo" src="https://img.shields.io/badge/self--evo%20100%2F100-pass-success" />
</p>

---

A **harness** is everything around a model that turns it into an agent —
prompts, tools, memory, skills, scripts, and orchestration.
**Harnessing** is improving that system **without retraining weights**.

**Continuum** is a portable Kotlin JVM library + CLI for **two-level recursive harnessing**:

| Level | What happens |
| --- | --- |
| **Task-level** | **Propose → Probe → Compose** — edit the harness, probe the same task, compose a refined harness from behavioral contrast (**no ground-truth inside the loop**) |
| **Harnessing-level** | After blind selection & reflection, store the adopted harness + evidence-backed lessons in a **per-domain library** for later tasks |

Parallel (`agg`) and sequential (`seq`) modes share the budget invariant **R = 4k** rollouts and **P = 3k** proposer sessions.

## Why Continuum

<table>
<tr>
<td width="50%">

**Weights stay frozen**<br/>
Optimize the shell around the model — the part that actually ships in production agents.

</td>
<td width="50%">

**Evidence, not vibes**<br/>
Selection is blind. Judging is post-selection. Failed judges stay unscored (never coerced to zero).

</td>
</tr>
<tr>
<td width="50%">

**Deterministic proof**<br/>
`./gradlew runDemo && ./gradlew runReport` — no cloud keys required to prove +100 pt uplift.

</td>
<td width="50%">

**Live proposers when you want them**<br/>
DeepSeek / OpenCode / Codex surfaces plug into the same core loop.

</td>
</tr>
</table>

## Architecture

```mermaid
flowchart TB
  subgraph Task["Task-level recursion (budget k)"]
    B[Base rollouts] --> P[Propose]
    P --> Pr[Probe]
    Pr --> C[Compose]
    C --> S[Blind select]
  end

  S --> R[Reflection]

  subgraph Harnessing["Harnessing-level recursion"]
    R --> L[(Domain library)]
    L --> E[EXPERIENCE.md + adopted harness]
    E -.->|later tasks in-domain| P
  end

  S --> J[Judge + Report]
  J --> G[Gold scorecard / uplift]
```

```mermaid
flowchart LR
  subgraph Parallel["Parallel (agg) — explore wider"]
    direction TB
    A1[k general candidates] --- A2[k domain candidates]
    A2 --> A3[Compose k refinements]
  end

  subgraph Sequential["Sequential (seq) — refine deeper"]
    direction TB
    B1[Step 1] --> B2[Step 2] --> B3[Step k]
  end
```

| Mode | Behavior |
| --- | --- |
| `k = 1` | One Propose–Probe–Compose step, then reflection |
| `parallel` (`agg`) | Explore invariant + domain candidates, then compose |
| `sequential` (`seq`) | Carry harness + evidence through successive steps |

## Contents

- [Quick start](#quick-start)
- [Architecture](#architecture)
- [Self-evolution eval](#self-evolution-eval)
- [100-round sweep](#100-round-sweep)
- [Project layout](#project-layout)
- [CLI reference](#cli-reference)
- [Roadmap](#roadmap)
- [Languages](#languages)
- [Contributing](#contributing)
- [License](#license)

## Quick start

**Requirements:** JDK 21+, Python 3.x on `PATH` (demo runs `scripts/summarize.py`).

```bash
# Linux / macOS
./gradlew test
./gradlew runDemo
./gradlew runReport
```

```powershell
# Windows (if Unicode paths break the test classloader, subst a drive letter)
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat test
.\gradlew.bat runDemo
.\gradlew.bat runReport
```

`runReport` depends on `runDemo`, then judges selections, scores the baseline
(`--bases`), prints uplift, and verifies against
[`eval/demo_gold.json`](src/main/resources/eval/demo_gold.json).

| Cell | Mean score |
| --- | ---: |
| Baseline (base harness) | **0.00%** |
| Refined (adopted harness) | **100.00%** |
| **Uplift** | **+100 pt** |

## Self-evolution eval

Continuum ships a portable ledger demo (signed amounts). The base script sums
positive rows only; proposers drop that filter; selection picks the signed
total; the judge grades `Total:` against gold.

**Protocol:** `refine → blind-select → judge → report (+ bases) → gold verify`

```bash
./gradlew test --tests continuum.SelfEvolutionTest --tests continuum.EvalScoreTest
./gradlew runReport
# → judged.json, base_judged.json, eval_scorecard.json
```

## 100-round sweep

Force a DeepSeek-backed self-evolution sweep (optional — needs `DEEPSEEK_API_KEY` in `.env`):

```bash
./gradlew runSweep100
# → build/sweep100/progress.json, rounds.jsonl, round-001 … round-100
```

Validated locally: **100/100 ok**, **0 failed**, **+100 pt uplift** every round.

## Project layout

```text
src/main/kotlin/continuum/
  core/          # tree · ledger · recursion · schedule · selection · library · judge · report · gold
  substrate/     # OpenCode · Codex · DeepSeek proposers
  cli/           # continuum-demo · continuum-report · sweep
  Demo.kt        # deterministic adapter + proposer + scorer
src/main/resources/eval/
  demo_gold.json # portable score targets
docs/
  i18n/          # localized README editions
  assets/        # brand mark
```

## CLI reference

```bash
# Demo (both modes by default)
./gradlew run --args="--output builds/demo --k 1 --mode both"

# Report + baseline + gold verify
./gradlew runReport

# Optional DeepSeek 100-round sweep
./gradlew runSweep100
```

| Task | Purpose |
| --- | --- |
| `test` | Full portable suite |
| `runDemo` | Refine demo ledgers (`k=1`) |
| `runReport` | Judge, baseline, uplift, gold verify |
| `runSweep100` | Force 100-round self-evo (DeepSeek if keyed) |

## Roadmap

- [x] Propose–Probe–Compose core + library growth
- [x] Deterministic demo + gold scorecard (+100 pt uplift)
- [x] Judge / report CLI with `--bases` and `--verify-gold`
- [x] DeepSeek proposer + 100-round sweep CLI
- [ ] Live OpenCode / Codex proposers
- [ ] JobBench / LAB / WorkBuddy adapters
- [ ] Install / preflight tooling

## Languages

Full README editions live under [`docs/i18n/`](docs/i18n/README.md):

| | |
| --- | --- |
| [English](README.md) | [简体中文](docs/i18n/README.zh-CN.md) |
| [日本語](docs/i18n/README.ja.md) | [한국어](docs/i18n/README.ko.md) |
| [Español](docs/i18n/README.es.md) | [Français](docs/i18n/README.fr.md) |
| [Deutsch](docs/i18n/README.de.md) | [Português (Brasil)](docs/i18n/README.pt-BR.md) |

## Contributing

Issues and PRs are welcome. Keep changes focused; add or extend tests for
behavior that should stay green (`./gradlew test`). When you change user-facing
docs, update **all** language editions in the same PR when practical — see
[docs/i18n/README.md](docs/i18n/README.md).

## License

Licensed under the [Apache License 2.0](LICENSE).
