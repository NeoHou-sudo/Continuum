<p align="center">
  <img src="../assets/continuum-mark.svg" alt="Continuum" width="96" height="96" />
</p>

<h1 align="center">Continuum</h1>

<p align="center">
  <strong>Harnessing recursivo de agentes en la JVM</strong><br/>
  Mantén fijos los pesos del modelo. Mejora todo lo que lo rodea.<br/>
  Haz crecer una biblioteca de dominio a partir de evidencia.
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

Un **harness** es todo lo que rodea a un modelo para convertirlo en agente.
**Harnessing** es mejorar ese sistema **sin reentrenar pesos**.

**Continuum** es una librería + CLI en Kotlin JVM con **dos niveles de recursión**:

| Nivel | Qué ocurre |
| --- | --- |
| **Nivel de tarea** | **Propose → Probe → Compose** — edita, sondea la misma tarea y compone un harness refinado por contraste conductual (**sin ground-truth dentro del bucle**) |
| **Nivel de harnessing** | Tras selección ciega y reflexión, guarda el harness adoptado y lecciones con evidencia en una **biblioteca por dominio** |

Los modos paralelo (`agg`) y secuencial (`seq`) comparten **R = 4k** rollouts y **P = 3k** sesiones de proposer.

## Por qué Continuum

<table>
<tr>
<td width="50%">

**Pesos congelados**<br/>
Optimiza la capa que realmente llega a producción.

</td>
<td width="50%">

**Evidencia, no intuición**<br/>
Selección ciega. Juicio post-selección. Un judge fallido nunca se fuerza a cero.

</td>
</tr>
<tr>
<td width="50%">

**Prueba determinista**<br/>
`runDemo` + `runReport` demuestran **+100 pt** sin claves en la nube.

</td>
<td width="50%">

**Proposers intercambiables**<br/>
DeepSeek / OpenCode / Codex sobre el mismo núcleo.

</td>
</tr>
</table>

## Arquitectura

```mermaid
flowchart TB
  subgraph Task["Recursión a nivel de tarea (presupuesto k)"]
    B[Base rollouts] --> P[Propose]
    P --> Pr[Probe]
    Pr --> C[Compose]
    C --> S[Selección ciega]
  end

  S --> R[Reflexión]

  subgraph Harnessing["Recursión a nivel de harnessing"]
    R --> L[(Biblioteca de dominio)]
    L --> E[EXPERIENCE.md + harness adoptado]
    E -.->|tareas posteriores del dominio| P
  end

  S --> J[Judge + Report]
  J --> G[Scorecard gold / uplift]
```

```mermaid
flowchart LR
  subgraph Parallel["Paralelo agg — explorar más"]
    direction TB
    A1[k candidatos generales] --- A2[k de dominio]
    A2 --> A3[k composiciones]
  end

  subgraph Sequential["Secuencial seq — refinar más"]
    direction TB
    B1[Paso 1] --> B2[Paso 2] --> B3[Paso k]
  end
```

## Contenido

- [Inicio rápido](#inicio-rápido)
- [Arquitectura](#arquitectura)
- [Evaluación de autoevolución](#evaluación-de-autoevolución)
- [Barrido de 100 rondas](#barrido-de-100-rondas)
- [Estructura](#estructura)
- [CLI](#cli)
- [Hoja de ruta](#hoja-de-ruta)
- [Idiomas](#idiomas)
- [Contribuir](#contribuir)
- [Licencia](#licencia)

## Inicio rápido

**Requisitos:** JDK 21+, Python 3.x en `PATH`.

```bash
./gradlew test
./gradlew runDemo
./gradlew runReport
```

| Celda | Puntuación media |
| --- | ---: |
| Baseline | **0.00%** |
| Refined | **100.00%** |
| **Uplift** | **+100 pt** |

## Evaluación de autoevolución

**Protocolo:** `refine → blind-select → judge → report (+ bases) → gold verify`

```bash
./gradlew test --tests continuum.SelfEvolutionTest --tests continuum.EvalScoreTest
./gradlew runReport
```

## Barrido de 100 rondas

```bash
./gradlew runSweep100
```

Validado: **100/100 ok**, **0 fallos**, **+100 pt** por ronda.

## Estructura

```text
src/main/kotlin/continuum/  # core · substrate · cli
docs/i18n/                  # READMEs localizados
docs/assets/                # marca
```

## CLI

| Tarea | Propósito |
| --- | --- |
| `test` | Suite portable completa |
| `runDemo` | Demo de refinamiento |
| `runReport` | Judge, baseline, gold |
| `runSweep100` | Auto-evo de 100 rondas |

## Hoja de ruta

- [x] Núcleo Propose–Probe–Compose + biblioteca
- [x] Demo determinista + scorecard gold
- [x] CLI Judge / Report
- [x] DeepSeek + barrido 100
- [ ] OpenCode / Codex en vivo
- [ ] Adaptadores JobBench / LAB / WorkBuddy
- [ ] Instalación / preflight

## Idiomas

Consulta el [índice de idiomas](README.md).

## Contribuir

Issues y PRs bienvenidos. Añade tests y sincroniza las ediciones i18n cuando sea posible.

## Licencia

[Apache License 2.0](../../LICENSE).
