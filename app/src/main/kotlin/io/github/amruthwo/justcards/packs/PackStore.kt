// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.packs

import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.amruthwo.justcards.core.pack.Pack
import io.github.amruthwo.justcards.core.pack.PackReader
import io.github.amruthwo.justcards.core.pack.PackResult
import io.github.amruthwo.justcards.core.pack.PackZip
import io.github.amruthwo.justcards.core.pack.Packs
import io.github.amruthwo.justcards.play.HostTable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * The `.jcdx` packs on this phone: kept as the files they arrived as (files/packs/<key>.jcdx), checked again and
 * registered with [Packs] at start. Sharing a pack sends that same file.
 */
object PackStore {
    private const val TAG = "PackStore"
    private lateinit var dir: File
    private val _packs = MutableStateFlow<List<Pack>>(emptyList())
    /** Every pack here, newest version of each id first in name order. */
    val packs: StateFlow<List<Pack>> = _packs.asStateFlow()

    fun init(c: Context) {
        dir = File(c.filesDir, "packs").apply { mkdirs() }
        for (f in dir.listFiles().orEmpty().filter { it.name.endsWith(".jcdx") }) {
            when (val r = PackZip.read(f.readBytes())) {
                is PackResult.Ok -> Packs.register(r.pack)
                is PackResult.Bad -> { Log.w(TAG, "Dropping ${f.name}: ${r.reason}"); f.delete() }
            }
        }
        refresh()
    }

    private fun refresh() { _packs.value = Packs.all().sortedWith(compareBy({ it.name().lowercase() }, { -it.manifest.version })) }

    /** What reading a file gave: a pack ready to add (with the version already here, if any), or why not. */
    sealed interface Incoming {
        class Ready(val pack: Pack, val bytes: ByteArray, val existing: Pack?) : Incoming
        class Refused(val reason: String) : Incoming
    }

    /** Reads [uri] (a file opened or shared from another app) and checks it, without adding it. */
    fun read(c: Context, uri: Uri): Incoming {
        val bytes = try {
            c.contentResolver.openInputStream(uri)?.use { it.readNBytes((PackReader.MAX_PACK + 1).toInt()) } ?: return Incoming.Refused("That file couldn't be opened.")
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read $uri", e)
            return Incoming.Refused("That file couldn't be opened.")
        }
        return when (val r = PackZip.read(bytes)) {
            is PackResult.Bad -> Incoming.Refused(r.reason)
            is PackResult.Ok -> Incoming.Ready(r.pack, bytes, Packs.latest(r.pack.id))
        }
    }

    /** Adds a checked pack. An older version of the same pack is removed, unless the table is using it. */
    fun add(incoming: Incoming.Ready) {
        val p = incoming.pack
        val f = File(dir, "${p.key}.jcdx")
        val tmp = File(dir, "${p.key}.tmp")
        tmp.writeBytes(incoming.bytes)
        tmp.renameTo(f)
        Packs.register(p)
        for (old in Packs.all().filter { it.id == p.id && it.key != p.key && it.manifest.version < p.manifest.version }) {
            if (!inUse(old)) remove(old.key)
        }
        refresh()
    }

    /** Whether the table's game (or its cards) comes from [p]. */
    fun inUse(p: Pack): Boolean {
        val s = HostTable.table.value.state
        return s.game == p.gameId || s.cards.values.any { it.face?.startsWith("pack/${p.key}/") == true }
    }

    /** Removes a pack; false if the table is using it. */
    fun delete(key: String): Boolean {
        val p = Packs.get(key) ?: return true
        if (inUse(p)) return false
        remove(key)
        refresh()
        return true
    }

    private fun remove(key: String) {
        Packs.unregister(key)
        File(dir, "$key.jcdx").delete()
    }

    /** The pack's file, for sharing. */
    fun file(key: String): File = File(dir, "$key.jcdx")
}
