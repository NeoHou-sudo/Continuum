<p align="center">
  <img src="../assets/continuum-mark.svg" alt="Continuum" width="96" height="96" />
</p>

<h1 align="center">Continuum</h1>

<p align="center">
  <strong>Harnessing récursif d'agents sur la JVM</strong><br/>
  Gardez les poids du modèle fixes. Améliorez tout ce qui l'entoure.<br/>
  Faites croître une bibliothèque de domaine à partir de preuves.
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

Un **harness** est tout ce qui entoure un modèle pour en faire un agent.
Le **harnessing** consiste à améliorer ce système **sans réentraîner les poids**.

**Continuum** est une bibliothèque + CLI Kotlin JVM à **deux niveaux de récursion** :

| Niveau | Rôle |
| --- | --- |
| **Niveau tâche** | **Propose → Probe → Compose** — éditer, sonder la même tâche, composer un harness raffiné par contraste comportemental (**sans ground-truth dans la boucle**) |
| **Niveau harnessing** | Après sélection aveugle et réflexion, stocker le harness adopté et les leçons documentées dans une **bibliothèque par domaine** |

Les modes parallèle (`agg`) et séquentiel (`seq`) partagent **R = 4k** rollouts et **P = 3k** sessions proposer.

## Pourquoi Continuum

<table>
<tr>
<td width="50%">

**Poids gelés**<br/>
Optimisez la couche qui part vraiment en production.

</td>
<td width="50%">

**Preuves d'abord**<br/>
Sélection aveugle. Jugement post-sélection. Un judge en échec n'est jamais forcé à zéro.

</td>
</tr>
<tr>
<td width="50%">

**Démo déterministe**<br/>
`runDemo` + `runReport` prouvent **+100 pt** sans clés cloud.

</td>
<td width="50%">

**Proposers interchangeables**<br/>
DeepSeek / OpenCode / Codex sur le même cœur.

</td>
</tr>
</table>

## Architecture

```mermaid
flowchart TB
  subgraph Task["Récursion niveau tâche (budget k)"]
    B[Base rollouts] --> P[Propose]
    P --> Pr[Probe]
    Pr --> C[Compose]
    C --> S[Sélection aveugle]
  end

  S --> R[Réflexion]

  subgraph Harnessing["Récursion niveau harnessing"]
    R --> L[(Bibliothèque de domaine)]
    L --> E[EXPERIENCE.md + harness adopté]
    E -.->|tâches ultérieures du domaine| P
  end

  S --> J[Judge + Report]
  J --> G[Scorecard gold / uplift]
```

```mermaid
flowchart LR
  subgraph Parallel["Parallèle agg — explorer plus large"]
    direction TB
    A1[k candidats généraux] --- A2[k domaine]
    A2 --> A3[k compositions]
  end

  subgraph Sequential["Séquentiel seq — raffiner plus profond"]
    direction TB
    B1[Étape 1] --> B2[Étape 2] --> B3[Étape k]
  end
```

## Sommaire

- [Démarrage rapide](#démarrage-rapide)
- [Architecture](#architecture)
- [Éval d'auto-évolution](#éval-dauto-évolution)
- [Balayage 100 tours](#balayage-100-tours)
- [Structure](#structure)
- [CLI](#cli)
- [Feuille de route](#feuille-de-route)
- [Langues](#langues)
- [Contribuer](#contribuer)
- [Licence](#licence)

## Démarrage rapide

**Prérequis :** JDK 21+, Python 3.x dans le `PATH`.

```bash
./gradlew test
./gradlew runDemo
./gradlew runReport
```

| Cellule | Score moyen |
| --- | ---: |
| Baseline | **0.00%** |
| Refined | **100.00%** |
| **Uplift** | **+100 pt** |

## Éval d'auto-évolution

**Protocole :** `refine → blind-select → judge → report (+ bases) → gold verify`

```bash
./gradlew test --tests continuum.SelfEvolutionTest --tests continuum.EvalScoreTest
./gradlew runReport
```

## Balayage 100 tours

```bash
./gradlew runSweep100
```

Validé : **100/100 ok**, **0 échec**, **+100 pt** par tour.

## Structure

```text
src/main/kotlin/continuum/  # core · substrate · cli
docs/i18n/                  # READMEs localisés
docs/assets/                # marque
```

## CLI

| Tâche | But |
| --- | --- |
| `test` | Suite portable complète |
| `runDemo` | Démo de raffinement |
| `runReport` | Judge, baseline, gold |
| `runSweep100` | Auto-évo 100 tours |

## Feuille de route

- [x] Cœur Propose–Probe–Compose + bibliothèque
- [x] Démo déterministe + scorecard gold
- [x] CLI Judge / Report
- [x] DeepSeek + balayage 100
- [ ] OpenCode / Codex live
- [ ] Adaptateurs JobBench / LAB / WorkBuddy
- [ ] Install / preflight

## Langues

Voir l'[index des langues](README.md).

## Contribuer

Issues et PRs bienvenues. Ajoutez des tests et synchronisez les éditions i18n quand c'est possible.

## Licence

[Apache License 2.0](../../LICENSE).
