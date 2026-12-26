// SPDX-License-Identifier: GPL-3.0-or-later
// Pure Kotlin: game model, rules, protocol, save format. No Android code here.
// JVM for the Android app; JS so the same engine can later run in a hosted web version.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

/** Turns design/say-what.txt into a Kotlin constant (SAY_WHAT_TXT) that core's SayWhatDeck reads. */
val genSayWhat by tasks.registering {
    // The Say What? family deck, for core's tests (the game itself is a pack: tools/make-say-what.py).
    val src = rootProject.layout.projectDirectory.file("design/say-what.txt")
    val out = layout.buildDirectory.dir("generated/saywhat/kotlin")
    inputs.file(src)
    outputs.dir(out)
    doLast {
        val text = src.asFile.readText()
        val lit = buildString {
            for (ch in text) append(when (ch) { '\\' -> "\\\\"; '"' -> "\\\""; '$' -> "\\$"; '\n' -> "\\n"; '\r' -> ""; else -> ch.toString() })
        }
        val dir = out.get().asFile.resolve("io/github/amruthwo/justcards/core")
        dir.mkdirs()
        dir.resolve("SayWhatText.kt").writeText(
            "// SPDX-License-Identifier: GPL-3.0-or-later\n// Generated from design/say-what.txt by core/build.gradle.kts (genSayWhat). Edit that file.\n" +
                "package io.github.amruthwo.justcards.core\n\ninternal const val SAY_WHAT_TXT = \"$lit\"\n",
        )
    }
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    js {
        // The games tests play whole games; mocha's default 2 s per test is too short for them.
        nodejs { testTask { useMocha { timeout = "60s" } } }
        // A library build for the website's deck builder (PackTools), bundled by web/ with esbuild.
        binaries.library()
    }

    sourceSets {
        // Say What?'s family deck, from design/say-what.txt (plain text, for people to read and edit).
        commonTest { kotlin.srcDir(genSayWhat) }
        commonMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// Kotlin/JS downloads Node for JS tests; its repository is declared in settings.gradle.kts instead.
for (p in listOf(project, rootProject)) {
    p.plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin> {
        p.extensions.getByType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec>().downloadBaseUrl.set(null as String?)
    }
    p.plugins.withType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsRootPlugin> {
        p.extensions.getByType<org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec>().downloadBaseUrl.set(null as String?)
    }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }

// Two test classes at a time: a few solitaire simulations take over a minute each, and the rest needn't wait for them.
tasks.withType<Test>().configureEach { maxParallelForks = 2 }
