dependencies {
    implementation(platform(rootProject.libs.netty.bom))
    implementation(rootProject.libs.netty.buffer)
    implementation(rootProject.libs.netty.transport)
    implementation(projects.buffer)
    implementation(projects.crypto)
    implementation(projects.compression)

    api(projects.haproxy)
}

testing {
    suites {
        register("konsistTest", JvmTestSuite::class) {
            dependencies {
                implementation(project())
                implementation(libs.konsist)
            }

            // This configures the JVM args for the actual test execution
            targets {
                all {
                    testTask.configure {
                        jvmArgs =
                            listOf(
                                "-Xmx8g",
                            )
                    }
                }
            }
        }
    }
}

tasks.named("check") {
    dependsOn(testing.suites.named("konsistTest"))
}

mavenPublishing {
    pom {
        name = "RsProt Protocol"
        description = "Base protocol module for any RuneScape version networking."
    }
}

// Keep native resources in the standard Maven artifact so every protocol
// revision resolves the same JNI implementation through its existing dependency.
val updateNative = rootProject.layout.projectDirectory.dir("update-native")
val nativeBundle = updateNative.dir("build/bundle")
val bundleUpdates = providers.gradleProperty("bundleUpdateNatives").map(String::toBooleanStrict)

val buildUpdateNatives by tasks.registering(Exec::class) {
    inputs.files(
        fileTree(updateNative) {
            exclude("build/**")
        },
        rootProject.file("update-benchmark/LICENSE-IspcSharp"),
    )
    outputs.dir(nativeBundle)
    workingDir(updateNative)
    commandLine("python3", "build.py", "--all")
}

// Publication builds the universal JAR by default. A regular Kotlin build
// does not require a native toolchain. Order the JAR before metadata/signing.
tasks.withType<org.gradle.api.publish.maven.tasks.AbstractPublishToMaven>().configureEach {
    if (bundleUpdates.getOrElse(true)) dependsOn(buildUpdateNatives)
}

tasks.jar {
    mustRunAfter(buildUpdateNatives)
    if (bundleUpdates.getOrElse(false)) dependsOn(buildUpdateNatives)
    if (bundleUpdates.getOrElse(true)) from(nativeBundle) { exclude("**/*.lib") }
    doFirst {
        if (bundleUpdates.getOrElse(nativeBundle.asFile.exists())) {
            val libraries =
                mapOf(
                    "windows-x64" to "rsprot_updates.dll",
                    "macos-arm64" to "librsprot_updates.dylib",
                    "macos-x64" to "librsprot_updates.dylib",
                    "linux-arm64" to "librsprot_updates.so",
                    "linux-x64" to "librsprot_updates.so",
                )
            for ((platform, library) in libraries) {
                val directory = nativeBundle.dir("META-INF/rsprot/$platform")
                check(directory.file(library).asFile.length() > 0) { "Missing $platform/$library" }
                if (platform.startsWith("macos-")) {
                    check(directory.file("libMoltenVK.dylib").asFile.length() > 0) { "Missing MoltenVK for $platform" }
                }
            }
        }
    }
}
