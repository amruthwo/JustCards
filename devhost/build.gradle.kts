// SPDX-License-Identifier: GPL-3.0-or-later
// A desktop stand-in for the Android host, for testing the web client and Android guests without a host phone.
// Same core engine and protocol; serves web/build/dist. Not shipped. Run: ./gradlew :devhost:run --args="8080"
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    sourceSets {
        jvmMain.dependencies {
            implementation(project(":core"))
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
        }
    }
}

tasks.register<JavaExec>("run") {
    description = "Runs the desktop test host."
    dependsOn(":web:bundle")
    val jvm = kotlin.jvm().compilations.getByName("main")
    classpath = files(jvm.output.allOutputs, jvm.runtimeDependencyFiles)
    mainClass.set("io.github.amruthwo.justcards.devhost.MainKt")
    workingDir = rootProject.projectDir
    standardInput = System.`in`
}

// Writes the run classpath to build/classpath.txt, so tests can start several hosts with plain java.
tasks.register("writeClasspath") {
    dependsOn("jvmMainClasses", ":web:bundle")
    val jvm = kotlin.jvm().compilations.getByName("main")
    val cp = files(jvm.output.allOutputs, jvm.runtimeDependencyFiles)
    val out = layout.buildDirectory.file("classpath.txt")
    outputs.file(out)
    doLast { out.get().asFile.writeText(cp.files.joinToString(File.pathSeparator)) }
}
