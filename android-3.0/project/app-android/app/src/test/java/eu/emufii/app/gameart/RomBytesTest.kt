package eu.emufii.app.gameart

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class RomBytesTest {
    private val data = ByteArray(100) { (it * 3 + 1).toByte() }

    private fun check(source: RomBytes) {
        assertEquals(100L, source.size)
        assertArrayEquals(data.copyOfRange(10, 30), source.read(10, 20))
        assertArrayEquals(data.copyOfRange(90, 100), source.read(90, 20))
        assertArrayEquals(data, source.read(0, Int.MAX_VALUE))
        for ((offset, length) in listOf(100L to 1, 101L to 5, -1L to 5, Long.MAX_VALUE to 5, 10L to 0, 10L to -1)) {
            assertEquals("$offset, $length", 0, source.read(offset, length).size)
        }
    }

    @Test fun aReadPastTheEndOfAnArrayReturnsTheBytesThatExist() = check(ArrayRomBytes(data))

    @Test fun aReadPastTheEndOfAFileReturnsTheBytesThatExist() {
        val file = File.createTempFile("gameart", ".bin")
        try {
            file.writeBytes(data)
            val closed = RandomAccessFile(file, "r").use { opened ->
                check(ChannelRomBytes(opened.channel))
                ChannelRomBytes(opened.channel)
            }
            assertEquals(0, closed.read(0, 10).size)
            assertEquals(0L, RandomAccessFile(file, "r").also { it.close() }.let { ChannelRomBytes(it.channel) }.size)
        } finally {
            file.delete()
        }
    }
}
