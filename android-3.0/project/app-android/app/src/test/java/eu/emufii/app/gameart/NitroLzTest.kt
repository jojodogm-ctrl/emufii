package eu.emufii.app.gameart

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NitroLzTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun alternating(count: Int) = ByteArray(count) { if (it % 2 == 0) 'A'.code.toByte() else 'B'.code.toByte() }

    private val a = 'A'.code
    private val b = 'B'.code

    @Test fun aRunRepeatsBytesAlreadyWritten() {
        assertArrayEquals(alternating(10), NitroLz.unpack(bytes(0x10, 10, 0, 0, 0x20, a, b, 0x50, 0x01)))
    }

    @Test fun aDistanceUsesAllTwelveBits() {
        val literals = ByteArray(304) { (it * 7 + 3).toByte() }
        val packed = bytes(0x10, 0x33, 0x01, 0) + literals.asList().chunked(8).flatMap { listOf<Byte>(0) + it }.toByteArray() +
            bytes(0x80, 0x01, 0x00)
        val expected = literals + literals.copyOfRange(304 - 257, 304 - 254)
        assertArrayEquals(expected, NitroLz.unpack(packed))
    }

    @Test fun theLongVariantHasThreeRunLengths() {
        assertArrayEquals(alternating(10), NitroLz.unpack(bytes(0x11, 10, 0, 0, 0x20, a, b, 0x70, 0x01)))
        assertArrayEquals(alternating(184), NitroLz.unpack(bytes(0x11, 184, 0, 0, 0x20, a, b, 0x0A, 0x50, 0x01)))
        assertArrayEquals(alternating(4935), NitroLz.unpack(bytes(0x11, 0x47, 0x13, 0, 0x20, a, b, 0x11, 0x23, 0x40, 0x01)))
    }

    @Test fun theLongVariantKeepsItsDistanceInTheLastTwelveBits() {
        val literals = ByteArray(304) { (it * 5 + 1).toByte() }
        val stored = literals.asList().chunked(8).flatMap { listOf<Byte>(0) + it }.toByteArray()
        val short = bytes(0x11, 0x33, 0x01, 0) + stored + bytes(0x80, 0x21, 0x00)
        assertArrayEquals(literals + literals.copyOfRange(47, 50), NitroLz.unpack(short))
        val medium = bytes(0x11, 0x41, 0x01, 0) + stored + bytes(0x80, 0x00, 0x01, 0x00)
        assertArrayEquals(literals + literals.copyOfRange(47, 64), NitroLz.unpack(medium))
        val long = bytes(0x11, 0x41, 0x02, 0) + stored + bytes(0x80, 0x10, 0x00, 0x01, 0x00)
        val run = ByteArray(273) { literals[47 + it % 257] }
        assertArrayEquals(literals + run, NitroLz.unpack(long))
    }

    @Test fun aZeroLengthIsFollowedByTheRealOne() {
        assertArrayEquals(alternating(10), NitroLz.unpack(bytes(0x10, 0, 0, 0, 10, 0, 0, 0, 0x20, a, b, 0x50, 0x01)))
    }

    @Test fun aNameInFrontOfTheTypeIsSkipped() {
        val packed = bytes(0x10, 10, 0, 0, 0x20, a, b, 0x50, 0x01)
        assertArrayEquals(alternating(10), NitroLz.unpack("LZ77".toByteArray() + packed))
        assertArrayEquals(alternating(10), NitroLz.unpack("CMPR".toByteArray() + packed))
    }

    @Test fun aRunStopsAtTheAnnouncedLength() {
        assertArrayEquals(alternating(5), NitroLz.unpack(bytes(0x10, 5, 0, 0, 0x20, a, b, 0x50, 0x01)))
    }

    @Test fun nothingLargerThanTheCapIsUnpacked() {
        val packed = bytes(0x10, 10, 0, 0, 0x20, a, b, 0x50, 0x01)
        assertArrayEquals(alternating(10), NitroLz.unpack(packed, 10))
        assertNull(NitroLz.unpack(packed, 9))
    }

    @Test fun theLongestRunsFillTheCapAndNoMore() {
        fun packed(size: Int): ByteArray {
            val out = Writer().u32(0x11).u32(size).u8(0x7F).u8(a)
            repeat(255) {
                if (it >= 7 && (it - 7) % 8 == 0) out.u8(0xFF)
                out.u8(0x1F).u8(0xFF).u8(0xF0).u8(0x00)
            }
            return out.toByteArray()
        }
        val whole = requireNotNull(NitroLz.unpack(packed(NitroLz.MAX_OUTPUT)))
        assertEquals(NitroLz.MAX_OUTPUT, whole.size)
        assertTrue(whole.all { it == a.toByte() })
        assertNull(NitroLz.unpack(packed(NitroLz.MAX_OUTPUT + 1)))
    }

    @Test fun aLengthNoStreamOfThatSizeCouldHoldIsRefused() {
        assertNull(NitroLz.unpack(bytes(0x10, 0xFF, 0xFF, 0x7F, 0x00, a), Int.MAX_VALUE))
        assertNull(NitroLz.unpack(bytes(0x10, 0, 0, 0, 0xFF, 0xFF, 0xFF, 0xFF, 0x00, a), Int.MAX_VALUE))
    }

    @Test fun aDamagedStreamUnpacksToNothing() {
        val packed = bytes(0x10, 10, 0, 0, 0x20, a, b, 0x50, 0x01)
        for (length in 0 until packed.size) assertNull("cut at $length", NitroLz.unpack(packed.copyOf(length)))
        assertNull(NitroLz.unpack(bytes(0x10, 4, 0, 0, 0x80, 0x10, 0x00)))
        assertNull(NitroLz.unpack(bytes(0x10, 10, 0, 0, 0x20, a, b, 0x50, 0x02)))
        assertNull(NitroLz.unpack(bytes(0x30, 10, 0, 0, 0x20, a, b, 0x50, 0x01)))
        assertNull(NitroLz.unpack(bytes(0x10, 0, 0, 0, 0, 0, 0, 0, 0x00)))
        val long = bytes(0x11, 0x47, 0x13, 0, 0x20, a, b, 0x11, 0x23, 0x40, 0x01)
        for (length in 0 until long.size) assertNull("cut at $length", NitroLz.unpack(long.copyOf(length)))
    }
}
