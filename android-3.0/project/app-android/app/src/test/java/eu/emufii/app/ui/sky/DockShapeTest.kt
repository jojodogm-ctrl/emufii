package eu.emufii.app.ui.sky

import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class DockShapeTest {
    private fun DockShape.at(direction: LayoutDirection = LayoutDirection.Ltr): RoundRect =
        plate(Size(200f, 100f), direction, Density(2f))

    private fun RoundRect.corners() = listOf(topLeftCornerRadius, topRightCornerRadius, bottomRightCornerRadius, bottomLeftCornerRadius).map { it.x }

    @Test fun aRailRunsPastTheThreeSidesItIsHeldAgainst() {
        val rail = DockShape(12.dp, start = true, top = true, bottom = true).at()
        assertEquals(listOf(0f, 0f, 0f, 0f), rail.corners())
        assertEquals(-8f, rail.left)
        assertEquals(-8f, rail.top)
        assertEquals(200f, rail.right)
        assertEquals(108f, rail.bottom)
    }

    @Test fun aCornerBlockRoundsTheOneCornerInsideTheScreen() {
        val status = DockShape(12.dp, top = true, end = true)
        assertEquals(listOf(0f, 0f, 0f, 24f), status.at().corners())
        assertEquals(listOf(0f, 0f, 24f, 0f), status.at(LayoutDirection.Rtl).corners())
        assertEquals(-8f, status.at(LayoutDirection.Rtl).left)
    }

    @Test fun aFreePlateIsRoundAllOverAndNeverPastItsHalf() {
        assertEquals(listOf(24f, 24f, 24f, 24f), DockShape(12.dp).at().corners())
        assertEquals(listOf(50f, 50f, 50f, 50f), DockShape(80.dp).at().corners())
    }
}
