package eu.emufii.app.ui.sky

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.theme.ThemeRegistry

/**
 * A plate held against the sides of the screen named here. It runs past them, so its edge is drawn along its free
 * sides alone, and only a corner between two of these is rounded.
 */
internal data class DockShape(
    val corner: Dp,
    val start: Boolean = false,
    val top: Boolean = false,
    val end: Boolean = false,
    val bottom: Boolean = false,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(plate(size, layoutDirection, density))

    fun plate(size: Size, layoutDirection: LayoutDirection, density: Density): RoundRect {
        val out = with(density) { BLEED.toPx() }
        val r = with(density) { corner.toPx() }.coerceAtMost(size.minDimension / 2f)
        val ltr = layoutDirection == LayoutDirection.Ltr
        val left = if (ltr) start else end
        val right = if (ltr) end else start
        fun round(a: Boolean, b: Boolean) = if (a || b) CornerRadius.Zero else CornerRadius(r)
        return RoundRect(
            left = if (left) -out else 0f,
            top = if (top) -out else 0f,
            right = size.width + if (right) out else 0f,
            bottom = size.height + if (bottom) out else 0f,
            topLeftCornerRadius = round(top, left),
            topRightCornerRadius = round(top, right),
            bottomRightCornerRadius = round(bottom, right),
            bottomLeftCornerRadius = round(bottom, left),
        )
    }
}

/** Whether block [id] stands where Emufii puts it, against the screen's edge: one a theme has moved is a plate of its own. */
internal fun docked(id: String): Boolean = ThemeRegistry.active.layout.blocks[id] == null

private val BLEED = 4.dp
