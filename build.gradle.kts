plugins {
    kotlin("jvm") version "2.0.21"
    application
}

group = "continuum"
version = "0.1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation(kotlin("test"))
    testImplementation("com.google.code.gson:gson:2.11.0")
    testRuntimeOnly("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation(platform("org.junit:junit-bom:5.10.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("continuum.cli.DemoMainKt")
}

tasks.test {
    useJUnitPlatform()
}

tasks.register<JavaExec>("runDemo") {
    group = "application"
    description = "Run Continuum local demo (deterministic Propose-Probe-Compose)"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("continuum.cli.DemoMainKt")
    args("--output", layout.buildDirectory.dir("demo-out").get().asFile.absolutePath, "--k", "1")
}

tasks.register<JavaExec>("runReport") {
    group = "application"
    description = "Judge+report selections under a Continuum runs root"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("continuum.cli.ReportMainKt")
    args(
        "--runs",
        layout.buildDirectory.dir("demo-out/runs").get().asFile.absolutePath,
        "--title",
        "Continuum demo",
        "--bases",
        "--verify-gold",
    )
    dependsOn("runDemo")
}

tasks.register<JavaExec>("runSweep100") {
    group = "application"
    description = "Force 100-round self-evolution sweep (DeepSeek if DEEPSEEK_API_KEY set)"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("continuum.cli.SweepMainKt")
    workingDir = project.projectDir
    args(
        "--rounds", "100",
        "--output", layout.buildDirectory.dir("sweep100").get().asFile.absolutePath,
        "--k", "1",
        "--proposer", "deepseek",
        "--force",
    )
    doFirst {
        val envFile = project.file(".env")
        if (envFile.isFile) {
            envFile.readLines().forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#") || "=" !in line) return@forEach
                val key = line.substringBefore("=").trim()
                val value = line.substringAfter("=").trim().trim('"', '\'')
                if (key.isNotEmpty()) environment(key, value)
            }
        }
    }
}
