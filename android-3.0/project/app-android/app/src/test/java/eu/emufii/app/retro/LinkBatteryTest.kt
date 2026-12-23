package eu.emufii.app.retro

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun redSave(owner: Int, member: Int): ByteArray = ByteArray(32768).apply {
    this[0x2599] = 0x50
    this[0x2606] = owner.toByte()
    this[0x2f2c] = 1
    this[0x2f2d] = 1
    this[0x2f2e] = -1
    this[0x2f34] = 1
    this[0x2f40] = member.toByte()
    this[0x2f4f] = 42
    this[0x3523] = (255 - sumOf { it.toInt() }).toByte()
}

class LinkBatteryTest {
    private fun read(kind: LinkSave, raw: ByteArray) = requireNotNull(LinkBattery.read(kind, raw.inputStream()))

    @Test fun onlyReciprocalTradesBetweenTheOriginalTrainersCanFinish() {
        val a = read(LinkSave.RBY, redSave(1, 23))
        val b = read(LinkSave.RBY, redSave(2, 45))
        val first = redSave(1, 45)
        val second = redSave(2, 23)
        assertTrue(a.exchangedWith(b, first, second))
        assertFalse(a.exchangedWith(b, a.ram, b.ram))
        assertFalse(a.exchangedWith(b, first, b.ram))
        assertFalse(a.exchangedWith(b, redSave(1, 55), second))
        assertFalse(a.exchangedWith(b, second, first))
        assertNull(a.export(second))
        val result = a.export(first)
        a.clear()
        assertTrue(a.ram.all { it.toInt() == 0 })
        assertArrayEquals(first, result)
    }

    @Test fun brokenOrOversizeSavesAreRejectedBeforePlay() {
        val save = redSave(1, 2)
        for (invalid in listOf(save.copyOf(200), save + 0, save.copyOf().also { it[0x2765] = 3 })) {
            assertNull(LinkBattery.read(LinkSave.RBY, invalid.inputStream()))
        }
        for (kind in LinkSave.entries) {
            assertNull(LinkBattery.read(kind, ByteArray(kind.bytes).inputStream()))
        }
        assertNull(LinkBattery.read(LinkSave.GS, save.inputStream()))
    }

    private fun color(crystal: Boolean, owner: Int, member: Int): ByteArray {
        val offset = if (crystal) 0x2865 else 0x288a
        return ByteArray(32768).apply {
            this[0x2009] = owner.toByte()
            this[offset] = 1
            this[offset + 1] = 1
            this[offset + 2] = -1
            this[offset + 8] = 1
            this[offset + 14] = member.toByte()
            val sum = sumOf { it.toInt() and 255 }.toShort()
            ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).putShort(if (crystal) 0x2d0d else 0x2d69, sum)
        }
    }

    @Test fun crystalAndGoldKeepTheirOwnClockTrailers() {
        val clock = ByteArray(48) { it.toByte() }
        val a = read(LinkSave.GS, color(false, 1, 11) + clock)
        val b = read(LinkSave.CRYSTAL, color(true, 2, 22) + clock.copyOf(44))
        val first = color(false, 1, 22)
        val second = color(true, 2, 11)
        assertTrue(a.exchangedWith(b, first, second))
        assertArrayEquals(first + clock, a.export(first))
        assertArrayEquals(second + clock.copyOf(44), b.export(second))
        assertNull(LinkBattery.read(LinkSave.GS, second.inputStream()))
        assertNull(LinkBattery.read(LinkSave.GS, (first + clock.copyOf(45)).inputStream()))
    }

    private fun firered(owner: Int, member: Int, version: Int): ByteArray {
        val data = ByteBuffer.allocate(131072).order(ByteOrder.LITTLE_ENDIAN)
        for (slot in 0..1) {
            for (id in 0..13) {
                val base = 4096 * (slot * 14 + (id + slot + 3) % 14)
                data.putShort(base + 0xff4, id.toShort())
                data.putInt(base + 0xff8, 0x08012025)
                data.putInt(base + 0xffc, version + slot)
                when (id) {
                    0 -> {
                        data.putInt(base + 10, owner)
                        data.putInt(base + 0xac, 1)
                        data.putShort(base + 0xff6, (owner + 1).toShort())
                    }
                    1 -> {
                        data.put(base + 0x34, 1)
                        data.putInt(base + 0x38, member)
                        data.putShort(base + 0xff6, (member + 1).toShort())
                    }
                }
            }
        }
        return data.array()
    }

    @Test fun aTornAdvanceSaveIsNeverOfferedForExport() {
        val a = read(LinkSave.FRLG, firered(8, 11, 42))
        val b = read(LinkSave.FRLG, firered(9, 22, 100))
        val first = firered(8, 22, 43)
        val second = firered(9, 11, 101)
        assertTrue(a.exchangedWith(b, first, second))
        assertNull(a.export(firered(8, 22, 42)))
        assertNull(LinkBattery.read(LinkSave.RS, first.inputStream()))
        assertNull(LinkBattery.read(LinkSave.EMERALD, first.inputStream()))
        first[0x10] = 1
        read(LinkSave.FRLG, first)
        assertNull(a.export(first))
        first[0xe000 + 0xff4] = -1
        assertNull(LinkBattery.read(LinkSave.FRLG, first.inputStream()))
    }

    @Test fun advanceCountersWrapAndTheLatestCompleteBankWins() {
        val a = read(LinkSave.FRLG, firered(8, 11, -2))
        val next = firered(8, 22, -1)
        firered(8, 11, -1).copyInto(next, endIndex = 0xe000)
        assertArrayEquals(next, a.export(next))
    }
}
