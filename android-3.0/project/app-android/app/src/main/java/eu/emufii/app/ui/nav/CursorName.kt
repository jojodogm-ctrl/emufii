package eu.emufii.app.ui.nav

import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import eu.emufii.app.ui.GlassPane
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.labelPlate
import eu.emufii.app.ui.theme.ThemeRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The upright bar an icon stands in: its name goes beside the whole bar, where one under it would hide the next icon. */
val LocalNavNameBar = staticCompositionLocalOf<NavRingHost?> { null }

/**
 * What an icon without a word is called, on a plate pointing at it while the pad's cursor is on it. Never under a finger,
 * which has pressed by then.
 */
@Composable
internal fun CursorName(view: View, layer: NavLayerState?, wide: Boolean, modifier: Modifier) {
    val stop = visibleCursorTarget()?.takeIf { Nav.keyboard && it.name != null && it.drawnIn(view, layer, wide) }
    val item = stop?.owner?.cursorKey
    val animate = rememberAnimationsEnabled()
    val fade = remember { Animatable(0f) }
    var shown by remember { mutableStateOf<Named?>(null) }
    var name by remember { mutableStateOf("") }
    LaunchedEffect(stop, item, animate) {
        if (animate && fade.value > 0f) fade.animateTo(0f, tween(NAME_OUT_MS)) else fade.snapTo(0f)
        shown = stop?.let { Named(it, item) }
        if (stop == null) return@LaunchedEffect
        launch {
            if (animate) {
                delay(NAME_WAIT_MS)
                fade.animateTo(1f, tween(NAME_IN_MS))
            } else fade.snapTo(1f)
        }
        // Play turns to pause, and a rail that unfolds shows its own names.
        snapshotFlow { stop.name }.collect { name = it.orEmpty() }
    }
    val named = shown ?: return
    if (name.isEmpty() || named.stop.name == null) return
    NamePlate(named.stop, name, leaving = named.stop !== stop || named.item != item, modifier.graphicsLayer { alpha = fade.value })
}

private class Named(val stop: NavTarget, val item: Any?)

@Composable
private fun NamePlate(stop: NavTarget, name: String, leaving: Boolean, modifier: Modifier) {
    val beside = stop.nameBar != null
    var beak by remember { mutableStateOf(NameBeak(if (beside) NameSide.Left else NameSide.Top, 0f)) }
    val last = remember { arrayOfNulls<NameSpot>(1) }
    val ring = ThemeRegistry.active.cursor
    Layout(
        content = {
            // Too small to blur anything: it wears nearly all of its ink instead.
            GlassPane(null, NAME_INK) {
                Text(
                    name,
                    Modifier
                        .labelPlate(NamePill(beak))
                        .padding(horizontal = if (beside) NAME_SIDE + BEAK else NAME_SIDE, vertical = if (beside) NAME_RISE else NAME_RISE + BEAK)
                        .clearAndSetSemantics {},
                    fontSize = 12.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val margin = NAME_MARGIN.toPx()
        val plate = measurables.first().measure(Constraints(maxWidth = (constraints.maxWidth - 2 * margin.roundToInt()).coerceAtLeast(0)))
        layout(constraints.maxWidth, constraints.maxHeight) {
            Nav.moved.intValue
            val origin = coordinates?.positionInRoot()
            val icon = stop.ringRect()
            val spot = if (leaving || origin == null || icon == null) last[0] else {
                val band = stop.band(icon.size, ring.band, this@Layout) + NAME_GAP.toPx()
                val around = icon.inflate(band).translate(-origin)
                val bar = stop.nameBar?.coordinates?.windowRect()?.inflate(NAME_GAP.toPx())?.translate(-origin)
                nameSpot(around, bar, Size(plate.width.toFloat(), plate.height.toFloat()), Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), margin)
            }
            spot ?: return@layout
            last[0] = spot
            beak = spot.beak
            plate.place(spot.at.x.roundToInt(), spot.at.y.roundToInt())
        }
    }
}

internal enum class NameSide { Left, Top, Right, Bottom }

/** Which side of the plate points at the icon, and how far along that side. */
internal data class NameBeak(val side: NameSide, val along: Float)

internal data class NameSpot(val at: Offset, val beak: NameBeak)

/**
 * Where a [plate] stands in [room] to name the icon that lies in [around]: past its [bar] when it has one, on the side with
 * the room; else under it, or over it at the foot. Held [margin] inside, its beak still on the icon's middle.
 */
internal fun nameSpot(around: Rect, bar: Rect?, plate: Size, room: Size, margin: Float): NameSpot {
    fun held(at: Float, length: Float, most: Float) = at.coerceIn(margin, maxOf(margin, most - margin - length))
    if (bar != null) {
        val y = held(around.center.y - plate.height / 2f, plate.height, room.height)
        val right = maxOf(around.right, bar.right)
        val fits = right + plate.width <= room.width - margin
        val x = if (fits) right else minOf(around.left, bar.left) - plate.width
        return NameSpot(Offset(x, y), NameBeak(if (fits) NameSide.Left else NameSide.Right, around.center.y - y))
    }
    val x = held(around.center.x - plate.width / 2f, plate.width, room.width)
    val under = around.bottom + plate.height <= room.height - margin
    val y = if (under) around.bottom else around.top - plate.height
    return NameSpot(Offset(x, y), NameBeak(if (under) NameSide.Top else NameSide.Bottom, around.center.x - x))
}

/** A pill with its beak: the beak's depth is kept on the side facing it too, so the plate can turn round where it stands. */
private data class NamePill(val beak: NameBeak) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val depth = BEAK.toPx()
        val half = BEAK_HALF.toPx()
        val root = BEAK_ROOT.toPx()
        val upright = beak.side == NameSide.Left || beak.side == NameSide.Right
        val body = if (upright) Rect(depth, 0f, size.width - depth, size.height) else Rect(0f, depth, size.width, size.height - depth)
        val radius = body.size.minDimension / 2f
        val length = if (upright) body.height else body.width
        val along = beak.along.coerceIn(minOf(radius, length / 2f), maxOf(length - radius, length / 2f))
        fun point(at: Float, out: Float) = when (beak.side) {
            NameSide.Left -> Offset(body.left - out, body.top + at)
            NameSide.Right -> Offset(body.right + out, body.top + at)
            NameSide.Top -> Offset(body.left + at, body.top - out)
            NameSide.Bottom -> Offset(body.left + at, body.bottom + out)
        }
        val tip = point(along, depth)
        val from = point(along - half, -root)
        val to = point(along + half, -root)
        val point = Path().apply {
            moveTo(from.x, from.y)
            lerp(from, tip, BEAK_TURN).let { lineTo(it.x, it.y) }
            lerp(to, tip, BEAK_TURN).let { quadraticTo(tip.x, tip.y, it.x, it.y) }
            lineTo(to.x, to.y)
            close()
        }
        val pill = Path().apply { addRoundRect(RoundRect(body, CornerRadius(radius))) }
        Outline.Generic(Path.combine(PathOperation.Union, pill, point))
    }
}

private val NAME_SIDE = 11.dp
private val NAME_RISE = 5.dp
private val NAME_GAP = 3.dp
private val NAME_MARGIN = 6.dp
private val BEAK = 5.dp
private val BEAK_HALF = 7.dp
private val BEAK_ROOT = 2.dp
private const val BEAK_TURN = 0.74f
private const val NAME_INK = 0.96f
private const val NAME_WAIT_MS = 90L
private const val NAME_IN_MS = 130
private const val NAME_OUT_MS = 60
