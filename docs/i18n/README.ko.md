<p align="center">
  <img src="../assets/continuum-mark.svg" alt="Continuum" width="96" height="96" />
</p>

<h1 align="center">Continuum</h1>

<p align="center">
  <strong>JVM 위의 재귀적 에이전트 하네싱</strong><br/>
  모델 가중치는 고정하고, 주변 시스템을 개선하며,<br/>
  증거로 도메인 라이브러리를 키웁니다.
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

**Harness**는 모델을 에이전트로 만드는 주변 시스템입니다. **Harnessing**은 가중치를 재학습하지 않고 그 시스템을 개선하는 과정입니다.

**Continuum**은 Kotlin JVM 라이브러리 + CLI로 두 단계 재귀를 구현합니다.

| 단계 | 내용 |
| --- | --- |
| **태스크 수준** | **Propose → Probe → Compose** — 수정 제안, 동일 태스크 탐침, 행동 대비로 하네스 합성（루프 내 정답 불필요） |
| **Harnessing 수준** | 블라인드 선택·성찰 후 채택 하네스와 증거 기반 교훈을 **도메인 라이브러리**에 저장 |

병렬(`agg`)과 순차(`seq`)는 예산 불변식 **R = 4k** / **P = 3k**를 공유합니다.

## 왜 Continuum인가

<table>
<tr>
<td width="50%">

**가중치 고정**<br/>
프로덕션에 올라가는 “주변 셸”을 최적화합니다.

</td>
<td width="50%">

**증거 우선**<br/>
선택은 블라인드, 채점은 선택 이후. 실패한 judge는 0점으로 강제하지 않습니다.

</td>
</tr>
<tr>
<td width="50%">

**결정적 데모**<br/>
클라우드 키 없이 **+100 pt** uplift를 증명합니다.

</td>
<td width="50%">

**교체 가능한 Proposer**<br/>
DeepSeek / OpenCode / Codex를 동일 코어에 연결.

</td>
</tr>
</table>

## 아키텍처

```mermaid
flowchart TB
  subgraph Task["태스크 수준 재귀 (예산 k)"]
    B[Base rollouts] --> P[Propose]
    P --> Pr[Probe]
    Pr --> C[Compose]
    C --> S[Blind select]
  end

  S --> R[Reflection]

  subgraph Harnessing["Harnessing 수준 재귀"]
    R --> L[(Domain library)]
    L --> E[EXPERIENCE.md + adopted harness]
    E -.->|이후 동일 도메인 태스크| P
  end

  S --> J[Judge + Report]
  J --> G[Gold scorecard / uplift]
```

```mermaid
flowchart LR
  subgraph Parallel["병렬 agg — 넓게 탐색"]
    direction TB
    A1[k 일반 후보] --- A2[k 도메인 후보]
    A2 --> A3[k 개 합성]
  end

  subgraph Sequential["순차 seq — 깊게 정제"]
    direction TB
    B1[Step 1] --> B2[Step 2] --> B3[Step k]
  end
```

## 목차

- [빠른 시작](#빠른-시작)
- [아키텍처](#아키텍처)
- [자기 진화 평가](#자기-진화-평가)
- [100라운드 Sweep](#100라운드-sweep)
- [프로젝트 구조](#프로젝트-구조)
- [CLI](#cli)
- [로드맵](#로드맵)
- [언어](#언어)
- [기여](#기여)
- [라이선스](#라이선스)

## 빠른 시작

**요구사항:** JDK 21+, PATH의 Python 3.x.

```bash
./gradlew test
./gradlew runDemo
./gradlew runReport
```

| 셀 | 평균 점수 |
| --- | ---: |
| Baseline | **0.00%** |
| Refined | **100.00%** |
| **Uplift** | **+100 pt** |

## 자기 진화 평가

**프로토콜:** `refine → blind-select → judge → report (+ bases) → gold verify`

```bash
./gradlew test --tests continuum.SelfEvolutionTest --tests continuum.EvalScoreTest
./gradlew runReport
```

## 100라운드 Sweep

```bash
./gradlew runSweep100
```

검증됨: **100/100 ok**, **0 failed**, 매 라운드 **+100 pt**.

## 프로젝트 구조

```text
src/main/kotlin/continuum/  # core · substrate · cli
docs/i18n/                  # 다국어 README
docs/assets/                # 브랜드 마크
```

## CLI

| 태스크 | 목적 |
| --- | --- |
| `test` | 전체 이식 가능 스위트 |
| `runDemo` | 데모 정제 |
| `runReport` | 채점 · baseline · gold |
| `runSweep100` | 100라운드 자기 진화 |

## 로드맵

- [x] Propose–Probe–Compose 코어 + 라이브러리
- [x] 결정적 데모 + 골드 scorecard
- [x] Judge / Report CLI
- [x] DeepSeek + 100-round sweep
- [ ] Live OpenCode / Codex
- [ ] JobBench / LAB / WorkBuddy
- [ ] 설치 / preflight

## 언어

[언어 인덱스](README.md)를 참고하세요.

## 기여

Issue와 PR을 환영합니다. 동작을 지키는 테스트를 추가하고, 가능하면 모든 언어 문서를 함께 갱신하세요.

## 라이선스

[Apache License 2.0](../../LICENSE).
