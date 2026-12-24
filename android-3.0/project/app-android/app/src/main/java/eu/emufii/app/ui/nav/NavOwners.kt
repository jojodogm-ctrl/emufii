package eu.emufii.app.ui.nav

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

/**
 * A lazy row or column that holds its own index: the pad moves it along the list's axis, scrolls the item into
 * view with [margin] to spare (a selected tile grows and carries a halo), and hands off at both ends and on the
 * cross axis. Pass it to `Modifier.navTarget(owner = ..., shape = <tile shape>)` on the list itself; [grow] is the
 * selected item's scale, so the ring wraps the grown tile. [hold] takes a direction before the list does.
 */
@Composable
fun rememberListNavOwner(
    state: LazyListState,
    count: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    onActivate: (() -> Unit)? = null,
    margin: Dp = 48.dp,
    grow: Float = 1f,
    followSteps: Boolean = false,
    rests: Boolean = true,
    hold: ((NavDir) -> Boolean)? = null,
): NavOwner {
    val scope = rememberCoroutineScope()
    val owner = remember(state) { ListNavOwner(state, scope) }
    owner.count = count
    owner.selected = selected
    owner.onSelect = onSelect
    owner.onActivate = onActivate
    owner.marginPx = with(LocalDensity.current) { margin.toPx() }
    owner.grow = grow
    owner.followSteps = followSteps
    owner.rests = rests
    owner.hold = hold
    if (followSteps) owner.animateSteps = eu.emufii.app.ui.rememberAnimationsEnabled()
    return owner
}

/** The grid form: Up and Down step a whole row, Left and Right stop at the row's ends. */
@Composable
fun rememberGridNavOwner(
    state: LazyGridState,
    count: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    onActivate: (() -> Unit)? = null,
    margin: Dp = 48.dp,
    grow: Float = 1f,
): NavOwner {
    val scope = rememberCoroutineScope()
    val owner = remember(state) { GridNavOwner(state, scope) }
    owner.count = count
    owner.selected = selected
    owner.onSelect = onSelect
    owner.onActivate = onActivate
    owner.marginPx = with(LocalDensity.current) { margin.toPx() }
    owner.grow = grow
    return owner
}

internal class ListNavOwner(private val state: LazyListState, private val scope: CoroutineScope) : NavOwner() {
    var count = 0
    var selected by mutableIntStateOf(0)
    var grow = 1f
    var onSelect: (Int) -> Unit = {}
    var onActivate: (() -> Unit)? = null
    var marginPx = 0f
    var followSteps = false
    var animateSteps = true
    override var rests = true
    var hold: ((NavDir) -> Boolean)? = null
    private var following: Job? = null

    private val vertical: Boolean get() = state.layoutInfo.orientation == Orientation.Vertical

    override fun move(dir: NavDir): Boolean {
        if (hold?.invoke(dir) == true) return true
        if (dir.isHorizontal == vertical) return false
        val step = if (dir == NavDir.Up || dir == NavDir.Left) -1 else 1
        val visible = state.layoutInfo.visibleItemsInfo
        val from = if (followSteps && following?.isActive != true && visible.isNotEmpty())
            selected.coerceIn(visible.first().index, visible.last().index) else selected
        val next = from + step
        if (next !in 0 until count) return false
        select(next)
        return true
    }

    private fun select(index: Int) {
        selected = index
        onSelect(index)
        if (!followSteps) scope.launch { reveal(index) }
        else if (following?.isActive != true) following = scope.launch { followSelection() }
    }

    private fun nearest() = state.layoutInfo.visibleItemsInfo.minByOrNull { abs(it.index - selected) }

    private fun offsetFrom(item: LazyListItemInfo) =
        item.offset + (selected - item.index) * (item.size + state.layoutInfo.mainAxisItemSpacing)

    private suspend fun followSelection() = state.scroll {
        var previous = 0L
        while (true) {
            val now = withFrameNanos { it }
            val item = nearest() ?: break
            val info = state.layoutInfo
            val start = info.viewportStartOffset + marginPx
            val end = info.viewportEndOffset - marginPx - item.size
            val at = offsetFrom(item).toFloat()
            val distance = at - at.coerceIn(start, maxOf(start, end))
            if (abs(distance) < .5f) break
            val dt = if (previous == 0L) 1f / 60f else ((now - previous) / 1e9f).coerceIn(0f, .05f)
            previous = now
            val step = if (!animateSteps || abs(distance) < 1.5f) distance else distance * (1f - exp(-22f * dt))
            if (abs(scrollBy(step)) < .01f) break
        }
    }

    private suspend fun reveal(index: Int) {
        if (index == 0) {
            state.animateScrollToItem(0)
            return
        }
        var info = state.layoutInfo
        var item = info.visibleItemsInfo.firstOrNull { it.index == index }
        val jumped = item == null
        if (item == null) {
            val ahead = index > (info.visibleItemsInfo.lastOrNull()?.index ?: 0)
            state.scrollToItem(index)
            info = state.layoutInfo
            item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
            // Landed flush with the start: one reached going forward belongs at the end, both with the margin.
            if (ahead) {
                state.scrollBy(item.offset + item.size - (info.viewportEndOffset - marginPx))
                return
            }
        }
        val start = info.viewportStartOffset + marginPx
        val end = info.viewportEndOffset - marginPx
        val delta = when {
            item.offset < start -> item.offset - start
            item.offset + item.size > end -> item.offset + item.size - end
            else -> 0f
        }
        if (delta != 0f) if (jumped) state.scrollBy(delta) else state.animateScrollBy(delta)
    }

    override fun origin(): Rect? {
        val measured = itemRect(selected)
        if (followSteps && vertical && following?.isActive == true) {
            val box = containerBounds() ?: return measured
            val item = nearest() ?: return measured
            val top = box.top + offsetFrom(item) - state.layoutInfo.viewportStartOffset
            val row = measured ?: Rect(box.left, top, box.right, top + item.size)
            val start = box.top + marginPx
            return row.translate(0f, row.top.coerceIn(start, maxOf(start, box.bottom - marginPx - row.height)) - row.top)
        }
        measured?.let { return it }
        val box = containerBounds() ?: return null
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selected } ?: return null
        // Offsets start after the leading content padding, which viewportStartOffset holds negated.
        val at = item.offset - state.layoutInfo.viewportStartOffset
        val rect = if (vertical) {
            Rect(box.left, box.top + at, box.right, box.top + at + item.size)
        } else {
            Rect(box.left + at, box.top, box.left + at + item.size, box.bottom)
        }
        return rect.grown(grow)
    }

    override fun enter(from: Rect?, dir: NavDir?) {
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || visible.any { it.index == selected } || from == null) return
        val box = containerBounds() ?: return
        val target = if (vertical) from.center.y - box.top else from.center.x - box.left
        val nearest = visible.minBy { abs(it.offset + it.size / 2f - target) }
        select(nearest.index)
    }

    override val cursorKey: Any get() = selected

    override fun activate(): Boolean {
        val act = onActivate ?: return false
        act()
        return true
    }
}

internal class GridNavOwner(private val state: LazyGridState, private val scope: CoroutineScope) : NavOwner() {
    var count = 0
    var selected by mutableIntStateOf(0)
    var grow = 1f
    var onSelect: (Int) -> Unit = {}
    var onActivate: (() -> Unit)? = null
    var marginPx = 0f

    private fun columns(): Int =
        (state.layoutInfo.visibleItemsInfo.maxOfOrNull { it.column } ?: 0) + 1

    override fun move(dir: NavDir): Boolean {
        val cols = columns()
        val col = selected % cols
        val next = when (dir) {
            NavDir.Left -> if (col == 0) return false else selected - 1
            NavDir.Right -> if (col == cols - 1 || selected >= count - 1) return false else selected + 1
            NavDir.Up -> if (selected - cols < 0) return false else selected - cols
            NavDir.Down -> when {
                selected + cols < count -> selected + cols
                selected / cols < (count - 1) / cols -> count - 1
                else -> return false
            }
        }
        select(next)
        return true
    }

    private fun select(index: Int) {
        selected = index
        onSelect(index)
        scope.launch { reveal(index) }
    }

    private suspend fun reveal(index: Int) {
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (item == null) {
            state.scrollToItem(index)
            return
        }
        val start = info.viewportStartOffset + marginPx
        val end = info.viewportEndOffset - marginPx
        val top = item.offset.y.toFloat()
        val bottom = top + item.size.height
        val delta = when {
            top < start -> top - start
            bottom > end -> bottom - end
            else -> 0f
        }
        if (delta != 0f) state.animateScrollBy(delta)
    }

    override fun origin(): Rect? {
        itemRect(selected)?.let { return it }
        val box = containerBounds() ?: return null
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selected } ?: return null
        val left = box.left + item.offset.x
        val top = box.top + item.offset.y - state.layoutInfo.viewportStartOffset
        return Rect(left, top, left + item.size.width, top + item.size.height).grown(grow)
    }

    override fun enter(from: Rect?, dir: NavDir?) {
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || visible.any { it.index == selected } || from == null) return
        val box = containerBounds() ?: return
        val nearest = visible.minBy {
            val cx = box.left + it.offset.x + it.size.width / 2f
            val cy = box.top + it.offset.y + it.size.height / 2f
            abs(cx - from.center.x) + abs(cy - from.center.y)
        }
        select(nearest.index)
    }

    override val cursorKey: Any get() = selected

    override fun activate(): Boolean {
        val act = onActivate ?: return false
        act()
        return true
    }
}

private fun Rect.grown(by: Float): Rect {
    if (by == 1f) return this
    val dx = width * (by - 1f) / 2f
    val dy = height * (by - 1f) / 2f
    return Rect(left - dx, top - dy, right + dx, bottom + dy)
}
