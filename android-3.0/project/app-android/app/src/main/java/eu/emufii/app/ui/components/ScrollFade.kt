package eu.emufii.app.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.composed
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import eu.emufii.app.ui.nav.RING_ROOM
import eu.emufii.app.ui.nav.ringWindow

/**
 * A scrolled box's content fades out at an edge with more beyond it: the top once scrolled, the bottom while more
 * follows. Each fade comes and goes over [EDGE_MS], whole as soon as anything is cut: grown with the travel instead,
 * a row cut by a few pixels stood with no fade at all and read as sliced. The content is
 * erased from its own layer, not painted over: in the plate's ink a band missed the plate's lit top and read as a
 * dark bar, and over art there is no ink to paint with. The layer exists only while the box can scroll.
 * Goes before the scroll modifier, so the mask stays on the window and not on the content.
 */
fun Modifier.scrollFade(state: ScrollState, length: Dp = SCROLL_FADE): Modifier =
    edgeFade(state, length, { state.maxValue in 1 until Int.MAX_VALUE }, { state.value.toFloat() }, { if (state.maxValue == Int.MAX_VALUE) 0f else (state.maxValue - state.value).toFloat() })

fun Modifier.scrollFade(state: LazyListState, length: Dp = SCROLL_FADE): Modifier =
    edgeFade(state, length, { state.canScrollBackward || state.canScrollForward }, { state.before() }, { state.after() })

fun Modifier.scrollFade(state: LazyGridState, length: Dp = SCROLL_FADE): Modifier =
    edgeFade(state, length, { state.canScrollBackward || state.canScrollForward },
        { if (state.canScrollBackward) 1f else 0f }, { if (state.canScrollForward) 1f else 0f })

fun Modifier.horizontalScrollFade(state: ScrollState, visibility: () -> Float = { 1f }): Modifier =
    graphicsLayer {
        compositingStrategy = if (state.maxValue in 1 until Int.MAX_VALUE) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        if (state.maxValue !in 1 until Int.MAX_VALUE || size.width <= 0f) return@drawWithContent
        val fade = (14.dp.toPx() / size.width).coerceAtMost(0.5f)
        val alpha = 1f - visibility()
        val start = if (state.canScrollBackward) alpha else 1f
        val end = if (state.canScrollForward) alpha else 1f
        val rtl = layoutDirection == LayoutDirection.Rtl
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = if (rtl) end else start), fade to Color.Black,
                1f - fade to Color.Black, 1f to Color.Black.copy(alpha = if (rtl) start else end),
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/** [verticalScroll] with [scrollFade] on the same state, its rings held in the box: see `ringWindow`. */
@Composable
fun Modifier.fadingScroll(state: ScrollState = rememberScrollState(), length: Dp = SCROLL_FADE): Modifier =
    ringWindow().scrollFade(state, length).verticalScroll(state).padding(vertical = RING_ROOM)

private fun LazyListState.before(): Float =
    if (firstVisibleItemIndex > 0) Float.MAX_VALUE else firstVisibleItemScrollOffset.toFloat()

private fun LazyListState.after(): Float {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return 0f
    if (last.index < info.totalItemsCount - 1) return Float.MAX_VALUE
    return (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).toFloat().coerceAtLeast(0f)
}

private fun Modifier.edgeFade(state: Any, length: Dp, scrolls: () -> Boolean, before: () -> Float, after: () -> Float): Modifier = composed {
    val top = remember { Animatable(0f) }
    val bottom = remember { Animatable(0f) }
    LaunchedEffect(state) {
        // Laid out over its first frames, a box already cut shows its fades as it arrives, not fading in after it.
        val born = System.nanoTime()
        snapshotFlow { (before() > CUT_PX) to (after() > CUT_PX) }.collect { (up, down) ->
            if (System.nanoTime() - born < SETTLE_NS) {
                top.snapTo(if (up) 1f else 0f)
                bottom.snapTo(if (down) 1f else 0f)
                return@collect
            }
            launch { top.animateTo(if (up) 1f else 0f, tween(EDGE_MS)) }
            launch { bottom.animateTo(if (down) 1f else 0f, tween(EDGE_MS)) }
        }
    }
    this
        .graphicsLayer { compositingStrategy = if (scrolls() || top.value > 0f || bottom.value > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .drawWithContent {
            drawContent()
            val edge = length.toPx().coerceAtMost(size.height / 3f)
            if (edge <= 0f) return@drawWithContent
            val up = top.value
            val down = bottom.value
            if (up > 0f) drawRect(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = up), 1f to Color.Transparent, endY = edge),
                size = Size(size.width, edge),
                blendMode = BlendMode.DstOut,
            )
            if (down > 0f) drawRect(
                Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = down), startY = size.height - edge, endY = size.height),
                topLeft = Offset(0f, size.height - edge),
                size = Size(size.width, edge),
                blendMode = BlendMode.DstOut,
            )
        }
}

private const val CUT_PX = 0.5f
private const val EDGE_MS = 160
private const val SETTLE_NS = 100_000_000L

val SCROLL_FADE = 18.dp
