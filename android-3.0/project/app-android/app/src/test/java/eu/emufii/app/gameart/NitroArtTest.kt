package eu.emufii.app.gameart

import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NitroArtTest {
    private val shades = List(256) { (it * 119 + 7) and 0x7FFF }
    private val palette = nclr(shades.take(64))

    private fun value(seed: Int, x: Int, y: Int) = if ((x + 2 * y + seed) % 5 == 0) 0 else (x * 7 + y * 3 + seed) % 15 + 1
    private fun shade(value: Int, row: Int = 0) = if (value == 0) 0 else argb(shades[row * 16 + value])
    private fun tileFile(seed: Int) = ncgr(tileBytes(16, 16, 4) { x, y -> value(seed, x, y) }, 4)

    /** The four tiles as one 16x16 sprite, then the second tile alone in the palette's second row. */
    private val pair = ncer(listOf(listOf(Obj(-8, -8, 0, 1, tile = 0)), listOf(Obj(0, 0, 0, 0, tile = 1, palette = 1))))

    private fun whole(seed: Int) = IntArray(256) { shade(value(seed, it % 16, it / 16)) }
    private fun second(seed: Int) = IntArray(64) { shade(value(seed, 8 + it % 8, it / 8), 1) }

    private val shelf = narc(
        listOf(
            "common/trophy.nce.ncer" to pair,
            "common/trophy.nce.ncgr" to tileFile(1),
            "common/trophy_o.NCLR" to palette,
            "common/notes.txt" to ByteArray(3),
        ),
    )
    private val game = rom(
        listOf(
            "ui/hero.ncgr" to tileFile(0),
            "ui/hero.nclr" to palette,
            "ui/hero.ncer" to pair,
            "data/Scene/Shelf.carc" to lzStored(shelf),
            "data/font.narc" to narc(listOf("font.NCGR" to tileFile(2), "font.NCLR" to palette)),
            "data/nested.narc" to narc(listOf("inner.narc" to narc(listOf("deep.ncgr" to tileFile(3), "deep.nclr" to palette)))),
            "data/numbers.narc" to narc(listOf("a.ncgr" to tileFile(4), "a.nclr" to palette), named = false),
            "data/broken.narc" to ByteArray(40) { 0x55 },
            "sound/music.sdat" to ByteArray(16),
        ),
    )
    private val art = requireNotNull(NitroArt.open(ArrayRomBytes(game)))

    private val hero = ArtCandidate(null, "ui/hero.ncgr", "ui/hero.nclr", "ui/hero.ncer")
    private val trophies = ArtCandidate("data/Scene/Shelf.carc", "common/trophy.nce.ncgr", "common/trophy_o.NCLR", "common/trophy.nce.ncer")
    private val font = ArtCandidate("data/font.narc", "font.NCGR", "font.NCLR", null)

    private fun open(vararg files: Pair<String, ByteArray>) = requireNotNull(NitroArt.open(ArrayRomBytes(rom(files.toList()))))

    @Test fun filesThatDrawTogetherAreFoundByTheirNames() {
        val found = NitroArt.groups(
            null,
            listOf(
                "ui/hero.NCLR", "ui/hero.NCGR", "ui/hero.NCER", "ui/hero.NANR",
                "ui/font.ncgr", "ui/font.nclr",
                "bg/lone.ncgr", "bg/hero.nclr", "bg/stray.ncer",
                "menu/cup.nce.ncgr", "menu/cup.nce.ncer", "menu/cup_o.NCLR",
                "menu/flag.nce.ncgr", "menu/flag.nclr",
                "menu/sign.ncbr", "menu/sign.nclr", "menu/sign_o.nclr",
                "readme.txt", "ncgr", "x.ncgr.bak",
            ),
        )
        assertEquals(
            listOf(
                ArtCandidate(null, "menu/cup.nce.ncgr", "menu/cup_o.NCLR", "menu/cup.nce.ncer"),
                ArtCandidate(null, "menu/flag.nce.ncgr", "menu/flag.nclr", null),
                ArtCandidate(null, "menu/sign.ncbr", "menu/sign.nclr", null),
                ArtCandidate(null, "ui/font.ncgr", "ui/font.nclr", null),
                ArtCandidate(null, "ui/hero.NCGR", "ui/hero.NCLR", "ui/hero.NCER", animation = "ui/hero.NANR"),
            ),
            found,
        )
    }

    @Test fun theClosestPaletteNameWins() {
        fun chosen(vararg paths: String) = NitroArt.groups("a.narc", paths.toList()).single().palette
        assertEquals("x.nce.nclr", chosen("x.nce.ncgr", "x.nce.nclr", "x_o.nclr", "x.nclr"))
        assertEquals("x_o.nclr", chosen("x.nce.ncgr", "x_o.nclr", "x.nclr"))
        assertEquals("x.nclr", chosen("x.nce.ncgr", "x.nclr"))
        assertEquals("x_o.nclr", chosen("x.ncgr", "x_o.nclr"))
        assertEquals("X.NCLR", chosen("x.ncgr", "X.NCLR", "x.nclr"))
        assertEquals("a.narc:x.ncgr", NitroArt.groups("a.narc", listOf("x.ncgr", "x.nclr")).single().id)
        assertEquals("x.ncgr", NitroArt.groups(null, listOf("x.ncgr", "x.nclr")).single().id)
    }

    @Test fun aGameListsItsLooseFilesThenEachArchiveOneLevelDeep() {
        assertEquals(listOf(hero, trophies, font), art.candidates())
    }

    @Test fun aCandidateWithCellsDecodesToOnePictureACell() {
        for ((candidate, seed) in listOf(hero to 0, trophies to 1)) {
            val images = art.decode(candidate)
            assertEquals(listOf("${candidate.id}#0", "${candidate.id}#1"), images.map { it.id })
            assertEquals(listOf(16 to 16, 8 to 8), images.map { it.width to it.height })
            assertArrayEquals(whole(seed), images[0].pixels)
            assertArrayEquals(second(seed), images[1].pixels)
        }
        assertEquals("ui/hero.ncgr", hero.id)
        assertEquals("data/Scene/Shelf.carc:common/trophy.nce.ncgr", trophies.id)
    }

    @Test fun tilesWithoutCellsDecodeToOneSheet() {
        val sheet = art.decode(font).single()
        assertEquals("data/font.narc:font.NCGR", sheet.id)
        assertEquals(16 to 16, sheet.width to sheet.height)
        assertArrayEquals(whole(2), sheet.pixels)
        val loose = art.decode(hero.copy(cells = null)).single()
        assertEquals("ui/hero.ncgr", loose.id)
        assertArrayEquals(whole(0), loose.pixels)
    }

    @Test fun whatCannotBeShownIsLeftOut() {
        val drawn = tileBytes(8, 8, 4) { x, y -> value(1, x, y) }
        val sheet = ncgr(drawn + ByteArray(32) + tileBytes(8, 8, 4) { x, y -> value(2, x, y) } + drawn, 4)
        val cells = ncer(
            listOf(
                listOf(Obj(0, 0, 0, 0, tile = 0)),
                listOf(Obj(0, 0, 0, 0, tile = 1)),
                listOf(Obj(0, 0, 0, 0, tile = 3)),
                listOf(Obj(-256, 0, 0, 0, tile = 0), Obj(255, 0, 0, 0, tile = 0)),
                listOf(Obj(0, 0, 0, 0, tile = 2, flags = 0x100)),
                listOf(Obj(0, 0, 0, 0, tile = 2)),
                listOf(Obj(0, 0, 0, 0, tile = 0, palette = 1)),
                listOf(Obj(50, 20, 0, 0, tile = 0)),
            ),
        )
        val other = open(
            "set.ncgr" to sheet, "set.nclr" to palette, "set.ncer" to cells,
            "wide.ncgr" to ncgr(ByteArray(65 * 32) { 0x11 }, 4, widthTiles = 65, heightTiles = 1), "wide.nclr" to palette,
            "blank.ncgr" to ncgr(ByteArray(128), 4), "blank.nclr" to palette,
        )
        val found = other.candidates()
        assertEquals(listOf("blank.ncgr", "set.ncgr", "wide.ncgr"), found.map { it.id })
        assertEquals(listOf("set.ncgr#0", "set.ncgr#5", "set.ncgr#6"), other.decode(found[1]).map { it.id })
        assertTrue(other.decode(found[0]).isEmpty())
        assertTrue(other.decode(found[2]).isEmpty())
    }

    @Test fun aPictureAnEarlierCandidateGaveIsNotGivenAgain() {
        val other = open(
            "a/one.ncgr" to tileFile(5), "a/one.nclr" to palette,
            "b/same.ncgr" to tileFile(5), "b/same.nclr" to palette,
            "c/both.ncgr" to tileFile(5), "c/both.nclr" to palette, "c/both.ncer" to pair,
            "d/new.ncgr" to tileFile(6), "d/new.nclr" to palette,
        )
        val found = other.candidates()
        val given = ArrayList<Pair<String, List<String>>>()
        other.decodeAll(found) { candidate, images -> given += candidate.id to images.map { it.id } }
        assertEquals(
            listOf(
                "a/one.ncgr" to listOf("a/one.ncgr"),
                "c/both.ncgr" to listOf("c/both.ncgr#1"),
                "d/new.ncgr" to listOf("d/new.ncgr"),
            ),
            given,
        )
        assertEquals(listOf("b/same.ncgr"), other.decode(found[1]).map { it.id })
        assertEquals(listOf("c/both.ncgr#0", "c/both.ncgr#1"), other.decode(found[2]).map { it.id })
    }

    @Test fun cancellingStopsBeforeTheNextCandidate() {
        val found = art.candidates()
        var asked = 0
        val given = ArrayList<ArtCandidate>()
        art.decodeAll(found, cancelled = { asked++ == 2 }) { candidate, _ -> given += candidate }
        assertEquals(listOf(hero, trophies), given)
        assertEquals(3, asked)
        art.decodeAll(found, cancelled = { true }) { _, _ -> throw AssertionError() }
    }

    @Test fun cancellingStopsBeforeTheNextArchive() {
        var asked = 0
        assertEquals(listOf(hero, trophies), art.candidates { asked++ == 1 })
        assertEquals(2, asked)
        assertEquals(listOf(hero), art.candidates { true })
    }

    @Test fun whatIsMissingOrDamagedDecodesToNothing() {
        for (candidate in listOf(
            hero.copy(tiles = "ui/none.ncgr"),
            hero.copy(palette = "ui/none.nclr"),
            hero.copy(cells = "ui/none.ncer"),
            hero.copy(tiles = "ui/hero.nclr"),
            hero.copy(palette = "ui/hero.ncgr"),
            hero.copy(cells = "ui/hero.nclr"),
            hero.copy(archive = "data/font.narc"),
            trophies.copy(archive = "data/broken.narc"),
            trophies.copy(archive = "data/none.carc"),
            trophies.copy(archive = "ui/hero.ncgr"),
            trophies.copy(archive = null),
        )) {
            assertTrue(candidate.toString(), art.decode(candidate).isEmpty())
        }
        assertEquals(2, art.decode(hero).size)
        assertEquals(2, art.decode(trophies).size)
        assertNull(NitroArt.open(ArrayRomBytes(ByteArray(0x4F))))
        assertNull(NitroArt.open(ArrayRomBytes(game.copyOf().also { put32(it, 0x48, game.size) })))
    }

    @Test fun looseFilesAGamePacksAreUnpacked() {
        val packed = open("p.ncgr" to lzStored(tileFile(7)), "p.nclr" to lzStored(palette, 0x11), "p.ncer" to lzStored(pair))
        val images = packed.decode(packed.candidates().single())
        assertEquals(listOf("p.ncgr#0", "p.ncgr#1"), images.map { it.id })
        assertArrayEquals(whole(7), images[0].pixels)
        assertArrayEquals(second(7), images[1].pixels)
    }

    @Test fun noMoreCandidatesThanTheCapAreListed() {
        val crowd = narc(List(2048) { "s$it.ncgr" to ByteArray(0) } + List(2048) { "s$it.nclr" to ByteArray(0) })
        val crowded = open(*Array(5) { "a$it.narc" to crowd })
        val found = crowded.candidates()
        assertEquals(NitroArt.MAX_CANDIDATES, found.size)
        assertEquals("a4.narc", found.last().archive)
        assertTrue(crowded.decode(found.last()).isEmpty())
    }

    @Test fun noMoreArchivesThanTheCapAreOpened() {
        val small = narc(listOf("x.ncgr" to ByteArray(0), "x.nclr" to ByteArray(0)))
        val crowded = open(*Array(NitroArt.MAX_ARCHIVES + 3) { "a$it.narc" to small })
        assertEquals(NitroArt.MAX_ARCHIVES, crowded.candidates().size)
    }

    @Test fun archivesPastTheByteBudgetAreNotOpened() {
        val empty = narc(listOf("x.ncgr" to ByteArray(0), "x.nclr" to ByteArray(0))).size
        val large = narc(listOf("x.ncgr" to ByteArray(NitroFs.MAX_FILE - empty), "x.nclr" to ByteArray(0)))
        assertEquals(NitroFs.MAX_FILE, large.size)
        val count = 140
        val (names, _) = nameTable(List(count) { "a$it.narc" })
        val out = Writer().bytes(ByteArray(0x200)).bytes(names).align(4)
        val table = out.size
        repeat(count) { out.u32(table + count * 8).u32(table + count * 8 + large.size) }
        val image = out.bytes(large).toByteArray().also {
            put32(it, 0x40, 0x200)
            put32(it, 0x44, names.size)
            put32(it, 0x48, table)
            put32(it, 0x4C, count * 8)
        }
        val found = requireNotNull(NitroArt.open(ArrayRomBytes(image))).candidates()
        assertEquals((NitroArt.MAX_ARCHIVE_BYTES / (2L * NitroFs.MAX_FILE)).toInt(), found.size)
        assertEquals(128, found.size)
    }

    @Test fun aCandidateStopsOnceItsPicturesFillTheBudget() {
        val cells = ncer(
            List(40) { cell ->
                List(32) {
                    Obj(-256 + it % 8 * 64, -128 + it / 8 * 64, 0, 3, tile = 0, palette = cell % 16, flipX = cell in 16..31, flipY = cell >= 32)
                }
            },
        )
        val large = open(
            "big.ncgr" to ncgr(tileBytes(64, 64, 4) { x, y -> value(8, x, y) }, 4),
            "big.nclr" to nclr(shades),
            "big.ncer" to cells,
        )
        val images = large.decode(large.candidates().single())
        assertEquals(32, NitroArt.MAX_PIXELS / (512 * 256))
        assertEquals(List(32) { "big.ncgr#$it" }, images.map { it.id })
        assertTrue(images.all { it.width == 512 && it.height == 256 })
    }

    @Test fun pastTheCapAPictureThatComesBackIsNotNoticed() {
        val random = Random(3)
        val cells = ncer(
            List(1024) { listOf(Obj(0, 0, 0, 0, tile = it % 16, palette = it / 16 % 16, flipX = it / 256 % 2 == 1, flipY = it / 512 == 1)) },
        )
        val sets = List(65) { "c$it.ncgr" to ncgr(ByteArray(16 * 32) { (random.nextInt(15) + 1 or (random.nextInt(15) + 1 shl 4)).toByte() }, 4) }
        val many = open(*sets.toTypedArray(), "p.nclr" to nclr(shades), "all.ncer" to cells)
        val list = sets.map { ArtCandidate(null, it.first, "p.nclr", "all.ncer") }
        val given = ArrayList<Pair<String, Int>>()
        many.decodeAll(list + list.first() + list.last()) { candidate, images -> given += candidate.id to images.size }
        assertEquals(NitroArt.MAX_REMEMBERED, 64 * 1024)
        assertEquals(List(65) { "c$it.ncgr" to 1024 } + ("c64.ncgr" to 1024), given)
    }
}
