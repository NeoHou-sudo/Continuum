<p align="center">
  <img src="../assets/continuum-mark.svg" alt="Continuum" width="96" height="96" />
</p>

<h1 align="center">Continuum</h1>

<p align="center">
  <strong>面向 JVM 的递归式 Agent Harnessing</strong><br/>
  固定模型权重，持续优化外围系统，<br/>
  用证据沉淀领域库 — 而不是凭感觉。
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

**Harness（挽具）** 是环绕模型、使其成为 Agent 的整套系统：提示词、工具、记忆、技能、脚本与编排。
**Harnessing** 则是在**不重训权重**的前提下，持续改进这套系统。

**Continuum** 以 Kotlin JVM 库 + CLI 实现两层递归：

| 层级 | 作用 |
| --- | --- |
| **任务级** | **Propose → Probe → Compose**：提出修改、在同任务上探测、由行为对比合成更优 harness（**循环内不依赖标准答案**） |
| **Harnessing 级** | 盲选与反思之后，将采纳的 harness 与有证据支撑的经验写入 **按领域划分的库** |

并行（`agg`）与顺序（`seq`）共享预算不变量：**R = 4k** 次 rollout、**P = 3k** 次 proposer 会话。

## 为什么选择 Continuum

<table>
<tr>
<td width="50%">

**权重保持冻结**<br/>
优化真正上线的那一层：模型外围系统。

</td>
<td width="50%">

**证据优先**<br/>
选择是盲的；评分在选择之后；Judge 失败保持未评分。

</td>
</tr>
<tr>
<td width="50%">

**确定性证明**<br/>
`runDemo` + `runReport` 即可验证 **+100 pt** uplift，无需云端密钥。

</td>
<td width="50%">

**可切换 Proposer**<br/>
DeepSeek / OpenCode / Codex 接入同一核心循环。

</td>
</tr>
</table>

## 架构

```mermaid
flowchart TB
  subgraph Task["任务级递归（预算 k）"]
    B[基础 rollout] --> P[Propose]
    P --> Pr[Probe]
    Pr --> C[Compose]
    C --> S[盲选]
  end

  S --> R[反思]

  subgraph Harnessing["Harnessing 级递归"]
    R --> L[(领域库)]
    L --> E[EXPERIENCE.md + 采纳 harness]
    E -.->|同领域后续任务| P
  end

  S --> J[Judge + Report]
  J --> G[金标 scorecard / uplift]
```

```mermaid
flowchart LR
  subgraph Parallel["并行 agg — 探索更广"]
    direction TB
    A1[k 个通用候选] --- A2[k 个领域候选]
    A2 --> A3[合成 k 个精炼结果]
  end

  subgraph Sequential["顺序 seq — 精炼更深"]
    direction TB
    B1[步骤 1] --> B2[步骤 2] --> B3[步骤 k]
  end
```

## 目录

- [快速开始](#快速开始)
- [架构](#架构)
- [自进化评测](#自进化评测)
- [100 轮 Sweep](#100-轮-sweep)
- [项目结构](#项目结构)
- [CLI 参考](#cli-参考)
- [路线图](#路线图)
- [多语言](#多语言)
- [参与贡献](#参与贡献)
- [许可证](#许可证)

## 快速开始

**环境：** JDK 21+，以及 `PATH` 上的 Python 3.x（Demo 会执行 `scripts/summarize.py`）。

```bash
./gradlew test
./gradlew runDemo
./gradlew runReport
```

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat test
.\gradlew.bat runDemo
.\gradlew.bat runReport
```

| 单元 | 平均分 |
| --- | ---: |
| Baseline（基础 harness） | **0.00%** |
| Refined（采纳后的 harness） | **100.00%** |
| **Uplift** | **+100 pt** |

## 自进化评测

Demo 使用带正负号的账本：基础脚本只加正数；proposer 去掉该过滤；选择器按签总和挑选；judge 用金标 `Total:` 打分。

**协议：** `refine → blind-select → judge → report (+ bases) → gold verify`

```bash
./gradlew test --tests continuum.SelfEvolutionTest --tests continuum.EvalScoreTest
./gradlew runReport
```

## 100 轮 Sweep

可选 DeepSeek 自进化扫掠（需在 `.env` 中配置 `DEEPSEEK_API_KEY`）：

```bash
./gradlew runSweep100
```

本地已验证：**100/100 成功**，**0 失败**，每轮 **+100 pt** uplift。

## 项目结构

```text
src/main/kotlin/continuum/
  core/          # 方法核心与评测金标
  substrate/     # OpenCode / Codex / DeepSeek
  cli/           # demo / report / sweep
  Demo.kt
docs/
  i18n/          # 多语言 README
  assets/        # 品牌标识
```

## CLI 参考

| 任务 | 作用 |
| --- | --- |
| `test` | 完整可移植测试 |
| `runDemo` | Demo 精炼（`k=1`） |
| `runReport` | 打分、baseline、uplift、金标校验 |
| `runSweep100` | 强制 100 轮自进化 |

## 路线图

- [x] Propose–Probe–Compose 核心与领域库
- [x] 确定性 Demo + 金标 scorecard（+100 pt）
- [x] Judge / Report CLI（`--bases` / `--verify-gold`）
- [x] DeepSeek proposer + 100 轮 Sweep
- [ ] 真实 OpenCode / Codex proposer
- [ ] JobBench / LAB / WorkBuddy 适配器
- [ ] 安装与预检工具

## 多语言

完整版本见 [语言索引](README.md)。更新文档时请尽量同步各语言版本。

## 参与贡献

欢迎 Issue 与 PR。请保持改动聚焦，并为应长期保持绿色的行为补充测试（`./gradlew test`）。

## 许可证

采用 [Apache License 2.0](../../LICENSE)。
