package eu.emufii.app.gameart

/** NCER cells: pictures the game assembles from hardware sprites, each sprite a rectangle cut out of the tiles. */
internal class Ncer private constructor(private val cells: List<List<Sprite>?>, private val boundary: Int, private val tiled: Boolean) {

    private class Sprite(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val tile: Int,
        val palette: Int,
        val priority: Int,
        val flipX: Boolean,
        val flipY: Boolean,
        val eightBit: Boolean,
        val hidden: Boolean,
    )

    val count: Int get() = cells.size

    /**
     * Cell [cell] as one picture the size of its sprites' bounding box. Null when the cell uses what is not drawn here
     * (scaled or bitmap sprites, bitmap tiles), reaches past the tiles, or asks for a colour the palette file lacks.
     */
    fun render(cell: Int, tiles: Ncgr, colors: Nclr, track: List<Int> = listOf(cell)): Raster? {
        val sprites = cells.getOrNull(cell)?.filterNot { it.hidden } ?: return null
        if (sprites.isEmpty() || tiles.linear || sprites.any { it.eightBit != (tiles.bits == 8) }) return null
        val bounds = track.distinct().flatMap { cells.getOrNull(it).orEmpty() }.filterNot { it.hidden }
        if (bounds.isEmpty()) return null
        val left = bounds.minOf { it.x }
        val top = bounds.minOf { it.y }
        val width = bounds.maxOf { it.x + it.width } - left
        val height = bounds.maxOf { it.y + it.height } - top
        if (width > Raster.MAX_SIDE || height > Raster.MAX_SIDE) return null
        val pixels = IntArray(width * height)
        // The first sprite of a cell is in front of the next ones, and a lower priority number in front of a higher.
        for (sprite in sprites.asReversed().sortedByDescending { it.priority }) {
            // Without a second set of 256 colours, the palette number of a 256-colour sprite means nothing.
            val palette = if (sprite.eightBit && !colors.has(sprite.palette, 8)) 0 else sprite.palette
            for (y in 0 until sprite.height) {
                for (x in 0 until sprite.width) {
                    val fromX = if (sprite.flipX) sprite.width - 1 - x else x
                    val fromY = if (sprite.flipY) sprite.height - 1 - y else y
                    val stride = if (tiled) 128 / tiles.bits else sprite.width / 8
                    val tile = fromY / 8 * stride + fromX / 8
                    val index = tiles.index(sprite.tile * boundary, tile, fromX % 8, fromY % 8)
                    if (index < 0) return null
                    if (index == 0) continue
                    val color = colors.color(palette, index, tiles.bits)
                    if (color == 0) return null
                    pixels[(sprite.y - top + y) * width + sprite.x - left + x] = color
                }
            }
        }
        return Raster(width, height, pixels)
    }

    companion object {
        const val MAX_CELLS = 1024
        const val MAX_SPRITES = 128

        private val WIDTHS = arrayOf(intArrayOf(8, 16, 32, 64), intArrayOf(16, 32, 32, 64), intArrayOf(8, 8, 16, 32))
        private val HEIGHTS = arrayOf(intArrayOf(8, 16, 32, 64), intArrayOf(8, 8, 16, 32), intArrayOf(16, 32, 32, 64))

        /** The first [MAX_CELLS] cells; null for a bank whose tiles are numbered in a way this reader does not follow. */
        fun parse(file: ByteArray): Ncer? {
            val sections = NitroSections.read(file, "RECN") ?: return null
            val bank = sections["KBEC"]?.takeIf { it.size >= 0x18 } ?: return null
            val count = bank.u16(0x00)
            val record = when (bank.u16(0x02)) {
                0 -> 8
                1 -> 16
                else -> return null
            }
            val table = bank.u32(0x04)
            // Mapping 4 uses a fixed 1024-byte row in object memory.
            val mapping = bank.u32(0x08)
            if (mapping > 4 || bank.u32(0x0C) != 0L) return null
            if (table > bank.size || count * record > bank.size - table) return null
            val sprites = table + count * record
            val cells = List(minOf(count, MAX_CELLS)) { cell ->
                val at = table.toInt() + cell * record
                val number = bank.u16(at)
                val first = sprites + bank.u32(at + 4)
                if (number > MAX_SPRITES || first > bank.size || number * 6 > bank.size - first) return@List null
                val list = ArrayList<Sprite>(number)
                for (i in 0 until number) list += sprite(bank, first.toInt() + i * 6) ?: return@List null
                list
            }
            return Ncer(cells, if (mapping == 4L) 32 else 32 shl mapping.toInt(), mapping == 4L)
        }

        private fun sprite(bank: NitroSection, at: Int): Sprite? {
            val a = bank.u16(at)
            val b = bank.u16(at + 2)
            val c = bank.u16(at + 4)
            val shape = a shr 14
            val size = b shr 14
            val mode = a shr 10 and 3
            // A scaled or rotated sprite takes its transform from the animation, a bitmap one its pixels from elsewhere.
            if (a and 0x100 != 0 || mode == 3 || shape == 3) return null
            return Sprite(
                x = (b and 0x1FF).let { if (it >= 0x100) it - 0x200 else it },
                y = (a and 0xFF).let { if (it >= 0x80) it - 0x100 else it },
                width = WIDTHS[shape][size],
                height = HEIGHTS[shape][size],
                tile = c and 0x3FF,
                palette = c shr 12,
                priority = c shr 10 and 3,
                flipX = b and 0x1000 != 0,
                flipY = b and 0x2000 != 0,
                eightBit = a and 0x2000 != 0,
                // Switched off, or a window shape that masks other sprites without showing.
                hidden = a and 0x200 != 0 || mode == 2,
            )
        }
    }
}
