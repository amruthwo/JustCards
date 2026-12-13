// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import io.github.amruthwo.justcards.core.pack.PackEntry
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackWriter
import io.github.amruthwo.justcards.core.pack.PackZip
import kotlinx.serialization.json.JsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PackZipTest {
    private fun tinyPack(): List<PackEntry> = PackWriter.entries(
        PackWriter.manifest("tester.tiny", "Tiny"),
        mapOf("game.json" to """{"mode":"freestyle","decks":[{"deck":"builtin:standard"}]}""".encodeToByteArray()),
    )

    @Test fun zipsAndReadsBack() {
        val bytes = PackZip.zip(tinyPack())
        val r = PackZip.read(bytes)
        assertIs<PackResult.Ok>(r)
        assertEquals("tester.tiny", r.pack.id)
        // The same pack zips to the same bytes, so its file can be compared and cached.
        assertTrue(bytes.contentEquals(PackZip.zip(tinyPack())))
    }

    @Test fun aSmallFileThatUnpacksHugeIsStopped() {
        val bomb = tinyPack() + PackEntry("rules/en.md", ByteArray(30 * 1024 * 1024), stored = false)
        val bytes = PackZip.zip(bomb)
        assertTrue(bytes.size < PackReader.MAX_PACK, "the test file itself is small (${bytes.size} bytes)")
        val r = PackZip.read(bytes)
        assertIs<PackResult.Bad>(r)
        assertTrue(r.reason.contains("25 MB"), r.reason)
    }

    @Test fun aCompressedMimetypeIsRefused() {
        val e = tinyPack().mapIndexed { i, p -> if (i == 0) PackEntry(p.name, p.bytes, stored = false) else p }
        val r = PackZip.read(PackZip.zip(e))
        assertIs<PackResult.Bad>(r)
        assertTrue(r.reason.contains("mimetype"), r.reason)
    }

    @Test fun notAZipIsRefused() {
        assertIs<PackResult.Bad>(PackZip.read("hello".encodeToByteArray()))
    }

    /** Every example in examples/packs (the spec's examples and the gallery's first packs) passes the checks. */
    @Test fun theExamplePacksPass() {
        val root = File("../examples/packs")
        val dirs = root.listFiles().orEmpty().filter { it.isDirectory }
        assertTrue(dirs.size >= 4, "examples found in ${root.absolutePath}")
        for (d in dirs) {
            val m = PackReader.json.parseToJsonElement(File(d, "manifest.json").readText()) as JsonObject
            val files = d.walkTopDown().filter { it.isFile && it.name != "manifest.json" }.associate { it.relativeTo(d).invariantSeparatorsPath to it.readBytes() }
            val r = PackZip.read(PackZip.zip(PackWriter.entries(JsonObject(m - "files"), files)))
            assertIs<PackResult.Ok>(r, "${d.name}: ${(r as? PackResult.Bad)?.reason}")
        }
    }
}
