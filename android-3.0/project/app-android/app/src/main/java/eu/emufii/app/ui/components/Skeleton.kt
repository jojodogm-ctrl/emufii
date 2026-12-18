package eu.emufii.app.ui.components

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.halfRateFrame
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * One light for a group of placeholders. Every block reads the same clock and places the band in window space against
 * [skeletonStage]'s rectangle, so the sheen crosses the whole group as one light instead of one per block.
 */
@Stable
class SkeletonSheen internal constructor(internal val moving: Boolean) {
    internal val millis = mutableLongStateOf(0L)
    internal val users = mutableIntStateOf(0)
    internal var stage: Rect? = null
}

/**
 * The clock steps on the shared 30 Hz grid, the one the Ken Burns and the cursor's glow already draw on, and only while
 * a block is attached. The 12 fps slow clock moved the band 80 dp per step on the card's width: it read as a flicker.
 */
@Composable
fun rememberSkeletonSheen(): SkeletonSheen {
    val moving = rememberAnimationsEnabled()
    val sheen = remember(moving) { SkeletonSheen(moving) }
    if (moving) {
        LaunchedEffect(sheen) {
            snapshotFlow { sheen.users.intValue > 0 }.collectLatest { shown ->
                if (!shown) return@collectLatest
                var frame = 0L
                var origin = 0L
                while (true) {
                    frame = halfRateFrame(frame)
                    if (origin == 0L) origin = frame
                    sheen.millis.longValue = (frame - origin) / 1_000_000
                }
            }
        }
    }
    return sheen
}

/** The rectangle the light crosses: the list, the grid, the stage. Without one each block is its own. */
fun Modifier.skeletonStage(sheen: SkeletonSheen): Modifier = onGloballyPositioned { sheen.stage = it.boundsInWindow() }

/**
 * A placeholder block in [shape]. [bar] draws a band that tall centred in the element, for a line box sized by a
 * transparent text of the real style; [ring] draws an annulus that wide, for a progress ring.
 */
@Composable
fun Modifier.skeleton(sheen: SkeletonSheen, shape: Shape = CircleShape, bar: Dp = Dp.Unspecified, ring: Dp = Dp.Unspecified): Modifier {
    val ink = MaterialTheme.colorScheme.onSurface
    val dark = LocalEmufiiDarkTheme.current
    val oled = dark && LocalEmufiiOledTheme.current
    val base = ink.copy(alpha = if (oled) 0.1f else if (dark) 0.085f else 0.075f)
    val glint = if (dark) ink.copy(alpha = if (oled) 0.075f else 0.065f) else Color.White.copy(alpha = 0.62f)
    return this.then(SkeletonElement(sheen, shape, base, glint, bar, ring))
}

private data class SkeletonElement(
    val sheen: SkeletonSheen,
    val shape: Shape,
    val base: Color,
    val glint: Color,
    val bar: Dp,
    val ring: Dp,
) : ModifierNodeElement<SkeletonNode>() {
    override fun create() = SkeletonNode(sheen, shape, base, glint, bar, ring)

    override fun update(node: SkeletonNode) {
        if (node.sheen !== sheen && node.isAttached) {
            node.sheen.users.intValue--
            sheen.users.intValue++
        }
        node.sheen = sheen
        if (node.shape != shape || node.bar != bar || node.ring != ring) node.outline = null
        node.shape = shape
        node.base = base
        node.glint = glint
        node.bar = bar
        node.ring = ring
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "skeleton"
    }
}

private class SkeletonNode(
    var sheen: SkeletonSheen,
    var shape: Shape,
    var base: Color,
    var glint: Color,
    var bar: Dp,
    var ring: Dp,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    var outline: Outline? = null
    private var outlineSize = Size.Unspecified
    private var origin = Offset.Zero

    override fun onAttach() {
        sheen.users.intValue++
    }

    override fun onDetach() {
        sheen.users.intValue--
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val at = coordinates.positionInWindow()
        if (at != origin) {
            origin = at
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val blockTop = if (bar.isSpecified()) (size.height - bar.toPx().coerceAtMost(size.height)) / 2f else 0f
        val block = if (bar.isSpecified()) Size(size.width, bar.toPx().coerceAtMost(size.height)) else size
        if (outline == null || outlineSize != block) {
            outline = shape.createOutline(block, layoutDirection, this)
            outlineSize = block
        }
        val shapeOutline = outline!!
        translate(top = blockTop) {
            if (ring.isSpecified()) {
                val w = ring.toPx()
                val stroke = Stroke(w)
                val radius = (size.minDimension - w) / 2f
                drawCircle(base, radius, style = stroke)
                glintBrush(blockTop)?.let { drawCircle(it, radius, style = stroke) }
            } else {
                drawOutline(shapeOutline, base)
                glintBrush(blockTop)?.let { drawOutline(shapeOutline, it) }
            }
        }
        drawContent()
    }

    private fun DrawScope.glintBrush(blockTop: Float): Brush? {
        if (!sheen.moving) return null
        // Read in draw: a tick redraws the blocks and recomposes nothing.
        val at = sheen.millis.longValue % PERIOD_MS
        if (at >= SWEEP_MS) return null
        val stage = sheen.stage ?: Rect(origin, size)
        val band = max(stage.width * BAND_SHARE, BAND_MIN.toPx())
        val t = at.toFloat() / SWEEP_MS
        val eased = (1f - cos(PI.toFloat() * t)) / 2f
        val cx = stage.left - band + eased * (stage.width + 2f * band) - origin.x
        val cy = stage.center.y - origin.y - blockTop
        val dx = cos(TILT) * band / 2f
        val dy = sin(TILT) * band / 2f
        val reach = band + size.height * 0.4f
        if (cx + reach < 0f || cx - reach > size.width) return null
        return Brush.linearGradient(
            0f to Color.Transparent,
            0.3f to glint.copy(alpha = glint.alpha * 0.35f),
            0.5f to glint,
            0.7f to glint.copy(alpha = glint.alpha * 0.35f),
            1f to Color.Transparent,
            start = Offset(cx - dx, cy - dy),
            end = Offset(cx + dx, cy + dy),
        )
    }
}

private fun Dp.isSpecified(): Boolean = this != Dp.Unspecified

private const val PERIOD_MS = 1_500L
private const val SWEEP_MS = 1_100L
private const val BAND_SHARE = 0.5f
private val BAND_MIN = 140.dp

private const val TILT = (20.0 * PI / 180.0).toFloat()
