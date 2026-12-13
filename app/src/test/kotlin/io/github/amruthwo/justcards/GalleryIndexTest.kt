// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards

import io.github.amruthwo.justcards.packs.Gallery
import kotlinx.serialization.json.Json
import java.io.File
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** The app reads the gallery index that tools/gallery.sh writes (docs/gallery/index.json). */
class GalleryIndexTest {
    @Test
    fun readsTheGalleryIndex() {
        val f = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs/gallery/index.json") }.first { it.exists() }
        val idx = Json { ignoreUnknownKeys = true; explicitNulls = false }.decodeFromString(Gallery.Index.serializer(), f.readText())
        assertTrue(idx.packs.size >= 4)
        val climb = idx.packs.first { it.id == "justcards.number-climb" }
        assertEquals(listOf("justcards.number-cards"), climb.needs())
        assertTrue(idx.packs.all { it.sha256.length == 64 && it.file.startsWith("packs/") })
    }
}
