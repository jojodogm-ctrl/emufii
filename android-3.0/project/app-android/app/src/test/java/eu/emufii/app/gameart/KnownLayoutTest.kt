package eu.emufii.app.gameart

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reads a set of single-sprite cells a second way, by the fixed byte positions such a set is known to have in a game,
 * and expects the readers to agree with it.
 */
class KnownLayoutTest {
    private val marks = 3

    private fun le16(bytes: ByteArray, at: Int) = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
    private fun le32(bytes: ByteArray, at: Int) = le16(bytes, at) or (le16(bytes, at + 2) shl 16)

    private fun file(size: Int, magic: String, section: String, fill: (ByteArray) -> Unit) = ByteArray(size).also {
        magic.toByteArray().copyInto(it)
        put16(it, 4, 0xFEFF)
        put16(it, 6, 0x0100)
        put32(it, 8, size)
        put16(it, 12, 16)
        put16(it, 14, 1)
        section.toByteArray().copyInto(it, 16)
        put32(it, 20, size - 16)
        fill(it)
    }

    /** One 32x32 sprite a cell, centred, each on its own 16 tiles and its own palette row. */
    private val bank = file(48 + marks * 22, "RECN", "KBEC") {
        put16(it, 24, marks)
        put16(it, 26, 1)
        put32(it, 28, 24)
        for (mark in 0 until marks) {
            val record = 48 + mark * 16
            put16(it, record, 1)
            put32(it, record + 4, mark * 6)
            put16(it, record + 8, 16)
            put16(it, record + 10, 16)
            put16(it, record + 12, -16)
            put16(it, record + 14, -16)
            val sprite = 48 + marks * 16 + mark * 6
            put16(it, sprite, 0x00F0)
            put16(it, sprite + 2, 0x81F0)
            put16(it, sprite + 4, (mark shl 12) or (mark * 16))
        }
    }

    private val tiles = file(48 + marks * 512, "RGCN", "RAHC") {
        put16(it, 24, 0xFFFF)
        put16(it, 26, 0xFFFF)
        put32(it, 28, 3)
        put32(it, 40, marks * 512)
        put32(it, 44, 24)
        for (k in 0 until marks * 512) it[48 + k] = ((k * 37 + k / 7 + 0x52) % 251).toByte()
    }

    private val colors = file(40 + marks * 32, "RLCN", "TTLP") {
        put32(it, 24, 3)
        put32(it, 32, marks * 32)
        put32(it, 36, 16)
        for (k in 0 until marks * 16) put16(it, 40 + k * 2, (k * 1237 + 77) and 0x7FFF)
    }

    /** The cell as a reader written for this one layout finds it: every position counted from the start of its file. */
    private fun known(bank: ByteArray, tiles: ByteArray, colors: ByteArray, index: Int): Raster {
        val table = 24 + le32(bank, 28)
        val sprite = table + 16 * le16(bank, 24) + le32(bank, table + index * 16 + 4)
        val a = le16(bank, sprite)
        val b = le16(bank, sprite + 2)
        val c = le16(bank, sprite + 4)
        val w = arrayOf(intArrayOf(8, 16, 32, 64), intArrayOf(16, 32, 32, 64), intArrayOf(8, 8, 16, 32))[a shr 14][b shr 14]
        val h = arrayOf(intArrayOf(8, 16, 32, 64), intArrayOf(8, 8, 16, 32), intArrayOf(16, 32, 32, 64))[a shr 14][b shr 14]
        val pixels = 24 + le32(tiles, 44) + (c and 1023) * 32
        val palette = 24 + le32(colors, 36) + (c shr 12) * 32
        return Raster(w, h, IntArray(w * h) {
            val x = it % w
            val y = it / w
            val position = (y / 8 * (w / 8) + x / 8) * 64 + y % 8 * 8 + x % 8
            val value = (tiles[pixels + position / 2].toInt() and 0xFF) shr (4 * (position % 2)) and 15
            val color = le16(colors, palette + value * 2)
            fun channel(number: Int) = (color shr (5 * number) and 31).let { five -> (five shl 3) or (five shr 2) }
            if (value == 0) 0 else (255 shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
        })
    }

    /** The member of an archive as the same kind of reader finds it. */
    private fun known(archive: ByteArray, path: String): ByteArray? {
        if (String(archive, 0, 4) != "NARC" || String(archive, 16, 4) != "BTAF") return null
        val names = 16 + le32(archive, 20)
        val files = names + le32(archive, names + 4)
        if (String(archive, names, 4) != "BTNF" || String(archive, files, 4) != "GMIF") return null
        var folder = 0
        var start = 0
        repeat(8) {
            val slash = path.indexOf('/', start)
            val wanted = if (slash < 0) path.substring(start) else path.substring(start, slash)
            var at = names + 8 + le32(archive, names + 8 + folder * 8)
            var number = le16(archive, names + 8 + folder * 8 + 4)
            while (true) {
                val head = archive[at++].toInt() and 0xFF
                if (head == 0) return null
                val name = String(archive, at, head and 127)
                at += head and 127
                if (head and 128 != 0) {
                    if (name == wanted && slash >= 0) {
                        folder = le16(archive, at) and 4095
                        start = slash + 1
                        break
                    }
                    at += 2
                } else {
                    if (name == wanted && slash < 0) {
                        if (number >= le16(archive, 24)) return null
                        return archive.copyOfRange(files + 8 + le32(archive, 28 + number * 8), files + 8 + le32(archive, 32 + number * 8))
                    }
                    number++
                }
            }
        }
        return null
    }

    /** The same file with eight bytes of padding before the data at [data], and the offset stored at [field] moved to match. */
    private fun padded(file: ByteArray, data: Int, field: Int): ByteArray =
        (file.copyOf(data) + ByteArray(8) { 0xEE.toByte() } + file.copyOfRange(data, file.size)).also {
            put32(it, 8, it.size)
            put32(it, 20, le32(it, 20) + 8)
            put32(it, field, le32(it, field) + 8)
        }

    private fun assertSame(expected: Raster, actual: Raster?) {
        requireNotNull(actual)
        assertEquals(expected.width to expected.height, actual.width to actual.height)
        assertArrayEquals(expected.pixels, actual.pixels)
    }

    @Test fun aMarkReadsTheSameBothWays() {
        val cells = requireNotNull(Ncer.parse(bank))
        val sheet = requireNotNull(Ncgr.parse(tiles))
        val palette = requireNotNull(Nclr.parse(colors))
        assertEquals(marks, cells.count)
        val drawn = List(marks) { requireNotNull(cells.render(it, sheet, palette)) }
        for (mark in 0 until marks) assertSame(known(bank, tiles, colors, mark), drawn[mark])
        assertEquals(listOf(32 to 32, 32 to 32, 32 to 32), drawn.map { it.width to it.height })
        assertEquals(0xFFBD7B10.toInt(), drawn[0].pixels[0])
        assertEquals(0xFF84DEDE.toInt(), drawn[1].pixels[0])
        assertFalse(drawn[0].pixels.contentEquals(drawn[1].pixels))
        assertFalse(drawn[1].pixels.contentEquals(drawn[2].pixels))
        assertTrue(drawn.all { raster -> raster.pixels.all { it == 0 || it ushr 24 == 255 } })
        assertTrue(drawn.all { raster -> raster.pixels.any { it == 0 } && raster.pixels.any { it != 0 } })
    }

    @Test fun anOffsetStoredInAFileIsFollowed() {
        val farBank = padded(bank, 48, 28)
        val farTiles = padded(tiles, 48, 44)
        val farColors = padded(colors, 40, 36)
        val cells = requireNotNull(Ncer.parse(farBank))
        for (mark in 0 until marks) {
            val expected = known(bank, tiles, colors, mark)
            assertSame(expected, known(farBank, farTiles, farColors, mark))
            assertSame(expected, cells.render(mark, requireNotNull(Ncgr.parse(farTiles)), requireNotNull(Nclr.parse(farColors))))
        }
    }

    @Test fun theSharedBuildersLayFilesOutTheSameWay() {
        val pattern = tileBytes(32, 32, 4) { x, y -> (x * 7 + y * 3 + x / 8) % 16 } + tileBytes(16, 32, 4) { x, y -> (x * 5 + y * 11) % 16 }
        val builtTiles = ncgr(pattern, 4)
        val builtColors = nclr(List(48) { (it * 119 + 7) and 0x7FFF })
        val builtBank = ncer(
            listOf(
                listOf(Obj(-16, -16, shape = 0, size = 2, tile = 0, palette = 2)),
                listOf(Obj(0, 0, shape = 2, size = 2, tile = 16, palette = 1)),
            ),
            bounds = true,
        )
        val cells = requireNotNull(Ncer.parse(builtBank))
        for (cell in 0..1) {
            val expected = known(builtBank, builtTiles, builtColors, cell)
            assertSame(expected, cells.render(cell, requireNotNull(Ncgr.parse(builtTiles)), requireNotNull(Nclr.parse(builtColors))))
        }
        assertEquals(16 to 32, known(builtBank, builtTiles, builtColors, 1).let { it.width to it.height })
    }

    private val members = listOf(
        "common/trophy.nce.ncer" to bank,
        "common/trophy.nce.ncgr" to tiles,
        "common/trophy_o.NCLR" to colors,
        "extra/icons/star.bin" to byteArrayOf(1, 2, 3, 4, 5),
        "top.txt" to byteArrayOf(9),
    )

    @Test fun anArchiveMemberIsFoundTheSameBothWays() {
        val archive = narc(members)
        val narc = requireNotNull(Narc.open(archive))
        for ((path, content) in members) {
            assertArrayEquals(path, content, known(archive, path))
            assertArrayEquals(path, content, narc.read(requireNotNull(narc.find(path))))
        }
        assertNull(known(archive, "common/none.bin"))
    }

    @Test fun aPackedArchiveInACartridgeGivesTheSameMarks() {
        val game = rom(listOf("data/Scene/Shelf.carc" to lzStored(narc(members)), "data/other.bin" to ByteArray(12)))
        val art = requireNotNull(NitroArt.open(ArrayRomBytes(game)))
        val found = art.candidates()
        assertEquals(
            listOf(ArtCandidate("data/Scene/Shelf.carc", "common/trophy.nce.ncgr", "common/trophy_o.NCLR", "common/trophy.nce.ncer")),
            found,
        )
        val images = art.decode(found.single())
        assertEquals(List(marks) { "data/Scene/Shelf.carc:common/trophy.nce.ncgr#$it" }, images.map { it.id })
        for (mark in 0 until marks) {
            val expected = known(bank, tiles, colors, mark)
            assertEquals(expected.width to expected.height, images[mark].width to images[mark].height)
            assertArrayEquals(expected.pixels, images[mark].pixels)
        }
    }
}
