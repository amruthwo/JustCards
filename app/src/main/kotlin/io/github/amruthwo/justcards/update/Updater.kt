// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.amruthwo.justcards.BuildConfig
import io.github.amruthwo.justcards.core.AppBuild
import io.github.amruthwo.justcards.core.HOST_PORT
import io.github.amruthwo.justcards.core.UpdateCheck
import io.github.amruthwo.justcards.core.Versions
import io.github.amruthwo.justcards.core.Wire
import io.github.amruthwo.justcards.Settings as Prefs
import io.github.amruthwo.justcards.host.FoundGame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates from GitHub releases, or from a nearby phone's own APK (no internet needed). Only an APK signed with the
 * same key as the installed app can update it; Android enforces that. The app looks for a new release when it opens, at
 * most twice a day (Settings can turn that off), and at a host's version when this phone joins it (local, no internet).
 * Nothing is downloaded until the person taps Update.
 */
object Updater {
    const val REPO = BuildConfig.GITHUB_REPO
    const val RELEASES_URL = "https://github.com/$REPO/releases"
    private const val USER_AGENT = "JustCards-Updater"

    data class Release(val version: String, val notes: String, val apkUrl: String, val pageUrl: String)

    @Serializable private data class GhAsset(val name: String, val browser_download_url: String)
    @Serializable private data class GhRelease(
        val tag_name: String, val body: String? = null, val html_url: String,
        val draft: Boolean = false, val prerelease: Boolean = false, val assets: List<GhAsset> = emptyList(),
    )

    fun thisBuild(c: Context) = AppBuild(c.packageName, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)

    /** This phone's own installed APK, served to other phones at /apk. */
    fun ownApk(c: Context): File = File(c.applicationInfo.sourceDir)

    /** The latest release if it is newer than this build and has an APK, else null. Throws on network trouble. */
    suspend fun checkGitHub(): Release? = withContext(Dispatchers.IO) {
        val conn = open(URL("https://api.github.com/repos/$REPO/releases/latest"), 15_000)
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (conn.responseCode == 404) return@withContext null // no releases yet
            if (conn.responseCode !in 200..299) error("GitHub said HTTP ${conn.responseCode}")
            val rel = Wire.json.decodeFromString(GhRelease.serializer(), conn.inputStream.bufferedReader().readText())
            if (!Versions.isNewer(rel.tag_name, BuildConfig.VERSION_NAME)) return@withContext null
            val name = Versions.pickApk(rel.assets.map { it.name }) ?: return@withContext null
            Release(rel.tag_name.removePrefix("v"), rel.body.orEmpty(), rel.assets.first { it.name == name }.browser_download_url, rel.html_url)
        } finally {
            conn.disconnect()
        }
    }

    private val _available = MutableStateFlow<Release?>(null)
    /** A newer version to offer on the home screen, or null. */
    val available: StateFlow<Release?> = _available.asStateFlow()

    /** Shows what the last check found, then asks GitHub again if that was over twelve hours ago. No internet: tries next time. */
    suspend fun autoCheck() {
        if (!Prefs.autoUpdate.value) { _available.value = null; return }
        offer()
        if (!UpdateCheck.due(System.currentTimeMillis(), Prefs.updateCheckedAt)) return
        val r = try { checkGitHub() } catch (e: CancellationException) { throw e } catch (e: Exception) { return }
        Prefs.setUpdateAnswer(System.currentTimeMillis(), r?.version, r?.apkUrl, r?.pageUrl)
        offer()
    }

    private fun offer() {
        val (snoozed, at) = Prefs.updateSnoozed
        _available.value = Prefs.updateFound
            ?.takeIf { (v) -> UpdateCheck.show(v, BuildConfig.VERSION_NAME, snoozed, at, System.currentTimeMillis()) }
            ?.let { (v, apk, page) -> Release(v, "", apk, page) }
    }

    /** "Not now": this version isn't offered again for three days. */
    fun snooze(version: String) {
        Prefs.snoozeUpdate(version, System.currentTimeMillis())
        _available.value = null
    }

    /** Asks a host phone what it runs; returns it if it can update this phone. */
    suspend fun checkPeer(c: Context, host: String, port: Int = HOST_PORT): AppBuild? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = open(URL("http://$host:$port/version"), 5_000)
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                Wire.json.decodeFromString(AppBuild.serializer(), conn.inputStream.bufferedReader().readText())
                    .takeIf { it.canUpdate(c.packageName, BuildConfig.VERSION_NAME) }
            } finally { conn.disconnect() }
        }.getOrNull()
    }

    /** A phone nearby with a newer version than this one, and the version. */
    data class Nearby(val game: FoundGame, val build: AppBuild)

    /** The newest version among the hosts found on this network, if newer than this one. No internet needed. */
    suspend fun checkNearby(c: Context, games: List<FoundGame>): Nearby? = coroutineScope {
        games.distinctBy { it.address }.map { g -> async { checkPeer(c, g.address, g.port)?.let { Nearby(g, it) } } }.awaitAll()
            .filterNotNull().maxWithOrNull { a, b -> if (Versions.isNewer(a.build.versionName, b.build.versionName)) 1 else if (Versions.isNewer(b.build.versionName, a.build.versionName)) -1 else 0 }
    }

    fun peerApkUrl(host: String, port: Int = HOST_PORT) = "http://$host:$port/apk"

    private fun open(url: URL, readTimeout: Int) = (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        setRequestProperty("User-Agent", USER_AGENT)
        connectTimeout = 10_000
        this.readTimeout = readTimeout
    }

    /** Downloads an APK into the cache, reporting progress 0..1. */
    suspend fun download(c: Context, url: String, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(c.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "justcards-update.apk")
        // Follow redirects by hand: GitHub sends release downloads to another host.
        var current = URL(url)
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = open(current, 30_000)
            if (conn.responseCode !in 300..399) break
            val loc = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            if (++hops > 5) error("too many redirects")
            current = URL(current, loc)
        }
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            conn.inputStream.use { inp ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        out
    }

    /** True if the system will let us open the installer (Android asks the person once). */
    fun canInstall(c: Context): Boolean = c.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(c: Context) {
        c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun install(c: Context, apk: File) {
        val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", apk)
        @Suppress("DEPRECATION")
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        c.startActivity(intent)
    }
}
