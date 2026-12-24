package eu.emufii.app.gameart

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NitroFsTest {
    private fun content(seed: Int, size: Int) = ByteArray(size) { (it * 31 + seed).toByte() }

    private val files = listOf(
        "banner.bin" to content(1, 40),
        "data/Scene/Shelf.carc" to content(2, 100),
        "data/Scene/Title.carc" to content(3, 7),
        "data/sound.sdat" to content(4, 64),
        "readme" to ByteArray(0),
    )
    private val image = rom(files, unnamed = listOf(content(5, 16), content(6, 24)))
    private val allocation = 0x48

    private fun open(bytes: ByteArray = image) = NitroFs.open(ArrayRomBytes(bytes))
    private fun u32(bytes: ByteArray, at: Int) = bytes.u32(at).toInt()

    @Test fun everyFileIsListedUnderItsFullPath() {
        val fs = requireNotNull(open())
        assertEquals(listOf("0", "1", "banner.bin", "readme", "data/sound.sdat", "data/Scene/Shelf.carc", "data/Scene/Title.carc"),
            fs.files.map { it.path })
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), fs.files.map { it.index })
        for ((path, content) in files) {
            val file = requireNotNull(fs.find(path))
            assertEquals(content.size.toLong(), file.size)
            assertArrayEquals(content, image.copyOfRange(file.offset.toInt(), (file.offset + file.size).toInt()))
            assertArrayEquals(content, fs.read(file))
        }
        assertNull(fs.find("data/Scene"))
        assertNull(fs.find("Shelf.carc"))
    }

    @Test fun aFileWithoutANameIsListedUnderItsNumber() {
        val fs = requireNotNull(open())
        assertArrayEquals(content(5, 16), fs.read(requireNotNull(fs.find("0"))))
        assertArrayEquals(content(6, 24), fs.read(requireNotNull(fs.find("1"))))
    }

    @Test fun aFileLargerThanTheCapIsNotRead() {
        val fs = requireNotNull(open())
        val file = requireNotNull(fs.find("data/Scene/Shelf.carc"))
        assertEquals(100, fs.read(file, 100)?.size)
        assertNull(fs.read(file, 99))
        assertNull(fs.read(NitroFs.Entry("big", 0, 0, NitroFs.MAX_FILE + 1L)))
        assertNull(fs.read(file.copy(size = -1)))
    }

    @Test fun aFileThatRunsPastTheRomIsLeftOutAlone() {
        val table = u32(image, allocation)
        val damaged = image.copyOf().also {
            put32(it, table + 2 * 8 + 4, image.size + 1)
            put32(it, table + 3 * 8, 0)
            put32(it, table + 3 * 8 + 4, 0)
            put32(it, table + 4 * 8, u32(image, table + 4 * 8 + 4) + 1)
        }
        assertEquals(listOf("0", "1", "data/Scene/Shelf.carc", "data/Scene/Title.carc"), requireNotNull(open(damaged)).files.map { it.path })
        val cut = requireNotNull(open(image.copyOf(image.size - 1)))
        assertEquals(6, cut.files.size)
        assertNull(cut.find("data/Scene/Title.carc"))
    }

    @Test fun aFileTheRomEndsBeforeIsNotRead() {
        val fs = requireNotNull(open())
        val file = requireNotNull(fs.find("banner.bin"))
        assertNull(fs.read(file.copy(offset = image.size - 10L)))
        assertNull(fs.read(file.copy(offset = image.size + 10L)))
        assertNull(fs.read(file.copy(offset = -5)))
    }

    @Test fun aNameTableOutsideTheRomOnlyCostsTheNames() {
        for (damaged in listOf(
            image.copyOf().also { put32(it, 0x40, image.size + 1) },
            image.copyOf().also { put32(it, 0x44, image.size) },
            image.copyOf().also { put32(it, 0x44, 0) },
        )) {
            val fs = requireNotNull(open(damaged))
            assertEquals(listOf("0", "1", "2", "3", "4", "5", "6"), fs.files.map { it.path })
            assertArrayEquals(files[1].second, fs.read(requireNotNull(fs.find("5"))))
        }
    }

    @Test fun aNameTableCutShortNamesWhatItStillHolds() {
        val names = u32(image, 0x40)
        val cut = image.copyOf().also { put32(it, 0x44, 8 * 3 + 12) }
        assertEquals(listOf("0", "1", "banner.bin", "3", "4", "5", "6"), requireNotNull(open(cut)).files.map { it.path })
        val ended = image.copyOf().also { it[names + 8 * 3] = 0 }
        assertEquals(listOf("0", "1", "2", "3", "4", "5", "6"), requireNotNull(open(ended)).files.map { it.path })
    }

    @Test fun anAllocationTableOutsideTheRomOpensNothing() {
        assertNull(open(image.copyOf().also { put32(it, 0x48, image.size + 1) }))
        assertNull(open(image.copyOf().also { put32(it, 0x4C, image.size) }))
        assertNull(open(image.copyOf(0x4F)))
        assertNull(open(ByteArray(0)))
        assertEquals(0, requireNotNull(open(ByteArray(0x200))).files.size)
    }

    @Test(timeout = 5000) fun aFolderThatHoldsItsParentIsWalkedOnce() {
        val names = Writer()
            .u32(16).u16(0).u16(2)
            .u32(23).u16(1).u16(0xF000)
            .u8(1).text("a").u8(0x81).text("d").u16(0xF001).u8(0)
            .u8(1).text("b").u8(0x82).text("up").u16(0xF000).u8(0x82).text("me").u16(0xF001).u8(1).text("c").u8(0)
            .toByteArray()
        assertArrayEquals(arrayOf("a", "d/b", "d/c", null), NitroNames.paths(names, 4))
    }

    @Test(timeout = 5000) fun foldersThatShareOneListDoNotMultiplyTheWork() {
        val folders = 4096
        val names = Writer()
        repeat(folders) { names.u32(folders * 8).u16(0).u16(folders) }
        repeat(folders - 1) { names.u8(0x81).text("d").u16(0xF001 + it) }
        repeat(60_000) { names.u8(1).text("f") }
        val paths = NitroNames.paths(names.u8(0).toByteArray(), 70_000)
        assertEquals(60_000, paths.count { it != null })
        assertEquals("f", paths[0])
    }

    @Test fun aFolderNumberTheTableDoesNotHoldIsSkipped() {
        val names = Writer()
            .u32(8).u16(0).u16(1)
            .u8(0x81).text("x").u16(0xF005).u8(0x81).text("y").u16(0x0001).u8(1).text("a").u8(0x80).u8(1).text("b").u8(0)
            .toByteArray()
        assertArrayEquals(arrayOf("a", null), NitroNames.paths(names, 2))
        val low = Writer()
            .u32(16).u16(0).u16(2).u32(21).u16(0).u16(0xF000)
            .u8(0x81).text("y").u16(0x0001).u8(0)
            .u8(2).text("in").u8(0)
            .toByteArray()
        assertArrayEquals(arrayOfNulls<String>(1), NitroNames.paths(low, 1))
        assertArrayEquals(arrayOf("y/in"), NitroNames.paths(low.copyOf().also { put16(it, 18, 0xF001) }, 1))
        assertArrayEquals(arrayOfNulls<String>(2), NitroNames.paths(ByteArray(7), 2))
        assertArrayEquals(arrayOfNulls<String>(2), NitroNames.paths(Writer().u32(0xFFFFFFFF.toInt()).u16(0).u16(0xFFFF).toByteArray(), 2))
    }

    @Test fun aPathLongerThanTheCapIsLeftWithoutAName() {
        val deep = (1..5).joinToString("/") { "d".repeat(120) }
        val (names, _) = nameTable(listOf("$deep/in", "top"))
        assertArrayEquals(arrayOf("top", null), NitroNames.paths(names, 2))
        val (kept, _) = nameTable(listOf("${deep.dropLast(121)}/in", "top"))
        assertEquals(486, requireNotNull(NitroNames.paths(kept, 2)[1]).length)
    }

    @Test fun aNameTableLongerThanTheCapIsReadUpToIt() {
        fun paths(far: Int): List<String> {
            val names = Writer()
                .u32(16).u16(0).u16(2).u32(far).u16(1).u16(0xF000)
                .u8(1).text("a").u8(0x81).text("d").u16(0xF001).u8(0)
                .bytes(ByteArray(far - 23)).u8(1).text("b").u8(0)
                .toByteArray()
            val out = Writer().bytes(ByteArray(0x200)).bytes(names).align(4)
            val table = out.size
            val long = out.u32(table + 16).u32(table + 17).u32(table + 17).u32(table + 18).u16(0).toByteArray().also {
                put32(it, 0x40, 0x200)
                put32(it, 0x44, names.size)
                put32(it, 0x48, table)
                put32(it, 0x4C, 16)
            }
            return requireNotNull(open(long)).files.map { it.path }
        }
        assertEquals(listOf("a", "d/b"), paths(NitroFs.MAX_NAME_TABLE - 2))
        assertEquals(listOf("a", "1"), paths(NitroFs.MAX_NAME_TABLE - 1))
    }

    @Test fun noMoreFilesThanTheCapAreListed() {
        val count = NitroFs.MAX_FILES + 5
        val table = Writer().bytes(ByteArray(0x200))
        repeat(count) { table.u32(0x100).u32(0x104) }
        val crowded = table.toByteArray().also {
            put32(it, 0x48, 0x200)
            put32(it, 0x4C, count * 8)
        }
        val fs = requireNotNull(open(crowded))
        assertEquals(NitroFs.MAX_FILES, fs.files.size)
        assertEquals("19999", fs.files.last().path)
    }
}
