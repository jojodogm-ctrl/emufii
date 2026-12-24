package eu.emufii.app.gameart

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NitroTexturesTest {
    @Test fun directColorAndAlphaFromAStandaloneTexture() {
        val images = read(texture(format = 7))
        val (name, image) = images.single()
        assertEquals("texture", name)
        assertEquals(8, image.width)
        assertEquals(8, image.height)
        assertEquals(0xFFFF0000.toInt(), image.pixels[0])
        assertEquals(0, image.pixels[1])
    }

    @Test fun indexedTextureWithTransparentZeroFromAModel() {
        val image = read(texture(format = 2, model = true)).single().second
        assertEquals(0, image.pixels[0])
        assertEquals(0xFF00FF00.toInt(), image.pixels[1])
    }

    @Test fun compressedTextureUsesFourByFourBlocksAndInterpolates() {
        val image = read(texture(format = 5)).single().second
        assertEquals(0xFFFF0000.toInt(), image.pixels[0])
        assertEquals(0xFF00FF00.toInt(), image.pixels[1])
        assertEquals(0xFF7B7B00.toInt(), image.pixels[2])
        assertEquals(0, image.pixels[3])
        assertEquals(0xFFFF0000.toInt(), image.pixels[8])
    }

    @Test fun rejectsTruncatedTextureBlocks() {
        val data = texture(format = 7)
        assertTrue(read(data.copyOf(data.size - 1)).isEmpty())
    }

    private fun read(data: ByteArray): List<Pair<String, Raster>> = buildList {
        NitroTextures.read(data, { true }) { name, raster -> add(name to raster) }
    }

    private fun texture(format: Int, model: Boolean = false): ByteArray {
        val tex = 24
        val dict = 0x3C
        val paletteDict = 0x68
        val pixels = 0x94
        val index = pixels + 128
        val colors = index + 8
        val length = colors + 8
        val data = ByteBuffer.allocate(tex + length).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(at: Int, value: String) {
            data.position(at)
            data.put(value.toByteArray(Charsets.US_ASCII))
        }
        fun short(at: Int, value: Int) { data.putShort(at, value.toShort()) }
        fun dictionary(at: Int, stride: Int, name: String) {
            data.put(at + 1, 1)
            short(at + 2, 36 + stride)
            short(at + 16, stride)
            short(at + 18, 4 + stride)
            tag(at + 20 + stride, name)
        }
        tag(0, if (model) "BMD0" else "BTX0")
        short(12, 16)
        short(14, if (model) 2 else 1)
        data.putInt(if (model) 20 else 16, tex)
        tag(tex, "TEX0")
        data.putInt(tex + 4, length)
        short(tex + 0x0C, 16)
        short(tex + 0x0E, dict)
        data.putInt(tex + 0x14, pixels)
        short(tex + 0x1C, 2)
        data.putInt(tex + 0x24, pixels)
        data.putInt(tex + 0x28, index)
        short(tex + 0x30, 1)
        short(tex + 0x34, paletteDict)
        data.putInt(tex + 0x38, colors)
        dictionary(tex + dict, 8, "texture")
        data.putInt(tex + dict + 20, (format shl 26) or (1 shl 29))
        dictionary(tex + paletteDict, 4, "texture_pl")
        short(tex + colors, 31)
        short(tex + colors + 2, 31 shl 5)
        when (format) {
            2 -> data.put(tex + pixels, 4)
            5 -> {
                data.put(tex + pixels, 0xE4.toByte())
                short(tex + index, 1 shl 14)
            }
            7 -> short(tex + pixels, 0x801F)
        }
        return data.array()
    }
}
