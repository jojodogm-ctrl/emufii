package eu.emufii.app.gameart

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Game files are not trusted: cut short or overwritten anywhere, they still read as something or as nothing. */
class DamagedFilesTest {
    private val tiles = ncgr(tileBytes(32, 16, 4) { x, y -> (x * 7 + y * 3) % 16 }, 4, widthTiles = 4, heightTiles = 2)
    private val colors = nclr(List(64) { (it * 119 + 7) and 0x7FFF }, numbers = listOf(0, 1, 2, 3))
    private val cells = ncer(
        listOf(
            listOf(Obj(-8, -8, 0, 1, tile = 0), Obj(4, 2, 1, 0, tile = 4, palette = 1, flipX = true)),
            listOf(Obj(0, 0, 2, 0, tile = 6, palette = 2, flipY = true, priority = 1)),
        ),
        bounds = true,
    )
    private val archive = narc(
        listOf("set/a.ncgr" to tiles, "set/a.nclr" to colors, "set/a.ncer" to cells, "sheet.ncgr" to tiles, "sheet.nclr" to colors),
    )
    private val game = rom(
        listOf(
            "art/menu.carc" to lzStored(archive),
            "art/plain.narc" to archive,
            "b.ncgr" to tiles,
            "b.nclr" to colors,
            "b.ncer" to cells,
        ),
        unnamed = listOf(ByteArray(8)),
    )

    /** Every length the file can be cut to. */
    private fun cuts(file: ByteArray) = file.indices.asSequence().map { file.copyOf(it) }

    /** Each byte of [range] set to the values that most often break a reader, then each run of four set to a number too large. */
    private fun stamps(file: ByteArray, range: IntRange = file.indices) = sequence {
        for (at in range) {
            for (value in intArrayOf(0x00, 0x01, 0x7F, 0x80, 0xFF)) yield(file.copyOf().also { it[at] = value.toByte() })
        }
        for (at in range) {
            if (at + 4 > file.size) break
            for (value in intArrayOf(-1, Int.MAX_VALUE, Int.MIN_VALUE, 0x10000, file.size, file.size + 1)) {
                yield(file.copyOf().also { put32(it, at, value) })
            }
        }
    }

    /** [count] copies with a few bytes drawn at random, the same ones on every run. */
    private fun scrambles(file: ByteArray, count: Int) = sequence {
        val random = Random(file.size.toLong())
        repeat(count) {
            yield(file.copyOf().also { copy -> repeat(1 + random.nextInt(4)) { copy[random.nextInt(copy.size)] = random.nextInt(256).toByte() } })
        }
    }

    private fun check(width: Int, height: Int, pixels: IntArray) {
        assertTrue(width in 8..512 && height in 8..512)
        assertEquals(width * height, pixels.size)
    }

    private fun draw(tiles: ByteArray?, colors: ByteArray?, cells: ByteArray?): Int {
        val sheet = tiles?.let { Ncgr.parse(it) } ?: return 0
        val palette = colors?.let { Nclr.parse(it) } ?: return 0
        val bank = cells?.let { Ncer.parse(it) } ?: return 0
        val drawn = listOf(sheet.sheet(palette)) + List(bank.count) { bank.render(it, sheet, palette) }
        drawn.filterNotNull().forEach { check(it.width, it.height, it.pixels) }
        return drawn.count { it != null }
    }

    private fun list(archive: ByteArray): Int {
        val narc = Narc.open(archive) ?: return 0
        return narc.files.count { narc.read(it) != null }
    }

    /** Reads the game file by file, the way the search does but with nothing between a reader and this test, then searches it. */
    private fun walk(image: ByteArray): Int {
        val fs = NitroFs.open(ArrayRomBytes(image)) ?: return 0
        fun loose(path: String) = fs.find(path)?.let { fs.read(it) }
        for (file in fs.files) fs.read(file)?.let { list(it) }
        draw(loose("b.ncgr"), loose("b.nclr"), loose("b.ncer"))
        for (path in listOf("art/menu.carc", "art/plain.narc")) {
            val narc = loose(path)?.let { Narc.open(it) } ?: continue
            fun member(name: String) = narc.find(name)?.let { narc.read(it) }
            draw(member("set/a.ncgr"), member("set/a.nclr"), member("set/a.ncer"))
        }
        val art = NitroArt(fs)
        var count = 0
        art.decodeAll(art.candidates()) { _, images ->
            images.forEach { check(it.width, it.height, it.pixels) }
            count += images.size
        }
        return count
    }

    @Test fun theFilesReadWholeBeforeAnyDamage() {
        assertEquals(3, draw(tiles, colors, cells))
        assertEquals(5, list(archive))
        assertEquals(5, list(lzStored(archive)))
        assertEquals(3, walk(game))
    }

    @Test(timeout = 120_000) fun aDamagedGraphicsFileNeverBreaksItsReader() {
        for (damaged in cuts(tiles) + stamps(tiles, 0 until 0x40) + scrambles(tiles, 2000)) draw(damaged, colors, cells)
        for (damaged in cuts(colors) + stamps(colors) + scrambles(colors, 2000)) draw(tiles, damaged, cells)
        for (damaged in cuts(cells) + stamps(cells) + scrambles(cells, 4000)) draw(tiles, colors, damaged)
    }

    @Test(timeout = 120_000) fun aDamagedArchiveNeverBreaksItsReader() {
        val packed = lzStored(archive)
        for (damaged in cuts(archive) + stamps(archive, 0 until 0xC0) + scrambles(archive, 4000)) list(damaged)
        for (damaged in cuts(packed) + stamps(packed, 0 until 0x40) + scrambles(packed, 2000)) list(damaged)
    }

    @Test(timeout = 120_000) fun aDamagedPackedStreamNeverBreaksTheUnpacker() {
        val streams = listOf(
            byteArrayOf(0x10, 20, 0, 0, 0x20, 0x61, 0x62, 0xF0.toByte(), 0x01),
            byteArrayOf(0x11, 20, 0, 0, 0x20, 0x61, 0x62, 0x00, 0x10, 0x01),
            byteArrayOf(0x11, 0, 0, 0, 0x13, 0x01, 0, 0, 0x40, 0x7A, 0x10, 0x00, 0x10, 0x00),
        )
        assertEquals(listOf(20, 20, 275), streams.map { NitroLz.unpack(it)?.size })
        for (stream in streams) {
            for (damaged in cuts(stream)) NitroLz.unpack(damaged)
            for (at in stream.indices) {
                for (value in 0..255) NitroLz.unpack(stream.copyOf().also { it[at] = value.toByte() })
            }
        }
    }

    @Test(timeout = 120_000) fun aDamagedCartridgeNeverBreaksTheSearch() {
        val tables = 0x200 until (game.u32(0x48) + game.u32(0x4C)).toInt()
        for (damaged in cuts(game) + stamps(game, 0x40 until 0x50) + stamps(game, tables) + scrambles(game, 3000)) walk(damaged)
    }
}
