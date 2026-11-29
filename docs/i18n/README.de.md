<p align="center">
  <img src="../assets/continuum-mark.svg" alt="Continuum" width="96" height="96" />
</p>

<h1 align="center">Continuum</h1>

<p align="center">
  <strong>Rekursives Agent-Harnessing auf der JVM</strong><br/>
  Modellgewichte bleiben fest. Verbessern Sie alles darum herum.<br/>
  Bauen Sie eine Domain-Bibliothek aus Evidenz auf.
</p>

<p align="center">
  <a href="../../README.md">English</a> ·
  <a href="README.zh-CN.md">简体中文</a> ·
  <a href="README.ja.md">日本語</a> ·
  <a href="README.ko.md">한국어</a> ·
  <a href="README.es.md">Español</a> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.pt-BR.md">Português</a>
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

Ein **Harness** ist alles rund um ein Modell, das es zum Agenten macht.
**Harnessing** bedeutet, dieses System zu verbessern — **ohne Gewichte neu zu trainieren**.

**Continuum** ist eine portable Kotlin-JVM-Bibliothek + CLI mit **zwei Rekursionsstufen**:

| Stufe | Was passiert |
| --- | --- |
| **Task-Ebene** | **Propose → Probe → Compose** — Harness editieren, dieselbe Aufgabe prüfen, aus Verhaltenskontrast verfeinern (**kein Ground-Truth in der Schleife**) |
| **Harnessing-Ebene** | Nach Blindauswahl & Reflexion: adoptiertes Harness + evidenzgestützte Lessons in einer **Domain-Bibliothek** speichern |

Parallel (`agg`) und sequentiell (`seq`) teilen das Budget **R = 4k** Rollouts / **P = 3k** Proposer-Sitzungen.

## Warum Continuum

<table>
<tr>
<td width="50%">

**Gewichte eingefroren**<br/>
Optimieren Sie die Schicht, die wirklich in Produktion geht.

</td>
<td width="50%">

**Evidenz statt Bauchgefühl**<br/>
Blindauswahl. Bewertung erst danach. Fehlgeschlagene Judges werden nie auf null gezwungen.

</td>
</tr>
<tr>
<td width="50%">

**Deterministischer Beweis**<br/>
`runDemo` + `runReport` zeigen **+100 pt** ohne Cloud-Keys.

</td>
<td width="50%">

**Austauschbare Proposer**<br/>
DeepSeek / OpenCode / Codex am gleichen Kern.

</td>
</tr>
</table>

## Architektur

```mermaid
flowchart TB
  subgraph Task["Task-Rekursion (Budget k)"]
    B[Base rollouts] --> P[Propose]
    P --> Pr[Probe]
    Pr --> C[Compose]
    C --> S[Blindauswahl]
  end

  S --> R[Reflexion]

  subgraph Harnessing["Harnessing-Rekursion"]
    R --> L[(Domain-Bibliothek)]
    L --> E[EXPERIENCE.md + adoptiertes Harness]
    E -.->|spätere Domain-Tasks| P
  end

  S --> J[Judge + Report]
  J --> G[Gold-Scorecard / Uplift]
```

```mermaid
flowchart LR
  subgraph Parallel["Parallel agg — breiter explorieren"]
    direction TB
    A1[k allgemeine Kandidaten] --- A2[k Domain-Kandidaten]
    A2 --> A3[k Kompositionen]
  end

  subgraph Sequential["Sequentiell seq — tiefer verfeinern"]
    direction TB
    B1[Schritt 1] --> B2[Schritt 2] --> B3[Schritt k]
  end
```

## Inhalt

- [Schnellstart](#schnellstart)
- [Architektur](#architektur)
- [Self-Evolution-Eval](#self-evolution-eval)
- [100-Runden-Sweep](#100-runden-sweep)
- [Projektstruktur](#projektstruktur)
- [CLI](#cli)
- [Roadmap](#roadmap)
- [Sprachen](#sprachen)
- [Mitwirken](#mitwirken)
- [Lizenz](#lizenz)

## Schnellstart

**Voraussetzungen:** JDK 21+, Python 3.x im `PATH`.

```bash
./gradlew test
./gradlew runDemo
./gradlew runReport
```

| Zelle | Mittelwert |
| --- | ---: |
| Baseline | **0.00%** |
| Refined | **100.00%** |
| **Uplift** | **+100 pt** |

## Self-Evolution-Eval

**Protokoll:** `refine → blind-select → judge → report (+ bases) → gold verify`

```bash
./gradlew test --tests continuum.SelfEvolutionTest --tests continuum.EvalScoreTest
./gradlew runReport
```

## 100-Runden-Sweep

```bash
./gradlew runSweep100
```

Validiert: **100/100 ok**, **0 failed**, **+100 pt** je Runde.

## Projektstruktur

```text
src/main/kotlin/continuum/  # core · substrate · cli
docs/i18n/                  # lokalisierte READMEs
docs/assets/                # Markenzeichen
```

## CLI

| Task | Zweck |
| --- | --- |
| `test` | Vollständige portable Suite |
| `runDemo` | Demo-Verfeinerung |
| `runReport` | Judge, Baseline, Gold |
| `runSweep100` | 100-Runden Self-Evo |

## Roadmap

- [x] Propose–Probe–Compose-Kern + Bibliothek
- [x] Deterministische Demo + Gold-Scorecard
- [x] Judge-/Report-CLI
- [x] DeepSeek + 100-Runden-Sweep
- [ ] Live OpenCode / Codex
- [ ] JobBench- / LAB- / WorkBuddy-Adapter
- [ ] Install / Preflight

## Sprachen

Siehe den [Sprachindex](README.md).

## Mitwirken

Issues und PRs willkommen. Tests ergänzen und i18n-Editionen möglichst synchron halten.

## Lizenz

[Apache License 2.0](../../LICENSE).
