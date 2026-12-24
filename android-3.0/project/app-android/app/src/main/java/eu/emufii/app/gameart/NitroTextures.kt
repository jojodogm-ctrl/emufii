package eu.emufii.app.gameart

internal object NitroTextures {
    fun read(file: ByteArray, more: () -> Boolean, emit: (String, Raster) -> Unit) {
        val data = if (container(file)) file else NitroLz.unpack(file)?.takeIf(::container) ?: return
        if (data.size < 16) return
        val table = data.u16(12)
        val count = data.u16(14)
        if (table < 16 || table + 4 * count > data.size) return
        val start = (0 until count).firstNotNullOfOrNull { index ->
            data.u32(table + 4 * index).takeIf { it <= data.size - HEADER }?.toInt()
                ?.takeIf { data.hasTag(it, "TEX0") }
        } ?: return
        val length = data.u32(start + 4)
        if (length !in HEADER.toLong()..(data.size - start).toLong()) return
        val block = Block(data, start, length.toInt())
        val palettes = block.entries(block.short(0x34), 4).map { Palette(it.name, block.short(it.offset) * 8) }
        var remaining = NitroArt.MAX_PIXELS
        for (entry in block.entries(block.short(0x0E), 8)) {
            if (!more()) break
            val flags = block.word(entry.offset).toInt()
            val format = flags ushr 26 and 7
            val width = 8 shl (flags ushr 20 and 7)
            val height = 8 shl (flags ushr 23 and 7)
            if (format == 0 || width > MAX_SIDE || height > MAX_SIDE) continue
            val texture = Texture(format, width, height, (flags and 0xFFFF) * 8, flags and (1 shl 29) != 0)
            val choices = if (format == 7) listOf(Palette("", 0)) else matchingPalettes(entry.name, palettes)
            for (palette in choices) {
                if (!more() || width * height > remaining) return
                remaining -= width * height
                val raster = block.render(texture, palette.offset) ?: continue
                val label = if (choices.size == 1) entry.name else "${entry.name} / ${palette.name}"
                emit(label, raster)
            }
        }
    }

    private fun container(data: ByteArray) = data.hasTag(0, "BTX0") || data.hasTag(0, "BMD0")

    private fun matchingPalettes(name: String, palettes: List<Palette>): List<Palette> {
        val named = palettes.filter { it.name == name || it.name == "${name}_pl" }
        return named.ifEmpty { palettes }
    }

    private data class Entry(val name: String, val offset: Int)
    private data class Palette(val name: String, val offset: Int)
    private data class Texture(val format: Int, val width: Int, val height: Int, val offset: Int, val transparent: Boolean)

    private class Block(val data: ByteArray, val start: Int, val size: Int) {
        fun short(at: Int) = data.u16(start + at)
        fun word(at: Int) = data.u32(start + at)
        private fun byte(at: Int) = data.u8(start + at)

        private fun holds(at: Long, length: Int) = at >= 0 && at <= size - length

        fun entries(at: Int, stride: Int): List<Entry> {
            if (at < HEADER || !holds(at.toLong(), 12)) return emptyList()
            val count = byte(at + 1)
            val size = short(at + 2)
            val header = at + 12 + count * 4
            if (!holds(at.toLong(), size) || header + 4 > at + size || short(header) != stride) return emptyList()
            val values = header + 4
            val names = header + short(header + 2)
            if (names < values + count * stride || names + count * 16 > at + size) return emptyList()
            return List(count) { i ->
                val name = String(data, start + names + 16 * i, 16, Charsets.US_ASCII).substringBefore('\u0000')
                Entry(name, values + i * stride)
            }
        }

        fun render(t: Texture, palette: Int): Raster? {
            val pixels = t.width * t.height
            val bits = BITS[t.format]
            val compressed = t.format == 5
            val paletteStart = word(0x38)
            val paletteSize = short(0x30) * 8
            if (t.format != 7 && (palette >= paletteSize || !holds(paletteStart, paletteSize))) return null
            val color: (Int) -> Int? = { index ->
                val offset = palette + 2 * index
                if (offset > paletteSize - 2) null else argb(short(paletteStart.toInt() + offset))
            }
            val base = word(if (compressed) 0x24 else 0x14)
            val bytes = short(if (compressed) 0x1C else 0x0C) * 8
            val length = pixels * bits / 8
            if (t.offset > bytes - length || !holds(base, bytes)) return null
            val first = base.toInt() + t.offset
            val out = IntArray(pixels)
            if (compressed) {
                val index = word(0x28) + t.offset / 2
                if (!holds(index, length / 2)) return null
                for (tile in 0 until pixels / 16) {
                    val meta = short(index.toInt() + tile * 2)
                    val from = (meta and 0x3FFF) * 2
                    val mode = meta ushr 14
                    val a = color(from) ?: return null
                    val b = color(from + 1) ?: return null
                    val c = when (mode) {
                        1 -> mix(a, b, 4)
                        3 -> mix(a, b, 5)
                        else -> color(from + 2) ?: return null
                    }
                    val d = when (mode) {
                        2 -> color(from + 3) ?: return null
                        3 -> mix(a, b, 3)
                        else -> 0
                    }
                    val codes = word(first + tile * 4).toInt()
                    val x = tile % (t.width / 4) * 4
                    val y = tile / (t.width / 4) * 4
                    for (i in 0 until 16) {
                        out[(y + i / 4) * t.width + x + i % 4] = when (codes ushr (2 * i) and 3) {
                            0 -> a
                            1 -> b
                            2 -> c
                            else -> d
                        }
                    }
                }
            } else {
                for (i in out.indices) {
                    if (t.format == 7) {
                        val raw = short(first + i * 2)
                        out[i] = if (raw and 0x8000 == 0) 0 else argb(raw)
                        continue
                    }
                    val raw = byte(first + i * bits / 8) ushr (i * bits % 8) and ((1 shl bits) - 1)
                    val (entry, alpha) = when (t.format) {
                        1 -> (raw and 31) to ((raw ushr 5) * 255 / 7)
                        6 -> (raw and 7) to ((raw ushr 3) * 255 / 31)
                        else -> raw to if (raw == 0 && t.transparent) 0 else 255
                    }
                    if (alpha != 0) out[i] = ((color(entry) ?: return null) and 0xFFFFFF) or (alpha shl 24)
                }
            }
            return Raster(t.width, t.height, out)
        }
    }

    private fun argb(value: Int): Int {
        fun expand(shift: Int): Int {
            val channel = value ushr shift and 31
            return (channel shl 3) or (channel ushr 2)
        }
        return (255 shl 24) or (expand(0) shl 16) or (expand(5) shl 8) or expand(10)
    }

    private fun mix(a: Int, b: Int, weight: Int): Int {
        fun channel(shift: Int): Int {
            val value = ((a ushr (shift + 3) and 31) * weight + (b ushr (shift + 3) and 31) * (8 - weight)) / 8
            return ((value shl 3) or (value ushr 2)) shl shift
        }
        return (255 shl 24) or channel(16) or channel(8) or channel(0)
    }

    const val MAX_SIDE = 1024
    private const val HEADER = 0x3C
    private val BITS = intArrayOf(0, 8, 2, 4, 8, 2, 8, 16)
}
