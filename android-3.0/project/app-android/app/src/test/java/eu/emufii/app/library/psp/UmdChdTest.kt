package eu.emufii.app.library.psp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UmdChdTest {

    @Test
    fun `a compressed UMD exposes its PARAM SFO through the disc reader`() {
        // Synthetic DVD CHD with just the four-byte SFO signature in PSP_GAME.
        val bytes = requireNotNull(javaClass.getResourceAsStream("/chd/umd.chd")).use { it.readBytes() }
        val source = UmdIso.Source { offset, length ->
            if (offset + length > bytes.size) null
            else bytes.copyOfRange(offset.toInt(), offset.toInt() + length)
        }
        val path = listOf("PSP_GAME", "PARAM.SFO")
        assertNull(UmdIso.find(source, path))
        val disc = requireNotNull(UmdIso.fromChd(source))
        val entry = requireNotNull(UmdIso.find(disc, path))
        assertArrayEquals("\u0000PSF".toByteArray(), disc.read(entry.offset, entry.size))
    }
}
