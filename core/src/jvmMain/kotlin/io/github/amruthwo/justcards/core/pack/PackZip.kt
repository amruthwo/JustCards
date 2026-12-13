// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Unzips and zips `.jcdx` packs on the JVM (Android and devhost). Reading counts bytes as they come out, so a
 * small file that would unpack to gigabytes is stopped at [PackReader.MAX_UNPACKED] without trusting the headers.
 */
object PackZip {
    class TooBig(message: String) : Exception(message)

    /** Reads a pack file. Null with a reason in [PackResult.Bad] when it can't be unpacked or fails a check. */
    fun read(bytes: ByteArray): PackResult {
        if (bytes.size > PackReader.MAX_PACK) return PackResult.Bad("The pack is larger than 10 MB.")
        val entries = try { unzip(bytes) } catch (e: TooBig) { return PackResult.Bad(e.message ?: "The pack is too large.") }
            catch (e: Exception) { return PackResult.Bad("This file isn't a pack, or it is damaged.") }
        return PackReader.read(entries)
    }

    fun unzip(bytes: ByteArray): List<PackEntry> {
        val out = mutableListOf<PackEntry>()
        var total = 0L
        val buf = ByteArray(16 * 1024)
        ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (out.size >= PackReader.MAX_ENTRIES) throw TooBig("The pack has more than ${PackReader.MAX_ENTRIES} files.")
                if (e.method != ZipEntry.STORED && e.method != ZipEntry.DEFLATED) throw TooBig("The pack uses a kind of compression that isn't allowed.")
                val data = ByteArrayOutputStream()
                while (true) {
                    val n = zin.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > PackReader.MAX_UNPACKED) throw TooBig("The pack unpacks to more than 25 MB.")
                    data.write(buf, 0, n)
                }
                out += PackEntry(e.name, data.toByteArray(), e.method == ZipEntry.STORED)
            }
        }
        return out
    }

    fun zip(entries: List<PackEntry>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zout ->
            for (p in entries) {
                val e = ZipEntry(p.name)
                e.time = 315532800000L // 1980-01-01: the same bytes every time
                if (p.stored) {
                    e.method = ZipEntry.STORED
                    e.size = p.bytes.size.toLong(); e.compressedSize = e.size
                    e.crc = CRC32().apply { update(p.bytes) }.value
                } else e.method = ZipEntry.DEFLATED
                zout.putNextEntry(e)
                zout.write(p.bytes)
                zout.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
