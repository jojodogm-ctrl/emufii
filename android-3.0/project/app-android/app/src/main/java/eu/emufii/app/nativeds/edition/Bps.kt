package eu.emufii.app.nativeds.edition

import java.util.zip.CRC32

/** beat BPS: "BPS1", varint sizes, then SourceRead/TargetRead/SourceCopy/TargetCopy actions, three CRC32 at the end. */
object Bps {
    class Invalid(message: String) : IllegalArgumentException(message)

    fun targetSize(patch: ByteArray): Long {
        val reader = Reader(patch)
        reader.header()
        reader.number()
        return reader.number()
    }

    fun apply(source: ByteArray, patch: ByteArray): ByteArray {
        if (patch.size < 4 + 3 + 12) throw Invalid("patch too short")
        if (crc(patch, 0, patch.size - 4) != le32(patch, patch.size - 4)) throw Invalid("patch checksum")
        val reader = Reader(patch)
        reader.header()
        val sourceSize = reader.number()
        val targetSize = reader.number()
        reader.skip(reader.number())
        if (sourceSize != source.size.toLong()) throw Invalid("source size")
        if (crc(source, 0, source.size) != le32(patch, patch.size - 12)) throw Invalid("source checksum")
        if (targetSize > Int.MAX_VALUE) throw Invalid("target size")
        val target = ByteArray(targetSize.toInt())
        var output = 0
        var sourceRelative = 0L
        var targetRelative = 0L
        val end = patch.size - 12
        while (reader.position < end) {
            val data = reader.number()
            val length = (data ushr 2) + 1
            if (output + length > target.size) throw Invalid("action past the target")
            val count = length.toInt()
            when ((data and 3L).toInt()) {
                0 -> {
                    if (output + count > source.size) throw Invalid("source read past the source")
                    System.arraycopy(source, output, target, output, count)
                }
                1 -> {
                    if (reader.position + count > end) throw Invalid("target read past the patch")
                    System.arraycopy(patch, reader.position, target, output, count)
                    reader.position += count
                }
                2 -> {
                    sourceRelative += reader.signed()
                    if (sourceRelative < 0 || sourceRelative + count > source.size) throw Invalid("source copy out of range")
                    System.arraycopy(source, sourceRelative.toInt(), target, output, count)
                    sourceRelative += count
                }
                else -> {
                    targetRelative += reader.signed()
                    if (targetRelative < 0 || targetRelative >= output) throw Invalid("target copy out of range")
                    // Overlapping on purpose: a run of one byte repeats it, so byte by byte, never arraycopy.
                    var from = targetRelative.toInt()
                    for (i in 0 until count) target[output + i] = target[from++]
                    targetRelative += count
                }
            }
            output += count
        }
        if (reader.position != end || output != target.size) throw Invalid("patch ended early")
        if (crc(target, 0, target.size) != le32(patch, patch.size - 8)) throw Invalid("target checksum")
        return target
    }

    private class Reader(val bytes: ByteArray) {
        var position = 0

        fun header() {
            if (bytes.size < 4 || bytes[0] != 'B'.code.toByte() || bytes[1] != 'P'.code.toByte() ||
                bytes[2] != 'S'.code.toByte() || bytes[3] != '1'.code.toByte()) throw Invalid("not a BPS patch")
            position = 4
        }

        fun number(): Long {
            var value = 0L
            var shift = 1L
            while (true) {
                if (position >= bytes.size) throw Invalid("truncated number")
                val x = bytes[position++].toInt() and 0xff
                value += (x and 0x7f) * shift
                if (x and 0x80 != 0) break
                shift = shift shl 7
                value += shift
                if (shift > (1L shl 49)) throw Invalid("number too large")
            }
            return value
        }

        fun signed(): Long {
            val n = number()
            return if (n and 1L != 0L) -(n ushr 1) else n ushr 1
        }

        fun skip(count: Long) {
            if (count < 0 || position + count > bytes.size) throw Invalid("metadata past the patch")
            position += count.toInt()
        }
    }

    private fun crc(bytes: ByteArray, offset: Int, length: Int): Long = CRC32().apply { update(bytes, offset, length) }.value

    private fun le32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xff) or ((bytes[at + 1].toLong() and 0xff) shl 8) or
            ((bytes[at + 2].toLong() and 0xff) shl 16) or ((bytes[at + 3].toLong() and 0xff) shl 24)
}
