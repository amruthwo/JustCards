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

// The deck builder on GitHub Pages (docs/builder/builder.js): the TypeScript editor plus the app's own pack checker,
// compiled from core to JavaScript. The output is committed, since Pages serves docs/ as it is.
tasks.register<NpmTask>("builder") {
    description = "Bundles the website's deck builder into docs/builder/builder.js."
    dependsOn(tasks.named("npmInstall"), ":core:jsNodeProductionLibraryDistribution")
    args.set(listOf("run", "builder"))
    inputs.dir("src")
    inputs.dir(rootProject.layout.projectDirectory.dir("core/build/dist/js/productionLibrary"))
    outputs.file(rootProject.layout.projectDirectory.file("docs/builder/builder.js"))
}

// Solo play on GitHub Pages (docs/play/): the web client with the engine running in the page (web/src/solo.ts).
// The output is committed, as for the deck builder.
tasks.register<NpmTask>("solo") {
    description = "Builds solo play for the website into docs/play/."
    dependsOn(tasks.named("npmInstall"), ":core:jsNodeProductionLibraryDistribution")
    args.set(listOf("run", "solo"))
    inputs.dir("src")
    inputs.dir("static")
    inputs.dir(rootProject.layout.projectDirectory.dir("design"))
    inputs.dir(rootProject.layout.projectDirectory.dir("core/build/dist/js/productionLibrary"))
    outputs.dir(rootProject.layout.projectDirectory.dir("docs/play"))
}
