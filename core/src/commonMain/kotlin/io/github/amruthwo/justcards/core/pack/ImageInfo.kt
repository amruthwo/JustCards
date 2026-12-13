// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.core.pack

/**
 * What a picture is, read from its first bytes without decoding it: the type, the size in pixels, and whether it
 * moves. Packs may hold only still PNG, WebP and JPEG pictures (docs/jcdx-format.md section 5.1).
 */
data class ImageInfo(val type: String, val width: Int, val height: Int, val animated: Boolean) {
    companion object {
        const val PNG = "png"
        const val WEBP = "webp"
        const val JPEG = "jpeg"

        /** Null when [b] is not a PNG, WebP or JPEG picture we can read the size of. */
        fun of(b: ByteArray): ImageInfo? = runCatching { png(b) ?: webp(b) ?: jpeg(b) }.getOrNull()

        private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xff
        private fun be16(b: ByteArray, i: Int) = (u8(b, i) shl 8) or u8(b, i + 1)
        private fun be32(b: ByteArray, i: Int) = (u8(b, i) shl 24) or (u8(b, i + 1) shl 16) or (u8(b, i + 2) shl 8) or u8(b, i + 3)
        private fun le16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)
        private fun le24(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8) or (u8(b, i + 2) shl 16)
        private fun le32(b: ByteArray, i: Int) = le24(b, i) or (u8(b, i + 3) shl 24)
        private fun tag(b: ByteArray, i: Int) = (0 until 4).map { b[i + it].toInt().toChar() }.joinToString("")

        private val PNG_SIG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        private fun png(b: ByteArray): ImageInfo? {
            if (b.size < 33 || !b.copyOfRange(0, 8).contentEquals(PNG_SIG) || tag(b, 12) != "IHDR") return null
            val w = be32(b, 16); val h = be32(b, 20)
            // An animated PNG has an acTL chunk before its first IDAT.
            var i = 8; var animated = false
            while (i + 8 <= b.size) {
                val len = be32(b, i); val t = tag(b, i + 4)
                if (t == "acTL") { animated = true; break }
                if (t == "IDAT" || t == "IEND" || len < 0) break
                i += 12 + len
            }
            return ImageInfo(PNG, w, h, animated)
        }

        private fun webp(b: ByteArray): ImageInfo? {
            if (b.size < 30 || tag(b, 0) != "RIFF" || tag(b, 8) != "WEBP") return null
            return when (tag(b, 12)) {
                "VP8 " -> ImageInfo(WEBP, le16(b, 26) and 0x3fff, le16(b, 28) and 0x3fff, false)
                "VP8L" -> {
                    if (u8(b, 20) != 0x2f) return null
                    val bits = le32(b, 21)
                    ImageInfo(WEBP, (bits and 0x3fff) + 1, ((bits ushr 14) and 0x3fff) + 1, false)
                }
                "VP8X" -> ImageInfo(WEBP, le24(b, 24) + 1, le24(b, 27) + 1, (u8(b, 20) and 0x02) != 0)
                else -> null
            }
        }

        private fun jpeg(b: ByteArray): ImageInfo? {
            if (b.size < 4 || u8(b, 0) != 0xff || u8(b, 1) != 0xd8) return null
            var i = 2
            while (i + 9 < b.size) {
                if (u8(b, i) != 0xff) return null
                val m = u8(b, i + 1)
                if (m == 0xff) { i++; continue }
                if (m == 0xd8 || m in 0xd0..0xd7 || m == 0x01) { i += 2; continue }
                val len = be16(b, i + 2)
                // Start of frame: every SOFn except DHT (c4), JPG (c8) and DAC (cc).
                if (m in 0xc0..0xcf && m != 0xc4 && m != 0xc8 && m != 0xcc) return ImageInfo(JPEG, be16(b, i + 7), be16(b, i + 5), false)
                if (m == 0xda || m == 0xd9 || len < 2) return null
                i += 2 + len
            }
            return null
        }
    }
}
