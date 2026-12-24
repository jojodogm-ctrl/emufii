package eu.emufii.app.ui.sky

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePictureTest {
    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    private fun Int.level() = this and 0xFF

    @Test fun aPlainPictureStaysAsItIs() {
        val pixels = IntArray(24 * 12) { 0xFF336699.toInt() }
        soften(pixels, 24, 12, 3)
        assertArrayEquals(IntArray(24 * 12) { 0xFF336699.toInt() }, pixels)
    }

    @Test fun anEdgeSpreadsBothWaysAndTheBordersHold() {
        val width = 40
        val pixels = IntArray(width * 6) { if (it % width < 20) grey(0) else grey(200) }
        soften(pixels, width, 6, 3)
        val row = pixels.copyOfRange(width * 2, width * 3).map { it.level() }
        assertEquals(0, row.first())
        assertEquals(200, row.last())
        assertEquals(row.sorted(), row)
        assertTrue(row[19] in 60..100 && row[20] in 100..140)
        assertTrue(pixels.all { it ushr 24 == 0xFF })
    }

    @Test fun aNarrowPictureIsSoftenedWithoutLeavingIt() {
        val pixels = intArrayOf(grey(0), grey(90), grey(180), grey(90))
        soften(pixels, 2, 2, 5)
        assertTrue(pixels.all { it.level() in 60..120 })
    }

    @Test fun aPictureIsAsLightAsTheEyeFindsIt() {
        assertEquals(0f, lightOf(IntArray(4) { grey(0) }), 0.001f)
        assertEquals(1f, lightOf(IntArray(4) { grey(255) }), 0.001f)
        assertEquals(0.5f, lightOf(intArrayOf(grey(0), grey(255))), 0.001f)
        assertTrue(lightOf(intArrayOf(0xFF00FF00.toInt())) > lightOf(intArrayOf(0xFF0000FF.toInt())))
        assertEquals(0f, lightOf(IntArray(0)), 0f)
    }

    @Test fun aPictureTheThemeCannotReadOverIsEvenedOut() {
        // By day the wash brings a dark one up to the same light, and leaves a bright one alone.
        for (light in listOf(0f, 0.2f, 0.5f)) assertEquals(0.62f, light + (1f - light) * evening(light, night = false), 0.001f)
        assertEquals(0f, evening(0.62f, night = false), 0f)
        assertEquals(0f, evening(1f, night = false), 0f)
        // By night a bright one is brought down, a dark one left as it is.
        for (light in listOf(1f, 0.8f)) assertEquals(0.6f, light * (1f - evening(light, night = true)), 0.001f)
        assertEquals(0f, evening(0.3f, night = true), 0f)
        assertEquals(0f, evening(0f, night = true), 0f)
    }
}
