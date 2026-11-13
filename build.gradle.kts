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
    description = "Run Continuum local demo (deterministic harness adaptation)"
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
    )
    dependsOn("runDemo")
}
