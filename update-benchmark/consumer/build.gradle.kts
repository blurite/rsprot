// One isolated classpath per desktop revision. No project dependencies.
plugins {
    kotlin("jvm") version "1.9.23"
}

val repository = file("../../build/update-repository")
val modules = repository.resolve("net/rsprot")
val published = modules.resolve("protocol").listFiles().orEmpty().single { it.isDirectory }.name
val revisions = repository.resolve("revisions.txt").readLines()
check(revisions.isNotEmpty() && revisions.all { it.toIntOrNull() != null })

repositories {
    exclusiveContent {
        forRepository {
            maven { url = repository.toURI() }
        }
        filter { includeGroup("net.rsprot") }
    }
    mavenCentral()
}

kotlin {
    jvmToolchain(21)
}

val prepareReplay by tasks.registering {
    inputs.property("revisions", revisions)
    val manifest = layout.buildDirectory.file("replay/revisions.txt")
    outputs.file(manifest)
    doLast {
        manifest.get().asFile.writeText(revisions.joinToString("\n"))
    }
}

for (revision in revisions) {
    val desktop = "osrs-$revision-desktop"
    val driver = sourceSets.create("revision$revision")
    kotlin.sourceSets.named(driver.name) {
        kotlin.srcDir("..")
        kotlin.include("UpdateBenchmark.kt")
    }
    dependencies.add(driver.implementationConfigurationName, "net.rsprot:$desktop:$published")
    val runtime = driver.runtimeClasspath
    val replay = layout.buildDirectory.file("replay/$revision/current.cp")
    val prepare = tasks.register("prepareReplay$revision") {
        dependsOn(driver.classesTaskName)
        inputs.files(runtime)
        outputs.file(replay)
        doLast {
            for (module in listOf("protocol", desktop)) {
                val jar = runtime.files.single { it.name == "$module-$published.jar" }
                check(jar.toPath().startsWith(repository.toPath())) { "$module must come from the new Maven repository" }
            }
            replay.get().asFile.apply {
                parentFile.mkdirs()
                writeText(runtime.asPath)
            }
        }
    }
    prepareReplay.configure { dependsOn(prepare) }
}
