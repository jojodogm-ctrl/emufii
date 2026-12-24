package eu.emufii.app.gameart

internal object CtrTexture {
    fun decode(label: String, data: ByteArray): ArtImage? {
        val footer = data.size - 40
        if (!data.hasTag(footer, "CLIM") || !data.hasTag(footer + 20, "imag")) return null
        if (data.u16(footer + 4) != 0xFEFF || data.u16(footer + 6) != 20) return null
        val width = data.u16(footer + 28)
        val height = data.u16(footer + 30)
        if (width !in 1..1024 || height !in 1..1024 || data.u8(footer + 33) != 0) return null
        val format = data.u8(footer + 32)
        val bytes = when (format) {
            0, 1, 2 -> 1
            3, 5, 7, 8 -> 2
            6 -> 3
            9 -> 4
            else -> return null
        }
        val tilesAcross = (width + 7) / 8
        val needed = tilesAcross * ((height + 7) / 8) * 64 * bytes
        val stored = data.u32(footer + 36)
        if (needed > stored || stored > footer) return null
        val pixels = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            val tile = y / 8 * tilesAcross + x / 8
            val offset = ((x and 1) or ((y and 1) shl 1) or ((x and 2) shl 1) or ((y and 2) shl 2) or
                ((x and 4) shl 2) or ((y and 4) shl 3))
            val at = (tile * 64 + offset) * bytes
            val a = data.u8(at)
            val word = if (bytes == 2) data.u16(at) else 0
            pixels[y * width + x] = when (format) {
                0 -> color(a, a, a)
                1 -> color(255, 255, 255, a)
                2 -> gray(up(a shr 4, 15), up(a and 15, 15))
                3 -> gray(data.u8(at + 1), a)
                5 -> color(up(word shr 11, 31), up(word shr 5 and 63, 63), up(word and 31, 31))
                6 -> color(data.u8(at + 2), data.u8(at + 1), a)
                7 -> color(up(word shr 11, 31), up(word shr 6 and 31, 31), up(word shr 1 and 31, 31), (word and 1) * 255)
                8 -> color(up(word shr 12, 15), up(word shr 8 and 15, 15), up(word shr 4 and 15, 15), up(word and 15, 15))
                else -> color(data.u8(at + 3), data.u8(at + 2), data.u8(at + 1), a)
            }
        }
        return ArtImage(label, width, height, pixels)
    }

    private fun up(value: Int, maximum: Int) = value * 255 / maximum
    private fun gray(value: Int, alpha: Int) = color(value, value, value, alpha)
    private fun color(red: Int, green: Int, blue: Int, alpha: Int = 255) =
        (alpha shl 24) or (red shl 16) or (green shl 8) or blue
}
