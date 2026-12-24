package eu.emufii.app.ui.screens.settings

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BadgePointTest {
    private val stage = Rect(120f, 60f, 920f, 460f)

    @Test fun droppingOutsideNeverClampsToAnEdge() {
        assertNull(stage.badgePoint(Offset(119f, 80f), 0.1f, true))
        assertNull(stage.badgePoint(Offset(120f, 460f), 0.1f, false))
        assertNull(Rect.Zero.badgePoint(Offset.Zero, 0.1f, false))
    }

    @Test fun placementUsesLocalCoordinatesAndSquareGridCells() {
        assertEquals(Offset(0.25f, 0.5f), stage.badgePoint(Offset(320f, 260f), 0.1f, false))
        assertEquals(Offset(0.25f, 0.5f), stage.badgePoint(Offset(334f, 255f), 0.1f, true))
    }
}
