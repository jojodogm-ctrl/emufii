package eu.emufii.app.ui.sky

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.LocalGlassPane
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.PopupClock
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostOver
import eu.emufii.app.ui.grownPlate
import eu.emufii.app.ui.rimBrush
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.sky.friends.PLATE_WIDTH
import eu.emufii.app.ui.sky.friends.touchOnly
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.themeColor
import eu.emufii.app.ui.theme.themeSurfacePaint

/** The room left to a popup grown out of the rail: beside it and within its margins, or clear of the bottom bar. */
@Composable
internal fun railPopupInsets(railShown: Boolean): PaddingValues {
    val layout = LocalSkyLayout.current
    val safe = safePadding()
    val dir = LocalLayoutDirection.current
    val density = LocalDensity.current
    val rail = railShown && layout.hasRail
    val start = if (rail) safe.calculateStartPadding(dir) + railFootprint(NavStyle.RailFolded)
    else safe.calculateStartPadding(dir) + 10.dp
    // Beside the rail, the plates keep its margins: the rail is centred between the window's insets, and a top held
    // at 14 dp against a foot over the navigation bar left the popup higher than the rail it grows out of.
    val margin = railMargin()
    val top = if (rail) margin else safe.calculateTopPadding() + 14.dp
    val bottom = if (rail) margin else safe.calculateBottomPadding() + if (railShown && !layout.hasRail) barFootprint(density) else 14.dp
    val end = safe.calculateEndPadding(dir) + if (rail) RAIL_GAP else 12.dp
    return PaddingValues(start = start, top = top, bottom = bottom, end = end)
}

@Composable
internal fun RailPopupScrim(k: () -> Float, onTap: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = (k() * VEIL_PACE).coerceIn(0f, 1f); compositingStrategy = CompositingStrategy.ModulateAlpha }
            .background(RailScrim)
            .then(touchOnly(onTap))
    )
}

/** The popup's first plate, full height beside the rail, grown out of [anchor] on [k]: [grownPlate]. */
@Composable
internal fun RailPlate(
    k: PopupClock,
    anchor: () -> Rect?,
    ghost: () -> Boolean = { false },
    intoRound: Boolean = false,
    contentInset: Dp = RAIL_PLATE_INSET,
    satin: Boolean = false,
    width: Dp = PLATE_WIDTH,
    content: @Composable BoxScope.() -> Unit,
) {
    val ghosted = { k.gone && ghost() }
    Box(
        Modifier
            .width(width)
            .fillMaxHeight()
            .graphicsLayer {
                if (!ghosted()) return@graphicsLayer
                alpha = railGhost()
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .grownRailPlate(k, anchor, ghosted, intoRound, satin)
            .padding(start = contentInset, end = contentInset, top = contentInset, bottom = 10.dp),
    ) { OnGlass { content() } }
}

@Composable
internal fun Modifier.grownRailPlate(
    clock: PopupClock,
    anchor: () -> Rect?,
    ghosted: () -> Boolean,
    intoRound: Boolean = false,
    satin: Boolean = false,
): Modifier {
    val pane = LocalGlassPane.current
    val frost = if (satin) frostOver(pane, if (pane == null) 0.85f else 0.74f) else frost()
    val opacity = frost?.face ?: 1f
    val fill = plateInk().copy(alpha = opacity)
    val rim = rimBrush(frost)
    val surface = themeSurfacePaint(if (satin) SurfaceNames.RAIL else SurfaceNames.CARD)
    return grownPlate(clock, anchor, RAIL_CORNER, fill, ghosted,
        elevation = if (satin) 0.dp else 22.dp, intoRound = intoRound, frost = frost, spill = !satin) { r ->
        surface?.draw(this, alpha = opacity)
        drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.035f), 1f to Color.Transparent, startY = r.top, endY = r.top + 40.dp.toPx()))
        if (rim != null) drawRoundRect(rim, Offset(r.left, r.top), Size(r.width, r.height), r.topLeftCornerRadius, style = Stroke(2.dp.toPx()))
    }
}

/**
 * Measured and drawn once, so a lazy list composes its rows and their display lists are recorded, but placed far off
 * the screen while not [shown]: nothing seen, nothing touched, and showing it records nothing again.
 */
internal fun Modifier.placedWhen(shown: () -> Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(if (shown()) 0 else OFF_SCREEN_PX, 0) }
}

/** `.floating-panel-backdrop.dim`: rgba(8, 6, 14, 0.35). */
private val RailScrim: Color get() = themeColor("sky.rail-popup.scrim", 0x59080610)
private val RAIL_CORNER = 15.dp
internal val RAIL_PLATE_INSET = 12.dp
internal val RailPlateShape = RoundedCornerShape(RAIL_CORNER)
private const val VEIL_PACE = 1.3f
internal const val RAIL_GHOST = 0.03f

/**
 * Whole under the splash, which covers it: Skia compiles another program for a faint quad than for an opaque one, and
 * drawn at [RAIL_GHOST] the profile card still compiled 19 shaders, 149 ms, on its first opening after an install.
 */
internal fun railGhost(): Float = if (eu.emufii.app.ui.nav.Nav.veiled) (if (PopupGhosts.fading) 0.5f else 1f) else RAIL_GHOST

/** Popups drawing their ghost: the home under the splash is drawn whole meanwhile, at alpha 0 HWUI skips it all. */
object PopupGhosts {
    var drawing by mutableIntStateOf(0)

    /** Half the ghost's frames at half alpha: an opening's fading draws compile programs of their own. */
    var fading by androidx.compose.runtime.mutableStateOf(false)
}
private const val OFF_SCREEN_PX = 100_000
