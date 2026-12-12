// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core

import kotlinx.serialization.Serializable

/** What an Android host runs, served at GET /version so other phones can update from it without internet. */
@Serializable
data class AppBuild(val applicationId: String, val versionName: String, val versionCode: Int) {
    /** Whether this build can replace [installedVersion] of [installedId] (same app id, newer version). */
    fun canUpdate(installedId: String, installedVersion: String) = applicationId == installedId && Versions.isNewer(versionName, installedVersion)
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
