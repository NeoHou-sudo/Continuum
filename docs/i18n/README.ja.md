<p align="center">
  <img src="../assets/continuum-mark.svg" alt="Continuum" width="96" height="96" />
</p>

<h1 align="center">Continuum</h1>

<p align="center">
  <strong>JVM 上の再帰的エージェントハーネス最適化</strong><br/>
  重みは固定のまま、周辺システムを改善し、<br/>
  証拠からドメインライブラリを育てます。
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

**Harness** とは、モデルをエージェントとして動かす周辺システムです。**Harnessing** は、重みを再学習せずにそのシステムを改善することです。

**Continuum** は Kotlin JVM のライブラリと CLI として、2 層の再帰を実装します。

| 層 | 内容 |
| --- | --- |
| **タスクレベル** | **Propose → Probe → Compose** — 編集を提案し、同一タスクで効果を観測し、行動差から洗練ハーネスを合成（ループ内に正解は不要） |
| **Harnessing レベル** | 盲選択と振り返りの後、採用ハーネスと根拠付き教訓を **ドメイン別ライブラリ** に蓄積 |

並列（`agg`）と逐次（`seq`）は予算不変条件 **R = 4k** / **P = 3k** を共有します。

## Continuum の特長

<table>
<tr>
<td width="50%">

**重みは凍結**<br/>
本番エージェントに載る「周辺」を最適化します。

</td>
<td width="50%">

**証拠ベース**<br/>
選択は盲、採点は選択後。失敗した judge は 0 点に強制しません。

</td>
</tr>
<tr>
<td width="50%">

**決定論デモ**<br/>
クラウドキーなしで **+100 pt** uplift を証明できます。

</td>
<td width="50%">

**差し替え可能な Proposer**<br/>
DeepSeek / OpenCode / Codex を同じコアに接続。

</td>
</tr>
</table>

## アーキテクチャ

```mermaid
flowchart TB
  subgraph Task["タスクレベル再帰（予算 k）"]
    B[Base rollouts] --> P[Propose]
    P --> Pr[Probe]
    Pr --> C[Compose]
    C --> S[盲選択]
  end

  S --> R[振り返り]

  subgraph Harnessing["Harnessing レベル再帰"]
    R --> L[(ドメインライブラリ)]
    L --> E[EXPERIENCE.md + 採用ハーネス]
    E -.->|同一ドメインの後続タスク| P
  end

  S --> J[Judge + Report]
  J --> G[ゴールド scorecard / uplift]
```

```mermaid
flowchart LR
  subgraph Parallel["並列 agg — 広く探索"]
    direction TB
    A1[k 一般候補] --- A2[k ドメイン候補]
    A2 --> A3[k 個の合成]
  end

  subgraph Sequential["逐次 seq — 深く洗練"]
    direction TB
    B1[Step 1] --> B2[Step 2] --> B3[Step k]
  end
```

## 目次

- [クイックスタート](#クイックスタート)
- [アーキテクチャ](#アーキテクチャ)
- [自己進化評価](#自己進化評価)
- [100 ラウンド Sweep](#100-ラウンド-sweep)
- [レイアウト](#レイアウト)
- [CLI](#cli)
- [ロードマップ](#ロードマップ)
- [言語](#言語)
- [コントリビュート](#コントリビュート)
- [ライセンス](#ライセンス)

## クイックスタート

**要件:** JDK 21+、`PATH` 上の Python 3.x。

```bash
./gradlew test
./gradlew runDemo
./gradlew runReport
```

| セル | 平均スコア |
| --- | ---: |
| Baseline | **0.00%** |
| Refined | **100.00%** |
| **Uplift** | **+100 pt** |

## 自己進化評価

**プロトコル:** `refine → blind-select → judge → report (+ bases) → gold verify`

```bash
./gradlew test --tests continuum.SelfEvolutionTest --tests continuum.EvalScoreTest
./gradlew runReport
```

## 100 ラウンド Sweep

```bash
./gradlew runSweep100
```

検証済み：**100/100 ok**、**0 failed**、各ラウンド **+100 pt**。

## レイアウト

```text
src/main/kotlin/continuum/  # core · substrate · cli
docs/i18n/                  # 多言語 README
docs/assets/                # ブランドマーク
```

## CLI

| タスク | 目的 |
| --- | --- |
| `test` | 移植可能な全テスト |
| `runDemo` | デモ精錬 |
| `runReport` | 採点・baseline・gold |
| `runSweep100` | 100 ラウンド自己進化 |

## ロードマップ

- [x] Propose–Probe–Compose コア + ライブラリ
- [x] 決定論デモ + ゴールド scorecard
- [x] Judge / Report CLI
- [x] DeepSeek + 100-round sweep
- [ ] Live OpenCode / Codex
- [ ] JobBench / LAB / WorkBuddy
- [ ] インストール / プリフライト

## 言語

[言語索引](README.md) を参照。

## コントリビュート

Issue / PR 歓迎。挙動を守るテストを追加し、ドキュメントは可能な限り全言語を同期してください。

## ライセンス

[Apache License 2.0](../../LICENSE)。
