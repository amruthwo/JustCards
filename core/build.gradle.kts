// SPDX-License-Identifier: GPL-3.0-or-later
// Pure Kotlin: game model, rules, protocol, save format. No Android code here.
// JVM for the Android app; JS so the same engine can later run in a hosted web version.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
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
