// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.packs

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Reads up to [max] bytes (fewer at the end of the stream). InputStream.readNBytes(int) is only on Android 13 and up;
 * the app runs from Android 10.
 */
fun InputStream.readUpTo(max: Int): ByteArray {
    val out = ByteArrayOutputStream(minOf(max, 64 * 1024))
    val buf = ByteArray(16 * 1024)
    var left = max
    while (left > 0) {
        val n = read(buf, 0, minOf(buf.size, left))
        if (n < 0) break
        out.write(buf, 0, n)
        left -= n
    }
    return out.toByteArray()
}
