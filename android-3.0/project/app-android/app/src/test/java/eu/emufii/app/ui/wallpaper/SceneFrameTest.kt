package eu.emufii.app.ui.wallpaper

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import eu.emufii.app.theme.ThemeArtLayer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneFrameTest {
    private val layer = ThemeArtLayer("Bell", "winter", x = 0.25f, y = 0.5f, scale = 0.2f)

    @Test fun soundZoneUsesTheSurfaceOriginAndItsShortSide() {
        val frame = SceneFrame().apply {
            start = Offset(100f, 60f)
            size = IntSize(800, 400)
        }
        assertTrue(frame.contains(layer, Offset(300f, 260f)))
        assertTrue(frame.contains(layer, Offset(340f, 260f)))
        assertFalse(frame.contains(layer, Offset(341f, 260f)))
        assertFalse(frame.contains(layer, Offset(330f, 290f)))
    }

    @Test fun anUnmeasuredZoneIsSilent() {
        assertFalse(SceneFrame().contains(layer, Offset.Zero))
    }
}
