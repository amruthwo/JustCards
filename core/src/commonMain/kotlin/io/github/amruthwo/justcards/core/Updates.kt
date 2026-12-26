// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlinx.serialization.Serializable

/** What an Android host runs, served at GET /version so other phones can update from it without internet. */
@Serializable
data class AppBuild(val applicationId: String, val versionName: String, val versionCode: Int) {
    /** Whether this build can replace [installedVersion] of [installedId] (same app id, newer version). */
    fun canUpdate(installedId: String, installedVersion: String) = applicationId == installedId && Versions.isNewer(versionName, installedVersion)
}

/**
 * When the app looks for an update by itself, and when it shows one it found. Times are in milliseconds since 1970;
 * a clock set back counts as time passed, so a wrong date never stops the checks for good.
 */
object UpdateCheck {
    const val EVERY = 12 * 3_600_000L
    const val SNOOZE = 3 * 24 * 3_600_000L

    /** Whether to ask GitHub again: the last answer (at [checkedAt], 0 = never) is over twelve hours old. */
    fun due(now: Long, checkedAt: Long) = checkedAt <= 0 || now < checkedAt || now - checkedAt >= EVERY

    /** Whether to show [found]: newer than [installed], and not put off with "Not now" ([snoozed], at [snoozedAt]) in the last three days. */
    fun show(found: String, installed: String, snoozed: String?, snoozedAt: Long, now: Long) =
        Versions.isNewer(found, installed) && !(found == snoozed && now >= snoozedAt && now - snoozedAt < SNOOZE)
}

object Versions {
    /** "v0.2.0" and "0.10.1-debug" style versions: numbers compared one by one; a suffix after "-" is ignored. */
    fun parse(v: String): List<Int> = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

    fun isNewer(candidate: String, installed: String): Boolean {
        val a = parse(candidate); val b = parse(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** The APK to download from a GitHub release: ours, never a debug build. */
    fun pickApk(names: List<String>): String? = names.filter { it.endsWith(".apk") && !it.contains("debug", ignoreCase = true) }
        .sortedByDescending { it.contains("JustCards", ignoreCase = true) }.firstOrNull()
}
