<p align="center">
  <img src="../assets/continuum-mark.svg" alt="Continuum" width="96" height="96" />
</p>

<h1 align="center">Continuum</h1>

<p align="center">
  <strong>Harnessing recursivo de agentes na JVM</strong><br/>
  Mantenha os pesos do modelo fixos. Melhore tudo ao redor.<br/>
  Faça crescer uma biblioteca de domínio a partir de evidências.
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

Um **harness** é tudo ao redor de um modelo que o transforma em agente.
**Harnessing** é melhorar esse sistema **sem retreinar pesos**.

**Continuum** é uma biblioteca + CLI Kotlin JVM com **dois níveis de recursão**:

| Nível | O que acontece |
| --- | --- |
| **Nível de tarefa** | **Propose → Probe → Compose** — edita, sonda a mesma tarefa e compõe um harness refinado por contraste comportamental (**sem ground-truth no loop**) |
| **Nível de harnessing** | Após seleção cega e reflexão, guarda o harness adotado e lições com evidência em uma **biblioteca por domínio** |

Os modos paralelo (`agg`) e sequencial (`seq`) compartilham **R = 4k** rollouts e **P = 3k** sessões de proposer.

## Por que Continuum

<table>
<tr>
<td width="50%">

**Pesos congelados**<br/>
Otimize a camada que realmente vai para produção.

</td>
<td width="50%">

**Evidência, não feeling**<br/>
Seleção cega. Julgamento pós-seleção. Judge com falha nunca vira zero.

</td>
</tr>
<tr>
<td width="50%">

**Prova determinística**<br/>
`runDemo` + `runReport` mostram **+100 pt** sem chaves na nuvem.

</td>
<td width="50%">

**Proposers intercambiáveis**<br/>
DeepSeek / OpenCode / Codex no mesmo núcleo.

</td>
</tr>
</table>

## Arquitetura

```mermaid
flowchart TB
  subgraph Task["Recursão no nível da tarefa (orçamento k)"]
    B[Base rollouts] --> P[Propose]
    P --> Pr[Probe]
    Pr --> C[Compose]
    C --> S[Seleção cega]
  end

  S --> R[Reflexão]

  subgraph Harnessing["Recursão no nível de harnessing"]
    R --> L[(Biblioteca de domínio)]
    L --> E[EXPERIENCE.md + harness adotado]
    E -.->|tarefas posteriores do domínio| P
  end

  S --> J[Judge + Report]
  J --> G[Scorecard gold / uplift]
```

```mermaid
flowchart LR
  subgraph Parallel["Paralelo agg — explorar mais amplo"]
    direction TB
    A1[k candidatos gerais] --- A2[k de domínio]
    A2 --> A3[k composições]
  end

  subgraph Sequential["Sequencial seq — refinar mais fundo"]
    direction TB
    B1[Passo 1] --> B2[Passo 2] --> B3[Passo k]
  end
```

## Conteúdo

- [Início rápido](#início-rápido)
- [Arquitetura](#arquitetura)
- [Avaliação de autoevolução](#avaliação-de-autoevolução)
- [Varredura de 100 rodadas](#varredura-de-100-rodadas)
- [Estrutura](#estrutura)
- [CLI](#cli)
- [Roadmap](#roadmap)
- [Idiomas](#idiomas)
- [Contribuir](#contribuir)
- [Licença](#licença)

## Início rápido

**Requisitos:** JDK 21+, Python 3.x no `PATH`.

```bash
./gradlew test
./gradlew runDemo
./gradlew runReport
```

| Célula | Pontuação média |
| --- | ---: |
| Baseline | **0.00%** |
| Refined | **100.00%** |
| **Uplift** | **+100 pt** |

## Avaliação de autoevolução

**Protocolo:** `refine → blind-select → judge → report (+ bases) → gold verify`

```bash
./gradlew test --tests continuum.SelfEvolutionTest --tests continuum.EvalScoreTest
./gradlew runReport
```

## Varredura de 100 rodadas

```bash
./gradlew runSweep100
```

Validado: **100/100 ok**, **0 falhas**, **+100 pt** por rodada.

## Estrutura

```text
src/main/kotlin/continuum/  # core · substrate · cli
docs/i18n/                  # READMEs localizados
docs/assets/                # marca
```

## CLI

| Tarefa | Propósito |
| --- | --- |
| `test` | Suite portátil completa |
| `runDemo` | Demo de refinamento |
| `runReport` | Judge, baseline, gold |
| `runSweep100` | Auto-evo de 100 rodadas |

## Roadmap

- [x] Núcleo Propose–Probe–Compose + biblioteca
- [x] Demo determinística + scorecard gold
- [x] CLI Judge / Report
- [x] DeepSeek + varredura 100
- [ ] OpenCode / Codex ao vivo
- [ ] Adaptadores JobBench / LAB / WorkBuddy
- [ ] Install / preflight

## Idiomas

Veja o [índice de idiomas](README.md).

## Contribuir

Issues e PRs são bem-vindos. Adicione testes e sincronize as edições i18n quando possível.

## Licença

[Apache License 2.0](../../LICENSE).
