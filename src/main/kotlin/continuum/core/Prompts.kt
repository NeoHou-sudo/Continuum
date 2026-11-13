package continuum.core

fun propose(prompts: BenchPrompts, dim: String, surface: SurfaceSpec, k: Int, index: Int, roundT: Int? = null): String =
    "Propose a ${dim.lowercase()} edit for round $index (k=$k). ${prompts.work}"

fun aggregate(prompts: BenchPrompts, surface: SurfaceSpec, k: Int, index: Int): String =
    "Aggregate k=$k candidate #$index. ${prompts.work}"

fun composeRound(prompts: BenchPrompts, surface: SurfaceSpec, t: Int, k: Int): String =
    "Compose sequential round t=$t of k=$k. ${prompts.work}"

fun select(prompts: BenchPrompts, nCandidates: Int, poolKind: String = "mixed", assetsNote: String = ""): String =
    "Choose one of $nCandidates candidates ($poolKind pool). ${prompts.work}"

fun experience(prompts: BenchPrompts): String =
    "Distil a transferable lesson from this task. ${prompts.work}"
