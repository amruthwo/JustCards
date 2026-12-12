// SPDX-License-Identifier: GPL-3.0-or-later
// The thin browser client. It renders what the host sends and returns player actions: no game rules here.
// Node is downloaded and pinned by the node-gradle plugin, so no system Node install is needed.
import com.github.gradle.node.npm.task.NpmTask

plugins {
    alias(libs.plugins.node.gradle)
}

node {
    version.set("26.15.0")
    download.set(true)
    distBaseUrl.set(null as String?) // repository declared in settings.gradle.kts
    workDir.set(layout.projectDirectory.dir(".gradle-node/nodejs"))
    npmWorkDir.set(layout.projectDirectory.dir(".gradle-node/npm"))
}

val bundle = tasks.register<NpmTask>("bundle") {
    description = "Type-checks and bundles the web client into build/dist."
    dependsOn(tasks.named("npmInstall"))
    args.set(listOf("run", "build"))
    inputs.dir("src")
    inputs.dir("static")
    inputs.dir(rootProject.layout.projectDirectory.dir("design"))
    inputs.files("package.json", "package-lock.json", "tsconfig.json")
    outputs.dir(layout.buildDirectory.dir("dist"))
}

tasks.register("build") { dependsOn(bundle) }
