package eu.emufii.app.gameart

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NitroGraphicsTest {
    @Test fun objectRowsUseTheHardwareStrideAndKeepACommonOrigin() {
        val data = ByteArray(34 * 32)
        data.fill(0x11, 0, 32)
        data.fill(0x22, 32 * 32, 33 * 32)
        val tiles = requireNotNull(Ncgr.parse(ncgr(data, 4)))
        val cells = bank(listOf(Obj(0, 0, 2, 0, 0)), listOf(Obj(8, 0, 2, 0, 0)), mapping = 4)
        val image = requireNotNull(cells.render(1, tiles, rows, listOf(0, 1)))
        assertEquals(16, image.width)
        assertEquals(0, image.pixels[0])
        assertEquals(shade(1), image.pixels[8])
        assertEquals(shade(2), image.pixels[8 * 16 + 8])
    }

    private val shades = List(256) { (it * 119 + 7) and 0x7FFF }
    private val rows = requireNotNull(Nclr.parse(nclr(shades)))
    private val set = requireNotNull(Nclr.parse(nclr(shades, bits = 8)))

    private fun value4(x: Int, y: Int) = if ((x + 2 * y) % 5 == 0) 0 else (x * 7 + y * 3) % 15 + 1
    private fun value8(x: Int, y: Int) = if ((x + 2 * y) % 5 == 0) 0 else (x * 7 + y * 13) % 255 + 1
    private fun shade(value: Int, row: Int = 0) = if (value == 0) 0 else argb(shades[row * 16 + value])
    private fun picture(width: Int, height: Int, color: (x: Int, y: Int) -> Int) = IntArray(width * height) { color(it % width, it / width) }
    private fun filled(tiles: Int) = ByteArray(tiles * 32) { ((it / 32 + 1) * 0x11).toByte() }

    private fun tiles4(width: Int, height: Int) = requireNotNull(Ncgr.parse(ncgr(tileBytes(width, height, 4, ::value4), 4)))
    private fun bank(vararg cells: List<Obj>, mapping: Int = 0, bounds: Boolean = false) =
        requireNotNull(Ncer.parse(ncer(cells.toList(), mapping, bounds)))

    private fun assertPicture(width: Int, height: Int, raster: Raster?, color: (x: Int, y: Int) -> Int) {
        requireNotNull(raster)
        assertEquals(width to height, raster.width to raster.height)
        assertArrayEquals(picture(width, height, color), raster.pixels)
    }

    @Test fun coloursWidenFromFiveBitsToEight() {
        val colors = requireNotNull(Nclr.parse(nclr(listOf(0x7FFF, 0x001F, 0x03E0, 0x7C00, 0x0000, 0x0010, 0x0200, 0x4000) + List(8) { 0 })))
        val expected = listOf(0xFFFFFFFF, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFF000000, 0xFF840000, 0xFF008400, 0xFF000084)
        assertEquals(expected.map { it.toInt() }, List(8) { colors.color(0, it, 4) })
    }

    @Test fun aPaletteFileHoldsSeveralRows() {
        val colors = requireNotNull(Nclr.parse(nclr(shades.take(48))))
        assertEquals(argb(shades[37]), colors.color(2, 5, 4))
        assertEquals(argb(shades[37]), colors.color(0, 37, 8))
        assertTrue(colors.has(2, 4))
        assertFalse(colors.has(3, 4))
        assertFalse(colors.has(-1, 4))
        assertEquals(0, colors.color(3, 5, 4))
        assertEquals(0, colors.color(0, 48, 8))
        assertEquals(0, colors.color(999, 5, 4))
    }

    @Test fun aSetOf256ColoursIsSixteenRows() {
        assertEquals(argb(shades[200]), set.color(0, 200, 8))
        assertEquals(argb(shades[200]), set.color(12, 8, 4))
        assertFalse(set.has(1, 8))
        val two = requireNotNull(Nclr.parse(nclr(shades + shades.reversed(), bits = 8)))
        assertTrue(two.has(1, 8))
        assertEquals(argb(shades[255 - 7]), two.color(1, 7, 8))
    }

    @Test fun aFileThatKeptSomePalettesNumbersThem() {
        val colors = requireNotNull(Nclr.parse(nclr(shades.take(32), numbers = listOf(5, 2))))
        assertEquals(argb(shades[3]), colors.color(5, 3, 4))
        assertEquals(argb(shades[19]), colors.color(2, 3, 4))
        assertFalse(colors.has(0, 4))
        assertFalse(colors.has(1, 4))
        val unlisted = requireNotNull(Nclr.parse(nclr(shades.take(48), numbers = listOf(1, 0))))
        assertEquals(argb(shades[3]), unlisted.color(1, 3, 4))
        assertEquals(argb(shades[19]), unlisted.color(0, 3, 4))
        assertFalse(unlisted.has(2, 4))
        val sets = requireNotNull(Nclr.parse(nclr(shades, bits = 8, numbers = listOf(3))))
        assertEquals(argb(shades[200]), sets.color(3, 200, 8))
        assertFalse(sets.has(0, 8))
    }

    @Test fun aRowCutShortLacksItsLastColours() {
        val colors = requireNotNull(Nclr.parse(nclr(shades.take(20))))
        assertTrue(colors.has(1, 4))
        assertEquals(argb(shades[19]), colors.color(1, 3, 4))
        assertEquals(0, colors.color(1, 4, 4))
    }

    @Test fun aDamagedPaletteIsNoPalette() {
        val file = nclr(shades.take(16), numbers = listOf(0))
        assertEquals("PMCP", String(file, 0x48, 4))
        assertEquals(argb(shades[9]), requireNotNull(Nclr.parse(file.copyOf().also { put32(it, 0x20, 0x1E0) })).color(0, 9, 4))
        for (damaged in listOf(
            file.copyOf().also { it[0] = 'X'.code.toByte() },
            file.copyOf().also { it[0x10] = 'X'.code.toByte() },
            file.copyOf().also { put32(it, 0x14, 0x1000) },
            file.copyOf().also { put32(it, 0x24, 0x31) },
            file.copyOf().also { put32(it, 0x24, 0x30) },
            file.copyOf().also { put16(it, 0x50, 2) },
            file.copyOf().also { put32(it, 0x54, 100) },
            file.copyOf().also { put32(it, 0x4C, 15) },
            file.copyOf(0x30),
            ByteArray(0),
        )) {
            assertNull(Nclr.parse(damaged))
        }
    }

    @Test fun onlyTheFirstEightSectionsAreLookedAt() {
        val palette = Writer().u32(3).u32(0).u32(32).u32(0x10).bytes(ByteArray(32) { 0x21 }).toByteArray()
        fun after(others: Int) = nitro("RLCN", List(others) { "KNUJ" to ByteArray(4) } + ("TTLP" to palette))
        assertNotNull(Nclr.parse(after(7)))
        assertNull(Nclr.parse(after(8)))
    }

    @Test fun theLowHalfOfAByteIsTheLeftPixel() {
        val tile = ByteArray(32).also { byteArrayOf(0x21, 0x43, 0x65, 0x87.toByte()).copyInto(it) }
        assertPicture(8, 8, requireNotNull(Ncgr.parse(ncgr(tile, 4))).sheet(rows)) { x, y -> if (y == 0) shade(x + 1) else 0 }
    }

    @Test fun aSheetLaysTheTilesOutRowByRow() {
        val four = requireNotNull(Ncgr.parse(ncgr(tileBytes(32, 16, 4, ::value4), 4, widthTiles = 4, heightTiles = 2)))
        assertEquals(listOf(4, 4, 2, 8), listOf(four.bits, four.widthTiles, four.heightTiles, four.tiles))
        assertPicture(32, 16, four.sheet(rows)) { x, y -> shade(value4(x, y)) }
        assertPicture(32, 16, four.sheet(rows, palette = 6)) { x, y -> shade(value4(x, y), 6) }
        val eight = requireNotNull(Ncgr.parse(ncgr(tileBytes(32, 16, 8, ::value8), 8, widthTiles = 4, heightTiles = 2)))
        assertEquals(listOf(8, 8), listOf(eight.bits, eight.tiles))
        assertPicture(32, 16, eight.sheet(set)) { x, y -> shade(value8(x, y)) }
    }

    @Test fun aBitmapIsReadRowByRow() {
        val four = requireNotNull(Ncgr.parse(ncgr(bitmapBytes(32, 16, 4, ::value4), 4, widthTiles = 4, heightTiles = 2, flags = 1)))
        assertTrue(four.linear)
        assertPicture(32, 16, four.sheet(rows)) { x, y -> shade(value4(x, y)) }
        val eight = requireNotNull(Ncgr.parse(ncgr(bitmapBytes(32, 16, 8, ::value8), 8, widthTiles = 4, heightTiles = 2, flags = 1)))
        assertPicture(32, 16, eight.sheet(set)) { x, y -> shade(value8(x, y)) }
        assertNull(Ncgr.parse(ncgr(bitmapBytes(32, 16, 4, ::value4), 4, flags = 1)))
    }

    @Test fun withoutAStatedSizeTheTilesMakeASquare() {
        val sixteen = tiles4(32, 32)
        assertNull(sixteen.widthTiles)
        assertNull(sixteen.heightTiles)
        assertPicture(32, 32, sixteen.sheet(rows)) { x, y -> shade(value4(x, y)) }
        assertPicture(32, 16, tiles4(40, 8).sheet(rows)) { x, y -> if (y < 8) shade(value4(x, y)) else if (x < 8) shade(value4(32 + x, y - 8)) else 0 }
    }

    @Test fun anotherWidthCanBeAskedFor() {
        fun moved(x: Int, y: Int): Int {
            val tile = y / 8 * 8 + x / 8
            return shade(value4(tile % 4 * 8 + x % 8, tile / 4 * 8 + y % 8))
        }
        assertPicture(64, 16, tiles4(32, 32).sheet(rows, width = 8), ::moved)
        val stated = requireNotNull(Ncgr.parse(ncgr(tileBytes(32, 32, 4, ::value4), 4, widthTiles = 4, heightTiles = 4)))
        assertPicture(64, 16, stated.sheet(rows, width = 8), ::moved)
        assertNull(stated.sheet(rows, width = 0))
    }

    @Test fun aStatedHeightTheDataCannotFillIsNotBelieved() {
        val short = requireNotNull(Ncgr.parse(ncgr(tileBytes(32, 16, 4, ::value4), 4, widthTiles = 4, heightTiles = 9)))
        assertPicture(32, 16, short.sheet(rows)) { x, y -> shade(value4(x, y)) }
        val counted = ncgr(tileBytes(32, 16, 4, ::value4), 4, widthTiles = 4, heightTiles = 2).also { put32(it, 0x28, 4 * 32) }
        assertPicture(32, 8, requireNotNull(Ncgr.parse(counted)).sheet(rows)) { x, y -> shade(value4(x, y)) }
    }

    @Test fun aSheetPastTheLimitIsNotDrawn() {
        assertNull(requireNotNull(Ncgr.parse(ncgr(filled(65), 4, widthTiles = 65, heightTiles = 1))).sheet(rows))
        assertNull(requireNotNull(Ncgr.parse(ncgr(filled(65), 4, widthTiles = 1, heightTiles = 65))).sheet(rows))
        val largest = requireNotNull(Ncgr.parse(ncgr(ByteArray(64 * 64 * 32) { 0x33 }, 4, widthTiles = 64, heightTiles = 64))).sheet(rows)
        assertEquals(512 to 512, requireNotNull(largest).width to largest.height)
        assertTrue(largest.pixels.all { it == shade(3) })
        assertNull(requireNotNull(Ncgr.parse(ncgr(ByteArray(64 * 64 * 32 + 32) { 0x33 }, 4))).sheet(rows, width = 64))
    }

    @Test fun aPixelThePaletteCannotColourGivesNoPicture() {
        val few = requireNotNull(Nclr.parse(nclr(shades.take(32))))
        val wide = ByteArray(64) { 31 }
        assertNotNull(requireNotNull(Ncgr.parse(ncgr(wide, 8))).sheet(few))
        assertNull(requireNotNull(Ncgr.parse(ncgr(wide.copyOf().also { it[63] = 32 }, 8))).sheet(few))
        assertNull(tiles4(8, 8).sheet(few, palette = 2))
        assertTrue(requireNotNull(requireNotNull(Ncgr.parse(ncgr(ByteArray(32), 4))).sheet(few, palette = 2)).pixels.all { it == 0 })
    }

    @Test fun aDamagedTileFileIsNoTileFile() {
        val file = ncgr(tileBytes(16, 8, 4, ::value4), 4)
        assertEquals(2, requireNotNull(Ncgr.parse(file)).tiles)
        assertEquals(2, requireNotNull(Ncgr.parse(file.copyOf().also { put32(it, 0x28, 0x7FFFFFFF) })).tiles)
        assertEquals(0, requireNotNull(Ncgr.parse(file.copyOf().also { put32(it, 0x2C, 0x18 + 64) })).tiles)
        for (damaged in listOf(
            file.copyOf().also { it[0] = 'X'.code.toByte() },
            file.copyOf().also { it[0x10] = 'X'.code.toByte() },
            file.copyOf().also { put32(it, 0x1C, 5) },
            file.copyOf().also { put32(it, 0x2C, 0x18 + 65) },
            file.copyOf().also { put32(it, 0x2C, -1) },
            file.copyOf().also { put32(it, 0x14, 0x1F) },
            file.copyOf().also { put16(it, 0x0C, 8) },
            file.copyOf(file.size - 1),
            file.copyOf(0x20),
            ByteArray(0),
        )) {
            assertNull(Ncgr.parse(damaged))
        }
    }

    @Test fun packedGraphicsFilesAreUnpackedFirst() {
        assertEquals(2, requireNotNull(Ncgr.parse(lzStored(ncgr(tileBytes(16, 8, 4, ::value4), 4)))).tiles)
        assertEquals(argb(shades[9]), requireNotNull(Nclr.parse(lzStored(nclr(shades.take(16)), 0x11))).color(0, 9, 4))
        assertEquals(1, requireNotNull(Ncer.parse(lzStored(ncer(listOf(listOf(Obj(0, 0, 0, 0, 0))))))).count)
        assertNull(Ncgr.parse(lzStored(nclr(shades.take(16)))))
    }

    @Test fun aCellIsCutOutOfTheTiles() {
        val cells = bank(listOf(Obj(-8, -8, shape = 0, size = 1, tile = 0)))
        assertEquals(1, cells.count)
        assertPicture(16, 16, cells.render(0, tiles4(16, 16), rows)) { x, y -> shade(value4(x, y)) }
        assertNull(cells.render(1, tiles4(16, 16), rows))
        assertNull(cells.render(-1, tiles4(16, 16), rows))
    }

    @Test fun spritesComeInTwelveSizes() {
        val sizes = listOf(
            listOf(8 to 8, 16 to 16, 32 to 32, 64 to 64),
            listOf(16 to 8, 32 to 8, 32 to 16, 64 to 32),
            listOf(8 to 16, 8 to 32, 16 to 32, 32 to 64),
        )
        for (shape in 0..2) {
            for (size in 0..3) {
                val (width, height) = sizes[shape][size]
                val cells = bank(listOf(Obj(3, -5, shape, size, tile = 0)))
                assertPicture(width, height, cells.render(0, tiles4(width, height), rows)) { x, y -> shade(value4(x, y)) }
            }
        }
    }

    @Test fun aCellPlacesItsSpritesAndTakesTheirPaletteRows() {
        val data = tileBytes(16, 8, 4, ::value4) + tileBytes(8, 16, 4) { x, y -> value4(x + 3, y + 5) }
        val cells = bank(
            listOf(
                Obj(-20, -10, shape = 1, size = 0, tile = 0, palette = 1),
                Obj(4, 6, shape = 2, size = 0, tile = 2, palette = 3),
            ),
        )
        assertPicture(32, 32, cells.render(0, requireNotNull(Ncgr.parse(ncgr(data, 4))), rows)) { x, y ->
            when {
                x < 16 && y < 8 -> shade(value4(x, y), 1)
                x in 24 until 32 && y >= 16 -> shade(value4(x - 24 + 3, y - 16 + 5), 3)
                else -> 0
            }
        }
    }

    @Test fun aFlipMirrorsTheWholeSprite() {
        val cells = bank(
            listOf(Obj(0, 0, 1, 2, 0, flipX = true)),
            listOf(Obj(0, 0, 1, 2, 0, flipY = true)),
            listOf(Obj(0, 0, 1, 2, 0, flipX = true, flipY = true)),
        )
        val tiles = tiles4(32, 16)
        assertPicture(32, 16, cells.render(0, tiles, rows)) { x, y -> shade(value4(31 - x, y)) }
        assertPicture(32, 16, cells.render(1, tiles, rows)) { x, y -> shade(value4(x, 15 - y)) }
        assertPicture(32, 16, cells.render(2, tiles, rows)) { x, y -> shade(value4(31 - x, 15 - y)) }
    }

    @Test fun theFirstSpriteIsInFrontUnlessItsPriorityIsLower() {
        val holes = tileBytes(8, 8, 4) { x, _ -> if (x < 4) 0 else 3 }
        val tiles = requireNotNull(Ncgr.parse(ncgr(filled(2) + holes, 4)))
        val cells = bank(
            listOf(Obj(0, 0, 0, 0, tile = 0), Obj(0, 0, 0, 0, tile = 1)),
            listOf(Obj(0, 0, 0, 0, tile = 0, priority = 1), Obj(0, 0, 0, 0, tile = 1, priority = 0)),
            listOf(Obj(0, 0, 0, 0, tile = 2), Obj(0, 0, 0, 0, tile = 1), Obj(0, 0, 0, 0, tile = 0)),
            listOf(Obj(0, 0, 0, 0, tile = 0, priority = 3), Obj(4, 0, 0, 0, tile = 1, priority = 3), Obj(6, 0, 0, 0, tile = 2, priority = 2)),
        )
        assertPicture(8, 8, cells.render(0, tiles, rows)) { _, _ -> shade(1) }
        assertPicture(8, 8, cells.render(1, tiles, rows)) { _, _ -> shade(2) }
        assertPicture(8, 8, cells.render(2, tiles, rows)) { x, _ -> if (x < 4) shade(2) else shade(3) }
        assertPicture(14, 8, cells.render(3, tiles, rows)) { x, _ -> if (x >= 10) shade(3) else if (x < 8) shade(1) else shade(2) }
    }

    @Test fun tileNumbersCountInStepsOfTheMapping() {
        val tiles = requireNotNull(Ncgr.parse(ncgr(filled(16), 4)))
        for ((mapping, tile, expected) in listOf(Triple(0, 3, 4), Triple(1, 3, 7), Triple(2, 1, 5), Triple(3, 1, 9), Triple(2, 3, 13))) {
            val cells = bank(listOf(Obj(0, 0, 0, 0, tile)), mapping = mapping)
            assertPicture(8, 8, cells.render(0, tiles, rows)) { _, _ -> shade(expected) }
        }
    }

    @Test fun spritesOf256ColoursReadOneByteAPixel() {
        val tiles = requireNotNull(Ncgr.parse(ncgr(ByteArray(64) { 9 } + tileBytes(16, 8, 8, ::value8), 8)))
        val cells = bank(listOf(Obj(0, 0, 1, 0, tile = 2, palette = 5, flags = 0x2000)))
        assertPicture(16, 8, cells.render(0, tiles, set)) { x, y -> shade(value8(x, y)) }
        val two = requireNotNull(Nclr.parse(nclr(shades + shades.reversed(), bits = 8)))
        val second = bank(listOf(Obj(0, 0, 1, 0, tile = 2, palette = 1, flags = 0x2000)))
        assertPicture(16, 8, second.render(0, tiles, two)) { x, y -> value8(x, y).let { if (it == 0) 0 else argb(shades[255 - it]) } }
        assertPicture(16, 8, cells.render(0, tiles, two)) { x, y -> shade(value8(x, y)) }
    }

    @Test fun spritesThatDoNotShowAreLeftOut() {
        val tiles = requireNotNull(Ncgr.parse(ncgr(filled(2), 4)))
        val cells = bank(
            listOf(Obj(0, 0, 0, 0, 0), Obj(100, 50, 0, 0, 1, flags = 0x200), Obj(-100, -50, 0, 0, 1, flags = 0x800)),
            listOf(Obj(0, 0, 0, 0, 1, flags = 0x200)),
            listOf(),
            listOf(Obj(0, 0, 0, 0, 1, flags = 0x400), Obj(0, 0, 0, 0, 0, flags = 0x1000)),
        )
        assertPicture(8, 8, cells.render(0, tiles, rows)) { _, _ -> shade(1) }
        assertNull(cells.render(1, tiles, rows))
        assertNull(cells.render(2, tiles, rows))
        assertPicture(8, 8, cells.render(3, tiles, rows)) { _, _ -> shade(2) }
    }

    @Test fun whatIsNotDrawnHereGivesNoPicture() {
        val tiles = requireNotNull(Ncgr.parse(ncgr(filled(4), 4)))
        val cells = bank(
            listOf(Obj(0, 0, 0, 0, 0)),
            listOf(Obj(0, 0, 0, 0, 0), Obj(0, 0, 0, 0, 0, flags = 0x100)),
            listOf(Obj(0, 0, 0, 0, 0, flags = 0x300)),
            listOf(Obj(0, 0, 0, 0, 0, flags = 0xC00)),
            listOf(Obj(0, 0, shape = 3, size = 0, tile = 0)),
            listOf(Obj(0, 0, 0, 0, 0, flags = 0x2000)),
        )
        assertNotNull(cells.render(0, tiles, rows))
        for (cell in 1..5) assertNull("cell $cell", cells.render(cell, tiles, rows))
        val wide = requireNotNull(Ncgr.parse(ncgr(ByteArray(64) { 9 }, 8)))
        assertNull(cells.render(0, wide, set))
        assertNotNull(cells.render(5, wide, set))
        val picture = requireNotNull(Ncgr.parse(ncgr(filled(4), 4, widthTiles = 2, heightTiles = 2, flags = 1)))
        assertNull(cells.render(0, picture, rows))

        val one = listOf(listOf(Obj(0, 0, 0, 0, 0)))
        assertNotNull(Ncer.parse(ncer(one, mapping = 3)))
        assertNotNull(Ncer.parse(ncer(one, mapping = 4)))
        assertNull(Ncer.parse(ncer(one, mapping = 5)))
        assertNull(Ncer.parse(ncer(one, transfer = 0x20)))
        assertNull(Ncer.parse(ncer(one).also { put16(it, 0x1A, 2) }))
    }

    @Test fun aCellThatReachesPastTheTilesGivesNoPicture() {
        val tiles = requireNotNull(Ncgr.parse(ncgr(filled(4), 4)))
        val cells = bank(
            listOf(Obj(0, 0, 0, 1, tile = 0)),
            listOf(Obj(0, 0, 0, 1, tile = 1)),
            listOf(Obj(0, 0, 0, 0, tile = 3)),
            listOf(Obj(0, 0, 0, 0, tile = 4)),
            listOf(Obj(0, 0, 0, 0, tile = 1023)),
        )
        assertNotNull(cells.render(0, tiles, rows))
        assertNull(cells.render(1, tiles, rows))
        assertNotNull(cells.render(2, tiles, rows))
        assertNull(cells.render(3, tiles, rows))
        assertNull(cells.render(4, tiles, rows))
    }

    @Test fun aCellPastTheLimitGivesNoPicture() {
        val tiles = requireNotNull(Ncgr.parse(ncgr(filled(64), 4)))
        val cells = bank(
            listOf(Obj(-256, 0, 0, 3, 0), Obj(255, 0, 0, 3, 0)),
            listOf(Obj(-256, 0, 0, 3, 0), Obj(192, 0, 0, 3, 0)),
            listOf(Obj(-256, -128, 0, 3, 0), Obj(192, 127, 0, 3, 0)),
        )
        assertNull(cells.render(0, tiles, rows))
        assertEquals(512 to 64, requireNotNull(cells.render(1, tiles, rows)).let { it.width to it.height })
        assertEquals(512 to 319, requireNotNull(cells.render(2, tiles, rows)).let { it.width to it.height })
    }

    @Test fun aRowThePaletteLacksGivesNoPicture() {
        val few = requireNotNull(Nclr.parse(nclr(shades.take(32))))
        val cells = bank(listOf(Obj(0, 0, 0, 0, 0, palette = 1)), listOf(Obj(0, 0, 0, 0, 0, palette = 2)))
        val tiles = requireNotNull(Ncgr.parse(ncgr(filled(1), 4)))
        assertPicture(8, 8, cells.render(0, tiles, few)) { _, _ -> shade(1, 1) }
        assertNull(cells.render(1, tiles, few))
    }

    @Test fun sixteenByteRecordsHoldTheSameCells() {
        val sprites = listOf(Obj(-20, -10, 1, 0, tile = 0, palette = 1), Obj(4, 6, 2, 0, tile = 2, palette = 3))
        val tiles = tiles4(32, 32)
        val short = requireNotNull(bank(listOf(), sprites).render(1, tiles, rows))
        val long = requireNotNull(bank(listOf(), sprites, bounds = true).render(1, tiles, rows))
        assertEquals(short.width to short.height, long.width to long.height)
        assertArrayEquals(short.pixels, long.pixels)
    }

    @Test fun noMoreCellsThanTheCapAreRead() {
        val cells = bank(*Array(Ncer.MAX_CELLS + 6) { listOf(Obj(0, 0, 0, 0, tile = it % 4)) })
        val tiles = requireNotNull(Ncgr.parse(ncgr(filled(4), 4)))
        assertEquals(Ncer.MAX_CELLS, cells.count)
        assertPicture(8, 8, cells.render(0, tiles, rows)) { _, _ -> shade(1) }
        assertPicture(8, 8, cells.render(1023, tiles, rows)) { _, _ -> shade(4) }
        assertNull(cells.render(1024, tiles, rows))
    }

    @Test fun aDamagedCellCostsItselfOnly() {
        val file = ncer(listOf(listOf(Obj(0, 0, 0, 0, 0)), listOf(Obj(0, 0, 0, 0, 1)), listOf(Obj(0, 0, 0, 0, 2))))
        val tiles = requireNotNull(Ncgr.parse(ncgr(filled(4), 4)))
        val records = 0x30
        val far = requireNotNull(Ncer.parse(file.copyOf().also { put32(it, records + 8 + 4, 13) }))
        val many = requireNotNull(Ncer.parse(file.copyOf().also { put16(it, records + 8, Ncer.MAX_SPRITES + 1) }))
        for (cells in listOf(far, many)) {
            assertEquals(3, cells.count)
            assertPicture(8, 8, cells.render(0, tiles, rows)) { _, _ -> shade(1) }
            assertNull(cells.render(1, tiles, rows))
            assertPicture(8, 8, cells.render(2, tiles, rows)) { _, _ -> shade(3) }
        }
        for (damaged in listOf(
            file.copyOf().also { it[0] = 'X'.code.toByte() },
            file.copyOf().also { it[0x10] = 'X'.code.toByte() },
            file.copyOf().also { put32(it, 0x1C, 0x1000) },
            file.copyOf().also { put32(it, 0x1C, -8) },
            file.copyOf().also { put16(it, 0x18, 6) },
            file.copyOf(0x2F),
            ByteArray(0),
        )) {
            assertNull(Ncer.parse(damaged))
        }
    }
}
