package eu.emufii.app.ui.screens.library

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import eu.emufii.app.R
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.sky.oledInk
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Oled
import eu.emufii.app.ui.theme.ShadowTone
import eu.emufii.app.ui.theme.TouchTarget
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.themeColor
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** A block's place as it glides from one to the next: in the page's columns across, in dp down. */
@Stable
internal class PageSpot(at: State<Float>, wide: State<Float>, top: State<Dp>, height: State<Dp>) {
    val at by at
    val wide by wide
    val top by top
    val height by height

    /** Read where a glass is drawn, it is cut out of the picture again as the block goes. */
    fun moved(): Float = top.value + at
}

@Composable
private fun rememberSpot(slot: PageSlot, top: Dp, height: Dp): PageSpot {
    val at = animateFloatAsState(slot.at, Motion.snapIn(), label = "block-at")
    val wide = animateFloatAsState(slot.wide, Motion.snapIn(), label = "block-wide")
    val down = animateDpAsState(top, Motion.snapIn(), label = "block-top")
    val tall = animateDpAsState(height, Motion.snapIn(), label = "block-height")
    return remember { PageSpot(at, wide, down, tall) }
}

/** From one column's edge to the next one's, on a page [width] wide. */
private fun Density.column(width: Int): Float = (width + BLOCK_GAP.toPx()) / HomePage.COLUMNS

/** Placed without a layer: the glass of a block carried by one keeps the picture of where it was. */
private fun Modifier.standing(spot: PageSpot): Modifier = layout { measurable, constraints ->
    val column = column(constraints.maxWidth)
    val wide = (column * spot.wide - BLOCK_GAP.toPx()).roundToInt().coerceAtLeast(0)
    val block = measurable.measure(Constraints.fixed(wide, spot.height.roundToPx().coerceAtLeast(0)))
    layout(block.width, block.height) { block.place((column * spot.at).roundToInt(), spot.top.roundToPx()) }
}

/** The top of each line of blocks as tall as [heights], then the page's foot. */
internal fun lineTops(heights: List<Dp>): List<Dp> = heights.runningFold(0.dp) { top, height -> top + height + BLOCK_GAP }

/**
 * The page's blocks, each where its slot stands it. Arranged, they glide to their new places over a grid of dots, and
 * the one in hand wears its handles and, across its foot, what the keys do to it.
 */
@Composable
internal fun PageGrid(
    slots: List<PageSlot>,
    heights: List<Dp>,
    edit: PageEdit,
    pad: Boolean,
    modifier: Modifier = Modifier,
    block: @Composable (PageSlot, PageSpot) -> Unit,
) {
    val tops = remember(heights) { lineTops(heights) }
    val dots = dotInk()
    Box(
        modifier
            .fillMaxWidth()
            .height((tops.last() - BLOCK_GAP).coerceAtLeast(0.dp) + if (edit.on) TOOLS_ROOM else 0.dp)
            .then(if (edit.on) Modifier.drawBehind { pageDots(dots, Offset.Zero) } else Modifier),
    ) {
        // In an order the arranging never changes: a block sent elsewhere keeps its row, its glass and the cursor.
        for (slot in slots.sortedBy { it.block.id }) key(slot.block.id) {
            val spot = rememberSpot(slot, tops[slot.line], heights[slot.line])
            val held = edit.hold != null && edit.at == slot.block.id
            Box(Modifier.zIndex(if (held) 1f else 0f).standing(spot), propagateMinConstraints = true) { block(slot, spot) }
        }
        val taken = slots.firstOrNull { it.block.id == edit.at }
        if (edit.on && taken != null) {
            val spot = rememberSpot(taken, tops[taken.line], heights[taken.line])
            val accent = accentUi()
            Spacer(Modifier.zIndex(2f).standing(spot).drawBehind { blockFrame(accent) })
            if (edit.panel == null) BlockTools(edit, pad, spot)
        }
    }
}

/** The dots a block lies over, as its own glass shows them: the page's, seen from where it stands. */
@Composable
internal fun Modifier.dotsUnder(spot: PageSpot): Modifier {
    val ink = dotInk()
    return drawBehind { pageDots(ink, Offset((size.width + BLOCK_GAP.toPx()) / spot.wide * spot.at, spot.top.toPx())) }
}

@Composable
private fun dotInk(): Color =
    if (LocalEmufiiDarkTheme.current) themeColor("library.page.dots-dark", 0x42FFFFFF) else themeColor("library.page.dots-light", 0x57282438)

private fun DrawScope.pageDots(ink: Color, from: Offset) {
    val step = DOT_STEP.toPx()
    fun first(at: Float) = (step / 2f - at).mod(step)
    val dots = ArrayList<Offset>()
    var y = first(from.y)
    while (y < size.height) {
        var x = first(from.x)
        while (x < size.width) {
            dots += Offset(x, y)
            x += step
        }
        y += step
    }
    drawPoints(dots, PointMode.Points, ink, DOT.toPx(), StrokeCap.Round)
}

/** Round the block, and a handle on each of its corners. */
private fun DrawScope.blockFrame(accent: Color) {
    fun ring(out: Dp, width: Dp, tint: Color) {
        val o = out.toPx()
        drawRoundRect(
            tint, Offset(-o, -o), Size(size.width + o * 2f, size.height + o * 2f),
            CornerRadius(BLOCK_CORNER.toPx() + o), Stroke(width.toPx()),
        )
    }
    ring(3.dp, 4.dp, accent.copy(alpha = 0.22f))
    ring(0.7.dp, 2.dp, accent)
    val half = HANDLE.toPx() / 2f
    val edge = 1.8.dp.toPx()
    for (x in listOf(0f, size.width)) for (y in listOf(0f, size.height)) {
        val at = Offset(x - half, y - half)
        val face = Size(half * 2f, half * 2f)
        val round = CornerRadius(3.dp.toPx())
        drawRoundRect(Color.Black.copy(alpha = 0.18f), at + Offset(-edge, -edge / 2f), Size(face.width + edge * 2f, face.height + edge * 2f), CornerRadius(round.x + edge))
        drawRoundRect(accent, at - Offset(edge, edge), Size(face.width + edge * 2f, face.height + edge * 2f), CornerRadius(round.x + edge))
        drawRoundRect(Color.White, at, face, round)
    }
}

/** What the keys do to the block in hand, a finger too, on a pill across its foot that stays inside the page. */
@Composable
private fun BlockTools(edit: PageEdit, pad: Boolean, spot: PageSpot) {
    LaunchedEffect(edit.parting, edit.at) {
        if (!edit.parting) return@LaunchedEffect
        delay(ASK_MS)
        edit.parting = false
    }
    Row(
        Modifier
            .zIndex(3f)
            .layout { measurable, constraints ->
                val tools = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(tools.width, tools.height) {
                    val column = column(constraints.maxWidth)
                    val middle = column * (spot.at + spot.wide / 2f) - BLOCK_GAP.toPx() / 2f
                    val x = (middle - tools.width / 2f).coerceIn(0f, (constraints.maxWidth - tools.width).coerceAtLeast(0).toFloat())
                    tools.place(x.roundToInt(), (spot.top + spot.height).roundToPx() - tools.height / 2)
                }
            }
            .height(TouchTarget)
            .toolPlate()
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (edit.hold) {
            null -> {
                Tool("A".takeIf { pad }, stringResource(R.string.page_tool_move)) { edit.grab(Hold.Move) }
                Tool("X".takeIf { pad }, stringResource(R.string.page_tool_size)) { edit.grab(Hold.Size) }
                Tool("R3".takeIf { pad }, stringResource(R.string.page_look)) { edit.open(PagePanel.Look) }
                Tool(
                    "Select".takeIf { pad }, stringResource(if (edit.parting) R.string.page_tool_remove_again else R.string.page_tool_remove),
                    tint = themeColor("library.page.tool-remove", 0xFFFF9AA9), onClick = edit::part,
                )
            }
            Hold.Move -> {
                Tool("◀ ▲ ▼ ▶".takeIf { pad }, stringResource(if (pad) R.string.page_tool_move else R.string.page_tool_touch), tint = toolLit(), onClick = null)
                Tool("A".takeIf { pad }, stringResource(R.string.page_tool_drop), onClick = edit::drop)
            }
            Hold.Size -> {
                ToolTurn("◀", "▶", stringResource(R.string.page_tool_width), { edit.step(NavDir.Left) }) { edit.step(NavDir.Right) }
                ToolTurn("▼", "▲", stringResource(R.string.page_look_size), { edit.step(NavDir.Down) }) { edit.step(NavDir.Up) }
                Tool("A".takeIf { pad }, stringResource(R.string.page_tool_drop), onClick = edit::drop)
            }
        }
    }
}

@Composable
private fun Tool(key: String?, label: String, tint: Color = toolInk(), onClick: (() -> Unit)?) {
    Row(
        Modifier
            .then(if (onClick != null) Modifier.toolTap(onClick) else Modifier)
            .height(TouchTarget)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (key != null) KeyFace(key, TOOL_KEY, toolInk(), toolFloor(), 7.5.sp)
        ToolWord(label, tint)
    }
}

/** Two keys that turn a value either way, and its name. */
@Composable
private fun ToolTurn(less: String, more: String, label: String, onLess: () -> Unit, onMore: () -> Unit) {
    Row(Modifier.height(TouchTarget), verticalAlignment = Alignment.CenterVertically) {
        for ((key, turn) in listOf(less to onLess, more to onMore)) Box(
            Modifier.toolTap(turn).height(TouchTarget).padding(horizontal = 3.5.dp), Alignment.Center,
        ) { KeyFace(key, TOOL_KEY, toolInk(), toolFloor(), 7.sp) }
        Box(Modifier.padding(start = 2.dp, end = 7.dp)) { ToolWord(label, toolLit()) }
    }
}

@Composable
private fun ToolWord(text: String, tint: Color) =
    Text(text, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, color = tint, maxLines = 1)

@Composable
private fun Modifier.toolTap(onClick: () -> Unit): Modifier =
    focusProperties { canFocus = false }.tap(remember { MutableInteractionSource() }, null, onClick = onClick)

@Composable
private fun Modifier.toolPlate(): Modifier = this
    .shadow(10.dp, ToolPill, clip = false, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
    .background(toolFloor(), ToolPill)
    .then(if (LocalEmufiiDarkTheme.current) Modifier.toolEdge(if (oledInk()) Oled.hairline else Color.White.copy(alpha = 0.16f)) else Modifier)

/** Not a border: it forgets a shape's insets. */
private fun Modifier.toolEdge(ink: Color): Modifier = drawBehind {
    val inset = TOOL_INSET.toPx()
    val tall = size.height - inset * 2f
    drawRoundRect(ink, Offset(0f, inset), Size(size.width, tall), CornerRadius(tall / 2f), Stroke(1.dp.toPx()))
}

@Composable
internal fun toolFloor(): Color = if (oledInk()) Color.Black else themeColor("library.page.tools", 0xFF2F2C3A)

@Composable
internal fun toolInk(): Color = themeColor("library.page.tools-ink", 0xFFF3F1F6)

@Composable
private fun toolLit(): Color = themeColor("library.page.tools-lit", 0xFF7FE6D6)

internal val BLOCK_GAP = 8.dp
internal val BLOCK_CORNER = 13.dp
/** Under the last line, what its tools reach past it and the shadow they cast. */
internal val TOOLS_ROOM = 18.dp
private val HANDLE = 8.5.dp
private val DOT_STEP = 25.8.dp
private val DOT = 1.8.dp
private val TOOL_KEY = 15.dp
private val TOOL_INSET = 11.dp
private val ToolPill = InsetPill(0.dp, TOOL_INSET)
private const val ASK_MS = 3000L
