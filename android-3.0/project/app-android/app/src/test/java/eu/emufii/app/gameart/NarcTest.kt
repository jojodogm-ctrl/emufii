package eu.emufii.app.gameart

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NarcTest {
    private fun content(seed: Int, size: Int) = ByteArray(size) { (it * 13 + seed).toByte() }

    private val files = listOf(
        "common/trophy.nce.ncer" to content(1, 30),
        "common/trophy.nce.ncgr" to content(2, 61),
        "common/trophy_o.NCLR" to content(3, 32),
        "extra/icons/star.bin" to content(4, 5),
        "top.txt" to content(5, 9),
    )
    private val archive = narc(files)

    @Test fun membersAreListedUnderTheirFolders() {
        val narc = requireNotNull(Narc.open(archive))
        assertEquals(
            listOf("top.txt", "common/trophy.nce.ncer", "common/trophy.nce.ncgr", "common/trophy_o.NCLR", "extra/icons/star.bin"),
            narc.files.map { it.path },
        )
        for ((path, content) in files) assertArrayEquals(path, content, narc.read(requireNotNull(narc.find(path))))
        assertNull(narc.find("common"))
        assertEquals(archive.size, narc.size)
    }

    @Test fun membersWithoutNamesGoByTheirNumber() {
        val narc = requireNotNull(Narc.open(narc(files, named = false)))
        assertEquals(listOf("0", "1", "2", "3", "4"), narc.files.map { it.path })
        assertArrayEquals(files[3].second, narc.read(requireNotNull(narc.find("3"))))
    }

    @Test fun aPackedArchiveOpensLikeAPlainOne() {
        for (packed in listOf(lzStored(archive), lzStored(archive, 0x11))) {
            val narc = requireNotNull(Narc.open(packed))
            assertArrayEquals(files[2].second, narc.read(requireNotNull(narc.find("common/trophy_o.NCLR"))))
            assertEquals(archive.size, narc.size)
        }
        assertNull(Narc.open(lzStored(content(9, 64))))
        assertNull(Narc.open(lzStored(lzStored(archive))))
    }

    @Test fun aMemberLargerThanTheCapIsNotRead() {
        val narc = requireNotNull(Narc.open(archive))
        val member = requireNotNull(narc.find("common/trophy.nce.ncgr"))
        assertEquals(61, narc.read(member, 61)?.size)
        assertNull(narc.read(member, 60))
        assertNull(narc.read(member.copy(size = archive.size)))
        assertNull(narc.read(member.copy(offset = -1)))
        assertNull(narc.read(member.copy(size = -1)))
        assertNull(narc.read(member.copy(offset = Int.MAX_VALUE)))
    }

    @Test fun aMemberThatRunsPastTheDataIsLeftOutAlone() {
        val damaged = archive.copyOf().also {
            put32(it, 0x1C + 1 * 8 + 4, archive.size)
            put32(it, 0x1C + 3 * 8, it.u32(0x1C + 3 * 8 + 4).toInt() + 1)
        }
        assertEquals(listOf("top.txt", "common/trophy.nce.ncgr", "extra/icons/star.bin"), requireNotNull(Narc.open(damaged)).files.map { it.path })
    }

    @Test fun aDamagedBlockOpensNothing() {
        val names = 0x10 + archive.u32(0x14).toInt()
        val data = names + archive.u32(names + 4).toInt()
        assertEquals("GMIF", String(archive, data, 4))
        for (damaged in listOf(
            archive.copyOf().also { it[0] = 'M'.code.toByte() },
            archive.copyOf().also { it[0x10] = 'X'.code.toByte() },
            archive.copyOf().also { it[names] = 'X'.code.toByte() },
            archive.copyOf().also { it[data] = 'X'.code.toByte() },
            archive.copyOf().also { put32(it, 0x14, archive.size) },
            archive.copyOf().also { put32(it, 0x14, 7) },
            archive.copyOf().also { put32(it, names + 4, archive.size) },
            archive.copyOf().also { put32(it, 0x14, 8) },
            archive.copyOf(data + 7),
            ByteArray(0),
        )) {
            assertNull(Narc.open(damaged))
        }
        assertEquals(5, requireNotNull(Narc.open(archive.copyOf().also { put32(it, data + 4, 0) })).files.size)
        assertEquals(1, requireNotNull(Narc.open(archive.copyOf().also { put16(it, 0x18, 1) })).files.size)
        assertEquals(5, requireNotNull(Narc.open(archive.copyOf().also { put16(it, 0x18, 0xFFFF) })).files.size)
    }

    @Test fun noMoreMembersThanTheCapAreListed() {
        val count = Narc.MAX_FILES + 5
        val allocation = Writer().u16(count).u16(0)
        repeat(count) { allocation.u32(0).u32(4) }
        val crowded = Writer().text("NARC").u16(0xFFFE).u16(0x0100).u32(0).u16(0x10).u16(3)
            .text("BTAF").u32(8 + allocation.size).bytes(allocation.toByteArray())
            .text("BTNF").u32(16).u32(4).u16(0).u16(1)
            .text("GMIF").u32(12).u32(0x12345678)
            .toByteArray()
        val narc = requireNotNull(Narc.open(crowded))
        assertEquals(Narc.MAX_FILES, narc.files.size)
        assertEquals("4095", narc.files.last().path)
        assertArrayEquals(byteArrayOf(0x78, 0x56, 0x34, 0x12), narc.read(narc.files.last()))
    }
}
