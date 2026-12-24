package eu.emufii.app.gameart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WavePreviewTest {
    private val clip = waveFile(ByteArray(12 + 800).apply {
        this[0] = 1
        this[2] = 0x40
        this[3] = 0x1f
        this[6] = 200.toByte()
        this[413] = -128
    })!!

    @Test fun peakStaysInItsTimeSlot() {
        val preview = wavePreview(clip)!!
        assertEquals(50, preview.durationMs)
        assertEquals(1f, preview.peaks[32], 0f)
        assertEquals(1f, preview.peaks.sum(), 0f)
    }

    @Test fun incompleteAndUnsupportedClipsHaveNoPreview() {
        assertNull(wavePreview(clip.copyOf(clip.size - 1)))
        assertNull(wavePreview(clip.clone().apply { this[20] = 3 }))
    }
}
