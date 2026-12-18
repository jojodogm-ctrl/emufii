package eu.emufii.app.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.nav.Nav
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where a theme puts one block of a page: moved by ([dx], [dy]) dp from where Emufii lays it, drawn at [scale], or
 * [hidden] when the block allows it. The app keeps a moved block on its screen whatever the theme asks.
 */
data class BlockPlacement(val dx: Float = 0f, val dy: Float = 0f, val scale: Float = 1f, val hidden: Boolean = false)

/** The corner a theme stacks the notifications in. */
enum class NoticeCorner(val top: Boolean, val start: Boolean) {
    TopEnd(true, false), TopStart(true, true), BottomEnd(false, false), BottomStart(false, true)
}

/**
 * Where the notifications stand and the edge they come in from. No [corner]: Emufii picks one clear of the cursor, as
 * without a theme. [vertical] brings a plate in through the top or bottom edge of its corner instead of the side.
 */
data class NoticePlacement(val corner: NoticeCorner? = null, val vertical: Boolean = false)

/**
 * A theme's placements by block id (`assets/theme/layout-blocks.json`), the rail laid flat as the bottom bar when
 * [railRow], and where the notifications go. The default spec holds none.
 */
data class LayoutSpec(
    val blocks: Map<String, BlockPlacement> = emptyMap(),
    val railRow: Boolean = false,
    val notices: NoticePlacement = NoticePlacement(),
) {
    val isEmpty: Boolean get() = blocks.isEmpty() && !railRow && notices == NoticePlacement()
}

/** The blocks a theme may place. `LayoutBlocksTest` holds `assets/theme/layout-blocks.json` to this list. */
object LayoutBlocks {
    class Block(val id: String, val hideable: Boolean)

    const val MOVE_MAX = 2000f
    const val SCALE_MIN = 0.6f
    const val SCALE_MAX = 1.6f
    const val RAIL = "shell.rail"
    /** Not a block: it has no place of its own to move from, only a corner and a way in. */
    const val NOTICES = "shell.notices"

    val all: List<Block> = listOf(
        Block("shell.rail", hideable = false),
        Block("shell.status", hideable = true),
        Block("home.logo", hideable = true),
        Block("home.info", hideable = true),
        Block("home.strip", hideable = false),
        Block("home.options", hideable = false),
        Block("home.apps", hideable = false),
        Block("home.shelf", hideable = false),
        Block("sessions.title", hideable = true),
        Block("sessions.search", hideable = false),
        Block("sessions.refresh", hideable = false),
        Block("sessions.tickets", hideable = false),
        Block("sessions.code", hideable = false),
        Block("sessions.hints", hideable = true),
    )

    private val byId = all.associateBy { it.id }

    fun known(id: String): Boolean = id in byId

    fun hideable(id: String): Boolean = byId[id]?.hideable == true
}

object BlockClamp {
    /**
     * The move applied on one axis to a block lying from [start] over [size], drawn at [scale] about its centre, asked
     * to go [move] further, in a window from [lo] to [hi]. The room is the window plus what Emufii's own place already
     * takes outside it: a block sliding in with its page is not pulled back. Too large for that room, it is centred in it.
     */
    fun shift(start: Float, size: Float, lo: Float, hi: Float, move: Float, scale: Float): Float {
        val from = min(lo, start)
        val to = max(hi, start + size)
        val half = size * scale / 2f
        val centre = start + size / 2f
        val placed = if (half * 2f >= to - from) (from + to) / 2f else (centre + move).coerceIn(from + half, to - half)
        return placed - centre
    }

    /** [block] in the window's own coordinates, [dx] and [dy] in the same unit. */
    fun translation(block: Rect, window: Size, dx: Float, dy: Float, scale: Float): Offset = Offset(
        shift(block.left, block.width, 0f, window.width, dx, scale),
        shift(block.top, block.height, 0f, window.height, dy, scale),
    )
}

/**
 * Places the element where the active theme puts block [id]. First in the chain, before `navTarget` and anything that
 * reads the element's coordinates: those then see the block where it is drawn. Hidden, the element is measured and
 * keeps its room but is not placed: a stop inside that was placed before keeps its last rectangle, so a hideable
 * block must hold none.
 */
fun Modifier.themeBlock(id: String): Modifier {
    val placement = ThemeRegistry.active.layout.blocks[id] ?: return this
    val kept = if (placement.hidden && !LayoutBlocks.hideable(id)) placement.copy(hidden = false) else placement
    return this.then(ThemeBlockElement(kept))
}

/** For a block whose composable takes no modifier: a box round it only while a theme places it. */
@Composable
inline fun ThemeBlock(id: String, content: @Composable () -> Unit) {
    if (ThemeRegistry.active.layout.blocks[id] == null) content() else Box(Modifier.themeBlock(id)) { content() }
}

private data class ThemeBlockElement(val placement: BlockPlacement) : ModifierNodeElement<ThemeBlockNode>() {
    override fun create() = ThemeBlockNode(placement)

    override fun update(node: ThemeBlockNode) {
        node.placement = placement
    }
}

private class ThemeBlockNode(var placement: BlockPlacement) : Modifier.Node(), LayoutModifierNode {
    private var own: LayoutCoordinates? = null
    private var basis: Rect? = null
    private var appliedX = Int.MIN_VALUE
    private var appliedY = 0
    private var appliedScale = 0f
    private var watch: Job? = null

    override fun onDetach() {
        own = null
        basis = null
        appliedX = Int.MIN_VALUE
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val p = placement
            if (p.hidden) {
                applied(Int.MAX_VALUE, 0, 0f)
                return@layout
            }
            // Read while placing: Compose then places this again whenever an ancestor moves it in the window.
            val window = coordinates?.takeIf { it.isAttached }?.let {
                own = it
                windowIn(it)
            }
            basis = window
            val dx = p.dx.dp.toPx()
            val dy = p.dy.dp.toPx()
            val x: Float
            val y: Float
            if (window == null) {
                x = dx
                y = dy
            } else {
                x = BlockClamp.shift(0f, placeable.width.toFloat(), window.left, window.right, dx, p.scale)
                y = BlockClamp.shift(0f, placeable.height.toFloat(), window.top, window.bottom, dy, p.scale)
                settle()
            }
            val scale = p.scale
            applied(x.roundToInt(), y.roundToInt(), scale)
            if (scale == 1f) placeable.place(x.roundToInt(), y.roundToInt())
            else placeable.placeWithLayer(x.roundToInt(), y.roundToInt()) {
                scaleX = scale
                scaleY = scale
            }
        }
    }

    private fun applied(x: Int, y: Int, scale: Float) {
        if (x == appliedX && y == appliedY && scale == appliedScale) return
        val first = appliedX == Int.MIN_VALUE
        appliedX = x
        appliedY = y
        appliedScale = scale
        // A scale alone moves no layout position: the stops inside report nothing, and the ring would stay behind.
        if (!first) Nav.moved.intValue++
    }

    /** The window in this element's own coordinates, the transforms of the layers above it undone. */
    private fun windowIn(at: LayoutCoordinates): Rect {
        val root = at.findRootCoordinates()
        val a = at.localPositionOf(root, Offset.Zero)
        val b = at.localPositionOf(root, Offset(root.size.width.toFloat(), root.size.height.toFloat()))
        return Rect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))
    }

    /**
     * A layer above animating (a page rising in, the home's bloom under the splash) moves the window under this element
     * without placing it again: watched frame by frame until it has stood still for [QUIET_FRAMES] at its own scale.
     */
    private fun settle() {
        if (watch?.isActive == true) return
        watch = coroutineScope.launch {
            var quiet = 0
            var frames = 0
            while (quiet < QUIET_FRAMES && frames++ < WATCH_FRAMES) {
                withFrameNanos { }
                val at = own?.takeIf { it.isAttached } ?: break
                if (placement.hidden) break
                val now = windowIn(at)
                val was = basis
                if (was == null || !near(now, was)) {
                    quiet = 0
                    invalidatePlacement()
                } else if (abs(now.width - at.findRootCoordinates().size.width) > 0.5f) {
                    quiet = 0
                } else {
                    quiet++
                }
            }
        }
    }

    private fun near(a: Rect, b: Rect): Boolean =
        abs(a.left - b.left) < 0.5f && abs(a.top - b.top) < 0.5f && abs(a.right - b.right) < 0.5f && abs(a.bottom - b.bottom) < 0.5f

    private companion object {
        const val QUIET_FRAMES = 30
        /** A layer above left scaled for good must not keep the frames coming: ten seconds at 120 Hz. */
        const val WATCH_FRAMES = 1200
    }
}
