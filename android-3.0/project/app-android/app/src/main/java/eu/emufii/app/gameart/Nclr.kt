package eu.emufii.app.gameart

/** An NCLR palette as opaque ARGB, addressed the way the hardware does: in rows of 16 colours, 16 rows to a set of 256. */
internal class Nclr private constructor(private val colors: IntArray, private val rows: IntArray) {

    /** Whether the file holds palette [palette] for tiles of [bits] per pixel. */
    fun has(palette: Int, bits: Int): Boolean = start(if (bits == 8) palette * 16 else palette) >= 0

    /** The colour of pixel value [index] in palette [palette] for tiles of [bits] per pixel, or 0 when the file lacks it. */
    fun color(palette: Int, index: Int, bits: Int): Int {
        val start = start(if (bits == 8) palette * 16 + (index shr 4) else palette)
        return if (start < 0) 0 else colors[start + (index and 0xF)]
    }

    private fun start(row: Int): Int = if (row in rows.indices) rows[row] else -1

    companion object {
        private const val MAX_COLORS = 16 * 256
        private const val MAX_ROWS = MAX_COLORS / 16

        fun parse(file: ByteArray): Nclr? {
            val sections = NitroSections.read(file, "RLCN") ?: return null
            val palette = sections["TTLP"]?.takeIf { it.size >= 0x10 } ?: return null
            val offset = palette.u32(0x0C)
            if (offset > palette.size) return null
            // The colours run to the end of the section; the length stored beside the offset is not relied on.
            val count = minOf((palette.size - offset.toInt()) / 2, MAX_COLORS)
            if (count == 0) return null
            val colors = IntArray((count + 15) / 16 * 16)
            for (i in 0 until count) colors[i] = argb(palette.u16(offset.toInt() + i * 2))

            // Depth 4 stores sets of 256 colours, anything else rows of 16.
            val unit = if (palette.u32(0x00) == 4L) 16 else 1
            val numbers = sections["PMCP"]?.let { numbers(it) ?: return null }
            val rows = IntArray(MAX_ROWS) { -1 }
            for (stored in 0 until (count + unit * 16 - 1) / (unit * 16)) {
                val number = if (numbers == null) stored else numbers.getOrElse(stored) { -1 }
                if (number < 0) continue
                for (part in 0 until unit) {
                    val row = number * unit + part
                    val start = (stored * unit + part) * 16
                    if (row < MAX_ROWS && start < count && rows[row] < 0) rows[row] = start
                }
            }
            return Nclr(colors, rows)
        }

        /** A file that keeps only some of the palettes lists the number each of them goes by. */
        private fun numbers(map: NitroSection): IntArray? {
            if (map.size < 8) return null
            val count = map.u16(0x00)
            val offset = map.u32(0x04)
            if (count > MAX_ROWS || offset > map.size || count * 2 > map.size - offset) return null
            return IntArray(count) { map.u16(offset.toInt() + it * 2) }
        }

        /** 15-bit colour, red in the low bits. */
        private fun argb(color: Int): Int =
            (0xFF shl 24) or (expand(color and 0x1F) shl 16) or (expand(color shr 5 and 0x1F) shl 8) or expand(color shr 10 and 0x1F)

        private fun expand(five: Int): Int = (five shl 3) or (five shr 2)
    }
}
