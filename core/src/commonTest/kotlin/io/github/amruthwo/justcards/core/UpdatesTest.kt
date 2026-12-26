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

    @Test fun looksForUpdatesTwiceADay() {
        val now = 1_800_000_000_000L
        val hour = 3_600_000L
        assertTrue(UpdateCheck.due(now, 0))
        assertFalse(UpdateCheck.due(now, now - 11 * hour))
        assertTrue(UpdateCheck.due(now, now - 12 * hour))
        assertTrue(UpdateCheck.due(now, now + hour), "a clock set back doesn't stop the checks")
    }

    @Test fun notNowPutsAVersionOffForThreeDays() {
        val now = 1_800_000_000_000L
        val day = 24 * 3_600_000L
        assertTrue(UpdateCheck.show("0.7.0", "0.6.4", null, 0, now))
        assertFalse(UpdateCheck.show("0.6.4", "0.6.4", null, 0, now), "already installed")
        assertFalse(UpdateCheck.show("0.7.0", "0.6.4", "0.7.0", now - 2 * day, now))
        assertTrue(UpdateCheck.show("0.7.0", "0.6.4", "0.7.0", now - 3 * day, now))
        assertTrue(UpdateCheck.show("0.7.1", "0.6.4", "0.7.0", now - day, now), "a newer one still shows")
    }
}
