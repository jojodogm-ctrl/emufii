package eu.emufii.app.ui.sky

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.emufii.app.ui.GlassPane
import kotlin.math.abs

enum class WidthClass { Compact, Medium, Expanded }

enum class NavStyle { Bottom, RailFolded, RailOpen }

@Immutable
data class SkyLayout(
    val width: Dp,
    val height: Dp,
    val widthClass: WidthClass,
    val heightCompact: Boolean,
    val nav: NavStyle,
    /** 1 up to 1.25 on very large windows, for type and art that should grow with the screen. */
    val scale: Float,
    /** Side margin of a page's content. */
    val gutter: Dp,
) {
    val isCompact: Boolean get() = widthClass == WidthClass.Compact
    val isExpanded: Boolean get() = widthClass == WidthClass.Expanded
    val isLandscape: Boolean get() = width > height
    val hasRail: Boolean get() = nav != NavStyle.Bottom

    fun scaled(value: Dp): Dp = value * scale

    companion object {
        val Default = skyLayoutFor(411.dp, 891.dp)
    }
}

/** Pure, so the breakpoints are pinned by `SkyLayoutTest`. */
fun skyLayoutFor(width: Dp, height: Dp): SkyLayout {
    val widthClass = when {
        width < COMPACT_BELOW -> WidthClass.Compact
        width < EXPANDED_FROM -> WidthClass.Medium
        else -> WidthClass.Expanded
    }
    val heightCompact = height < SHORT_BELOW
    val nav = when {
        widthClass == WidthClass.Compact && !heightCompact -> NavStyle.Bottom
        width >= RAIL_OPEN_FROM && !heightCompact -> NavStyle.RailOpen
        else -> NavStyle.RailFolded
    }
    val scale = minOf(width / BASE_WIDTH, height / BASE_HEIGHT).coerceIn(1f, MAX_SCALE)
    val gutter = when (widthClass) {
        WidthClass.Compact -> 16.dp
        WidthClass.Medium -> 24.dp
        WidthClass.Expanded -> 32.dp
    }
    return SkyLayout(width, height, widthClass, heightCompact, nav, scale, gutter)
}

val LocalSkyLayout = compositionLocalOf { SkyLayout.Default }

/**
 * A theme that lays the rail flat gets the layout of a window with the bottom bar, the one every page already
 * knows. With the panel on, the rail stays: its open form and the panel's faces are built round it.
 */
fun SkyLayout.themed(dual: Boolean): SkyLayout =
    if (!dual && hasRail && eu.emufii.app.ui.theme.ThemeRegistry.active.layout.railRow) copy(nav = NavStyle.Bottom) else this

/**
 * What one window dp is worth on the design canvas: the Thor's main screen, or a 411 dp wide phone held upright. Every
 * 16:9 window lands on its canvas exactly, whatever its density; another aspect keeps one side of the canvas and gains
 * room along the other, so no page is ever laid out smaller than the screen it was drawn for.
 */
fun canvasScale(width: Dp, height: Dp): Float {
    if (width <= 0.dp || height <= 0.dp) return 1f
    val upright = width < height * PORTRAIT_BELOW
    val fit = if (upright) minOf(width / UPRIGHT_WIDTH, height / UPRIGHT_HEIGHT) else minOf(width / CANVAS_WIDTH, height / CANVAS_HEIGHT)
    return if (abs(fit - 1f) < 0.01f) 1f else fit.coerceAtMost(MAX_CANVAS_SCALE)
}

/** Measured from the window itself, so split screen, freeform windows and a fold all reflow live. */
@Composable
fun ProvideSkyLayout(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val window = LocalDensity.current
        // The scope's maxWidth keeps the density it was measured with: after a live density change it was stale.
        val width = with(window) { constraints.maxWidth.toDp() }
        val height = with(window) { constraints.maxHeight.toDp() }
        val fit = canvasScale(width, height)
        val density = remember(window, fit) { Density(window.density * fit, window.fontScale) }
        val layout = remember(width, height, fit) { skyLayoutFor(width / fit, height / fit) }
        CompositionLocalProvider(LocalDensity provides density, LocalSkyLayout provides layout, content = content)
    }
}

/**
 * Compose's Dialog lays its content out at the window's own density and rebuilds itself, state lost, whenever
 * LocalDensity changes (any resize that moves the canvas scale): hosted under the window's density, the canvas is
 * provided again inside. A Popup resets LocalDensity the same way: give it back inside its content.
 */
@Composable
fun CanvasDialog(onDismissRequest: () -> Unit, properties: DialogProperties = DialogProperties(), content: @Composable () -> Unit) {
    val canvas = LocalDensity.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val host = remember(configuration.densityDpi, configuration.fontScale) { Density(context) }
    CompositionLocalProvider(LocalDensity provides host) {
        // A window of its own: no pane of the window under it reaches its plates.
        Dialog(onDismissRequest, properties) { CompositionLocalProvider(LocalDensity provides canvas) { GlassPane(null, content = content) } }
    }
}

private val COMPACT_BELOW = 600.dp
private val EXPANDED_FROM = 840.dp
private val SHORT_BELOW = 480.dp
private val RAIL_OPEN_FROM = 1100.dp
private val BASE_WIDTH = 1280.dp
private val BASE_HEIGHT = 800.dp
private const val MAX_SCALE = 1.25f
private val CANVAS_WIDTH = 832.5.dp
private val CANVAS_HEIGHT = 468.3.dp
private val UPRIGHT_WIDTH = 411.dp
private val UPRIGHT_HEIGHT = 731.dp
private const val MAX_CANVAS_SCALE = 2f
private const val PORTRAIT_BELOW = 0.75f
