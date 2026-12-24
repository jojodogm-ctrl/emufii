package eu.emufii.app.gameart

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkshopFormatsTest {
    @Test fun animationKeepsRepeatedCellsAndTheirDurations() {
        val file = ByteBuffer.allocate(92).order(ByteOrder.LITTLE_ENDIAN)
        file.put("RNAN".toByteArray()).position(12)
        file.putShort(16).putShort(1).put("KNBA".toByteArray()).putInt(76)
        file.putShort(1).putShort(3).putInt(24).putInt(40).putInt(64)
        file.position(48)
        file.putShort(3).putShort(0).putInt(0x10000).putInt(2).putInt(0)
        file.putInt(0).putShort(4).putShort(0)
        file.putInt(2).putShort(11).putShort(0)
        file.putInt(0).putShort(6).putShort(0)
        file.putShort(7).putShort(3)
        assertEquals(listOf(CellStep(7, 4), CellStep(3, 11), CellStep(7, 6)), cellTracks(file.array()).single())
        file.putInt(72, -1)
        assertTrue(cellTracks(file.array()).single().isEmpty())
    }

    @Test fun waveLengthAndAdpcmIndexAreCheckedBeforeDecode() {
        val sample = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
        sample.put(2).put(0).putShort(16000).putShort(0).putShort(1).putInt(1)
        sample.putShort(123).putShort(0).putInt(0)
        val pcm = ByteBuffer.wrap(requireNotNull(waveFile(sample.array()))).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(16000, pcm.getInt(24))
        assertEquals(18, pcm.getInt(40))
        assertEquals(123, pcm.getShort(44).toInt())
        assertNull(waveFile(sample.array().copyOf(19)))
        sample.put(14, 89)
        assertNull(waveFile(sample.array()))
    }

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
