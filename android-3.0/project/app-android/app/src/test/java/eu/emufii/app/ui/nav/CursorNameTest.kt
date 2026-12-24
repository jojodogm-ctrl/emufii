package eu.emufii.app.ui.nav

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CursorNameTest {
    private val room = Size(1000f, 600f)
    private val plate = Size(120f, 40f)
    private val margin = 10f

    private fun spot(around: Rect, bar: Rect? = null) = nameSpot(around, bar, plate, room, margin)

    @Test
    fun `a name stands under its icon, its beak on the icon's middle`() {
        val spot = spot(Rect(400f, 100f, 460f, 160f))
        assertEquals(Offset(370f, 160f), spot.at)
        assertEquals(NameBeak(NameSide.Top, 60f), spot.beak)
    }

    @Test
    fun `at the screen's foot it goes over the icon`() {
        val spot = spot(Rect(400f, 530f, 460f, 590f))
        assertEquals(490f, spot.at.y)
        assertEquals(NameSide.Bottom, spot.beak.side)
    }

    @Test
    fun `against an edge the plate stays inside and the beak stays on the icon`() {
        val icon = Rect(940f, 100f, 1000f, 160f)
        val spot = spot(icon)
        assertEquals(room.width - margin - plate.width, spot.at.x)
        assertEquals(icon.center.x, spot.at.x + spot.beak.along)
    }

    @Test
    fun `in an upright bar it stands past the whole bar`() {
        val spot = spot(Rect(20f, 200f, 70f, 250f), bar = Rect(0f, 0f, 90f, 600f))
        assertEquals(Offset(90f, 205f), spot.at)
        assertEquals(NameBeak(NameSide.Left, 20f), spot.beak)
    }

    @Test
    fun `a bar against the right edge has its names on its left`() {
        val spot = spot(Rect(930f, 200f, 980f, 250f), bar = Rect(910f, 0f, 1000f, 600f))
        assertEquals(910f - plate.width, spot.at.x)
        assertEquals(NameSide.Right, spot.beak.side)
    }

    @Test
    fun `the first icon of a bar keeps its name on the screen`() {
        val icon = Rect(20f, 0f, 70f, 30f)
        val spot = spot(icon, bar = Rect(0f, 0f, 90f, 600f))
        assertEquals(margin, spot.at.y)
        assertTrue(spot.beak.along < plate.height / 2f)
        assertEquals(icon.center.y, spot.at.y + spot.beak.along)
    }
}
