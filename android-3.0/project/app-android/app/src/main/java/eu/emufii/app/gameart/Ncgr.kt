package eu.emufii.app.gameart

/** NCGR tiles: 8x8 blocks of palette indices at 4 or 8 bits per pixel, stored tile after tile or as one bitmap. */
internal class Ncgr private constructor(
    val bits: Int,
    val widthTiles: Int?,
    val heightTiles: Int?,
    val linear: Boolean,
    private val data: ByteArray,
    private val start: Int,
    private val length: Int,
) {
    val tiles: Int get() = length / (bits * 8)

    /** The palette index of pixel ([x], [y]) in the tile that lies [tile] tiles after byte [offset], or -1 past the data. */
    fun index(offset: Int, tile: Int, x: Int, y: Int): Int = value(offset.toLong(), tile * 64L + y * 8 + x)

    /** Pixel [pixel] in storage order counted from byte [offset]: the low half of a byte is the left pixel of its pair. */
    private fun value(offset: Long, pixel: Long): Int {
        val at = offset + if (bits == 8) pixel else pixel / 2
        if (at < 0 || at >= length) return -1
        val byte = data.u8(start + at.toInt())
        return when {
            bits == 8 -> byte
            pixel % 2 == 0L -> byte and 0xF
            else -> byte shr 4
        }
    }

    /**
     * Every tile as one picture [width] tiles wide, in palette [palette]: the width the file states, or else a square.
     * Null when the picture would pass [Raster.MAX_SIDE] or a pixel asks for a colour the palette file lacks.
     */
    fun sheet(colors: Nclr, width: Int = widthTiles ?: squareSide(), palette: Int = 0): Raster? {
        val count = tiles
        if (count == 0 || width !in 1..Raster.MAX_SIDE / 8) return null
        val height = heightTiles?.takeIf { width == widthTiles && it.toLong() * width <= count } ?: ((count + width - 1) / width)
        if (height > Raster.MAX_SIDE / 8) return null
        val pixels = IntArray(width * 8 * height * 8)
        for (y in 0 until height * 8) {
            for (x in 0 until width * 8) {
                val pixel = if (linear) y.toLong() * width * 8 + x else (y / 8 * width + x / 8) * 64L + y % 8 * 8 + x % 8
                val index = value(0, pixel)
                if (index <= 0) continue
                val color = colors.color(palette, index, bits)
                if (color == 0) return null
                pixels[y * width * 8 + x] = color
            }
        }
        return Raster(width * 8, height * 8, pixels)
    }

    private fun squareSide(): Int {
        var side = 1
        while (side * side < tiles) side *= 2
        return side
    }

    companion object {
        fun parse(file: ByteArray): Ncgr? {
            val sections = NitroSections.read(file, "RGCN") ?: return null
            val char = sections["RAHC"]?.takeIf { it.size >= 0x18 } ?: return null
            val bits = when (char.u32(0x04)) {
                3L -> 4
                4L -> 8
                else -> return null
            }
            val offset = char.u32(0x14)
            if (offset > char.size) return null
            val available = char.size - offset
            val length = char.u32(0x10).takeIf { it in 1..available } ?: available
            // 0xFFFF in both leaves the arrangement to the cells.
            val height = char.u16(0x00).takeIf { it in 1..0xFFFE }
            val width = char.u16(0x02).takeIf { it in 1..0xFFFE }
            val linear = char.u32(0x0C) and 1L == 1L
            if (linear && width == null) return null
            return Ncgr(bits, width, height, linear, char.data, char.start + offset.toInt(), length.toInt())
        }
    }
}
