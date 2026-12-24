package eu.emufii.app.gameart

/** The LZ packing of DS files: type 0x10, and type 0x11 with its longer runs. */
internal object NitroLz {
    const val MAX_OUTPUT = 16 * 1024 * 1024

    /** The unpacked bytes, or null for a damaged stream or one that would exceed [limit]. */
    fun unpack(packed: ByteArray, limit: Int = MAX_OUTPUT): ByteArray? {
        // A few games put "LZ77" or "CMPR" in front of the type byte.
        var at = if (packed.hasTag(0, "LZ77") || packed.hasTag(0, "CMPR")) 4 else 0
        if (packed.size - at < 4) return null
        val type = packed.u8(at)
        if (type != 0x10 && type != 0x11) return null
        var size = packed.u32(at) ushr 8
        at += 4
        // A length of zero moves the real one to the next four bytes.
        if (size == 0L) {
            if (packed.size - at < 4) return null
            size = packed.u32(at)
            at += 4
        }
        // The most one packed byte can stand for: 18 bytes from two, or 65808 from four.
        val most = if (type == 0x10) 9L else 16452L
        if (size < 1 || size > limit || size > most * (packed.size - at)) return null

        val out = ByteArray(size.toInt())
        var to = 0
        while (to < out.size) {
            if (at >= packed.size) return null
            val flags = packed.u8(at++)
            var bit = 0x80
            while (bit != 0 && to < out.size) {
                if (at >= packed.size) return null
                if (flags and bit == 0) {
                    out[to++] = packed[at++]
                } else {
                    val head = packed.u8(at)
                    // Type 0x11 keeps 0 and 1 to announce a longer length field.
                    val long = if (type == 0x11) head shr 4 else -1
                    val bytes = when (long) {
                        0 -> 3
                        1 -> 4
                        else -> 2
                    }
                    if (packed.size - at < bytes) return null
                    val length = when (long) {
                        0 -> ((head and 0xF) shl 4 or (packed.u8(at + 1) shr 4)) + 0x11
                        1 -> ((head and 0xF) shl 12 or (packed.u8(at + 1) shl 4) or (packed.u8(at + 2) shr 4)) + 0x111
                        else -> (head shr 4) + if (type == 0x10) 3 else 1
                    }
                    val distance = ((packed.u8(at + bytes - 2) and 0xF) shl 8 or packed.u8(at + bytes - 1)) + 1
                    at += bytes
                    if (distance > to) return null
                    repeat(minOf(length, out.size - to)) {
                        out[to] = out[to - distance]
                        to++
                    }
                }
                bit = bit shr 1
            }
        }
        return out
    }
}
