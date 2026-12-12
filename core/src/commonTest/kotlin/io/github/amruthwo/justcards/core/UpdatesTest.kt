// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdatesTest {
    @Test
    fun versionsCompareByNumber() {
        assertTrue(Versions.isNewer("v0.10.0", "0.9.3"))
        assertTrue(Versions.isNewer("0.1.1", "0.1"))
        assertFalse(Versions.isNewer("0.1.0", "0.1.0-debug"))
        assertFalse(Versions.isNewer("0.0.9", "0.1.0"))
    }

    @Test
    fun onlyTheSameAppUpdates() {
        assertTrue(AppBuild("io.github.amruthwo.justcards", "0.2.0", 3).canUpdate("io.github.amruthwo.justcards", "0.1.0"))
        assertFalse(AppBuild("io.github.amruthwo.justcards.debug", "0.2.0", 3).canUpdate("io.github.amruthwo.justcards", "0.1.0"))
    }

    @Test
    fun picksTheReleaseApk() {
        assertEquals("JustCards-0.1.0.apk", Versions.pickApk(listOf("JustCards-0.1.0-debug.apk", "notes.txt", "JustCards-0.1.0.apk")))
    }
}
