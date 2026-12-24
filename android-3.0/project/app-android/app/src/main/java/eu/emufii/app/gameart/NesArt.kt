package eu.emufii.app.gameart

internal object NesArt {
    private const val HEADER = 16
    private const val BANK = 4096
    private const val TILE_BYTES = 16
    private const val MAX_BANKS = 512
    private val colors = intArrayOf(0, 0xFF606670.toInt(), 0xFFADB5C1.toInt(), 0xFFFFFFFF.toInt())

    private fun chr(rom: RomBytes): Pair<Long, Long>? {
        val head = rom.read(0, HEADER)
        if (head.size != HEADER || !head.hasTag(0, "NES\u001A")) return null
        val extended = head.u8(7) and 0x0C == 0x08
        val bankCounts = if (extended) head.u8(9) else 0
        fun length(low: Int, high: Int, unit: Int): Long {
            if (high < 15) return ((high shl 8) or low).toLong() * unit
            val shift = low ushr 2
            return if (shift >= 60) Long.MAX_VALUE else (1L shl shift) * (2 * (low and 3) + 1)
        }
        val trainer = if (head.u8(6) and 4 != 0) 512 else 0
        val start = HEADER + trainer
        val prg = length(head.u8(4), bankCounts and 15, 16 * 1024)
        val chr = length(head.u8(5), bankCounts ushr 4, 8 * 1024)
        if (prg > rom.size - start || chr <= 0 || chr > rom.size - start - prg) return null
        return start + prg to chr
    }

    fun groups(rom: RomBytes): List<ArtCandidate> {
        val (_, bytes) = chr(rom) ?: return emptyList()
        return List(minOf(bytes / BANK + if (bytes % BANK == 0L) 0 else 1, MAX_BANKS.toLong()).toInt()) {
            ArtCandidate(null, "CHR ${it + 1}", "", null, bank = it)
        }
    }

    fun decode(rom: RomBytes, bank: ArtCandidate): List<ArtImage> {
        val (start, bytes) = chr(rom) ?: return emptyList()
        val offset = (bank.bank ?: return emptyList()).toLong() * BANK
        if (offset !in 0 until bytes) return emptyList()
        val data = rom.read(start + offset, minOf(bytes - offset, BANK.toLong()).toInt())
        val tiles = List(data.size / TILE_BYTES) { tile ->
            val start = tile * TILE_BYTES
            val pixels = IntArray(64) { pixel ->
                val row = pixel / 8
                val bit = 7 - pixel % 8
                val value = (data.u8(start + row) ushr bit and 1) or ((data.u8(start + row + 8) ushr bit and 1) shl 1)
                colors[value]
            }
            ArtImage("${bank.id}#$tile", 8, 8, pixels)
        }
        return tileSheet(bank.id, tiles)
    }
}

internal fun tileSheet(id: String, tiles: List<ArtImage>): List<ArtImage> {
    if (tiles.isEmpty()) return emptyList()
    val width = 128
    val height = ((tiles.size + 15) / 16) * 8
    val pixels = IntArray(width * height)
    tiles.forEachIndexed { index, tile ->
        val start = (index / 16 * 8 * width) + index % 16 * 8
        repeat(8) { row ->
            tile.pixels.copyInto(pixels, start + row * width, row * 8, row * 8 + 8)
        }
    }
    return listOf(ArtImage("$id#Tiles", width, height, pixels)) + tiles.filter { tile -> tile.pixels.any { it != 0 } }
}

internal object MegaDriveTiles {
    private val colors = IntArray(16) {
        val channel = it * 17
        if (it == 0) 0 else (255 shl 24) or (channel shl 16) or (channel shl 8) or channel
    }

    fun decode(bytes: ByteArray, bank: Int): List<ArtImage> {
        val start = bank * 8192
        if (start !in bytes.indices) return emptyList()
        val id = "VRAM ${bank + 1}"
        val tiles = List(minOf(bytes.size - start, 8192) / 32) { tile ->
            val pixels = IntArray(64) { pixel ->
                val packed = bytes.u8(start + tile * 32 + pixel / 2)
                colors[if (pixel % 2 == 0) packed shr 4 else packed and 15]
            }
            ArtImage("$id#$tile", 8, 8, pixels)
        }
        return tileSheet(id, tiles)
    }
}
