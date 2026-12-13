// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.devhost

import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackWriter
import io.github.amruthwo.justcards.core.pack.PackZip
import kotlinx.serialization.json.JsonObject
import java.io.File
import kotlin.system.exitProcess

/**
 * Builds `.jcdx` packs from folders, and checks pack files.
 *   build <folder> <out.jcdx>   the folder holds manifest.json (its "files" is filled in) and the pack's other files
 *   check <file.jcdx>...         reads each pack as the app would and says whether it passes
 *   gallery <dir> [--base <old index.json>] [--check]
 *                                checks every pack in <dir>/packs, writes <dir>/index.json and <dir>/thumbs/, and prints a
 *                                report for the reviewer (credits, audience, size). With --base, an updated pack must
 *                                raise its version. With --check, fails if index.json or thumbs/ would change.
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "build" -> {
            val dir = File(args[1]); val out = File(args[2])
            val manifest = PackReader.json.parseToJsonElement(File(dir, "manifest.json").readText()) as JsonObject
            val files = dir.walkTopDown().filter { it.isFile && it.name != "manifest.json" && !it.name.startsWith(".") }
                .associate { it.relativeTo(dir).invariantSeparatorsPath to it.readBytes() }
            val bytes = PackZip.zip(PackWriter.entries(JsonObject(manifest - "files"), files))
            when (val r = PackZip.read(bytes)) {
                is PackResult.Ok -> { out.parentFile?.mkdirs(); out.writeBytes(bytes); println("${out.path}: ${bytes.size} bytes, key ${r.pack.key}") }
                is PackResult.Bad -> { System.err.println("${dir.path}: ${r.reason}"); exitProcess(1) }
            }
        }
        "check" -> {
            var bad = false
            for (f in args.drop(1)) when (val r = PackZip.read(File(f).readBytes())) {
                is PackResult.Ok -> println("$f: ok, ${r.pack.id} version ${r.pack.manifest.version}, key ${r.pack.key}")
                is PackResult.Bad -> { println("$f: refused: ${r.reason}"); bad = true }
            }
            if (bad) exitProcess(1)
        }
        "gallery" -> exitProcess(Gallery.run(File(args[1]), args.indexOf("--base").takeIf { it > 0 }?.let { File(args[it + 1]) }, "--check" in args))
        else -> { System.err.println("usage: build <folder> <out.jcdx> | check <file.jcdx>... | gallery <dir> [--base old.json] [--check]"); exitProcess(2) }
    }
}
