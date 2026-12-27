// Standalone consumer. No project dependencies or native build directories.
plugins {
    kotlin("jvm") version "1.9.23"
}

val repository = file("../../build/update-repository")
val revision = "osrs-243-desktop"
val published = repository.resolve("net/rsprot/$revision").listFiles().orEmpty().single { it.isDirectory }.name

repositories {
    exclusiveContent {
        forRepository {
            maven { url = repository.toURI() }
        }
        filter { includeGroup("net.rsprot") }
    }
    mavenCentral()
}

dependencies {
    implementation("net.rsprot:$revision:$published")
}

kotlin {
    jvmToolchain(21)
    sourceSets.main {
        kotlin.srcDir("..")
        kotlin.include("UpdateBenchmark.kt")
    }
}

val runtime = sourceSets.main.get().runtimeClasspath
val replay = layout.buildDirectory.file("replay/current.cp")

tasks.register("prepareReplay") {
    dependsOn(tasks.classes)
    inputs.files(runtime)
    outputs.file(replay)
    doLast {
        val protocol = runtime.files.single { it.name == "protocol-$published.jar" }
        check(protocol.toPath().startsWith(repository.toPath())) { "Protocol must come from the new Maven repository" }
        replay.get().asFile.apply {
            parentFile.mkdirs()
            writeText(runtime.asPath)
        }
    }
}
