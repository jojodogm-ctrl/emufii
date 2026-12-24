package eu.emufii.app.gameart

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkshopFormatsTest {
    @Test fun tilesAreReadFromChrAfterTrainerAndProgram() {
        val trainer = 512
        val program = 16 * 1024
        val offset = 16 + trainer + program
        val data = ByteArray(offset + 8192)
        "NES\u001A".encodeToByteArray().copyInto(data)
        data[4] = 1
        data[5] = 1
        data[6] = 4
        data[offset] = 0x80.toByte()
        data[offset + 8] = 0x40
        val rom = ArrayRomBytes(data)
        val groups = NesArt.groups(rom)
        assertEquals(2, groups.size)
        val images = NesArt.decode(rom, groups.first())
        assertEquals(2, images.size)
        assertEquals(128, images.first().width)
        assertEquals(listOf(0xFF606670.toInt(), 0xFFADB5C1.toInt(), 0), images.last().pixels.take(3))
        data[5] = 0
        assertTrue(NesArt.groups(ArrayRomBytes(data)).isEmpty())
    }

    @Test fun megaDriveReadsTheHighNibbleFirst() {
        val img = MegaDriveTiles.decode(ByteArray(32).apply { this[0] = 0xF1.toByte() }, 0).last()
        assertEquals(0xFFFFFFFF.toInt(), img.pixels[0])
        assertEquals(0xFF111111.toInt(), img.pixels[1])
    }

    @Test fun ctrTextureUntilesRgb565() {
        val data = ByteBuffer.allocate(168).order(ByteOrder.LITTLE_ENDIAN)
        val footer = 128
        data.position(footer)
        data.put("CLIM".encodeToByteArray()).putShort(0xFEFF.toShort()).putShort(20)
        data.position(footer + 20)
        data.put("imag".encodeToByteArray())
        data.putShort(footer + 28, 8).putShort(footer + 30, 8)
        data.put(footer + 32, 5)
        data.putInt(footer + 36, 128)
        data.putShort(4 * 2, 0xF800.toShort())
        val result = CtrTexture.decode("red", data.array())
        assertNotNull(result)
        assertEquals(0xFFFF0000.toInt(), result?.pixels?.get(2))
        assertEquals(0xFF000000.toInt(), result?.pixels?.get(3))
        data.putInt(footer + 36, 127)
        assertNull(CtrTexture.decode("red", data.array()))
    }

    @Test fun modelAcceptsRelativeIndicesAndRejectsReferencesOutsideTheMesh() {
        val points = "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\n"
        val model = WorkshopModel.read((points + "f -4 -3 -2 -1").reader())
        assertEquals(2, model?.faces?.size)
        assertEquals(ModelPoint(-0.5f, -0.5f, 0f), model?.vertices?.first())
        assertNull(WorkshopModel.read((points + "f 1 2 5").reader()))
    }
}
