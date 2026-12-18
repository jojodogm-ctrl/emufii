package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.components.scrollFade

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.riseIn
import eu.emufii.app.ui.theme.TileShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

/**
 * Covers in rows, with titles. The grid holds its own cursor: a lazy grid only composes what is on screen, so
 * Compose's own traversal finds no destination off screen and falls back on the first tile.
 */
@Composable
internal fun CoverGrid(
    games: List<Rom>,
    selected: Int,
    onSelect: (Int) -> Unit,
    state: LazyGridState,
    actions: CollectionActions,
    tileMenuFor: Rom?,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    minCell: Dp = 100.dp,
) {
    val count = games.size + 1
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val gap = 16.dp
        val usable = maxWidth - contentPadding.calculateLeftPadding(LayoutDirection.Ltr) -
            contentPadding.calculateRightPadding(LayoutDirection.Ltr)
        val columns = max(3, ((usable + gap) / (minCell + gap)).toInt())
        val owner = remember(state) { TileGridOwner(state, scope) }
        owner.count = count
        owner.columns = columns
        owner.selected = selected
        owner.onSelect = onSelect
        owner.onActivate = { actions.activate(owner.selected) }
        owner.marginPx = with(density) { 40.dp.toPx() }
        RingFollowsScroll(owner) { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }

        LazyVerticalGrid(
            state = state,
            columns = GridCells.Fixed(columns),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier
                .fillMaxSize()
                .scrollFade(state)
                .navTarget(owner = owner, preferred = true, shape = TileShape, ringWidth = 4.dp)
        ) {
            items(
                count = count,
                key = { i -> games.getOrNull(i)?.libraryKey ?: "library:add" },
                contentType = { i -> if (i < games.size) "game" else "add" }
            ) { i ->
                val on = i == selected
                val tap = { if (on) actions.activate(i) else onSelect(i) }
                val travel = Modifier
                    .riseIn(i)
                    .animateItem(fadeInSpec = null, placementSpec = Motion.arrival(), fadeOutSpec = null)
                val rom = games.getOrNull(i)
                if (rom == null) {
                    AddTile(on, tap, titleRoom = true, modifier = travel)
                } else {
                    GameTile(rom, on, tileMenuFor, actions, onTap = tap, onLongPress = { onSelect(i); actions.menu(rom) }, modifier = travel)
                }
            }
        }
    }
}

/** The grid's cursor: rows by Up and Down, stops at a row's ends; the ring wraps the square, not the title. */
internal class TileGridOwner(private val state: LazyGridState, private val scope: CoroutineScope) : NavOwner() {
    var count = 0
    var columns = 1
    var selected by mutableIntStateOf(0)
    var onSelect: (Int) -> Unit = {}
    var onActivate: () -> Unit = {}
    var marginPx = 0f

    override fun move(dir: NavDir): Boolean {
        val cols = columns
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
        val box = containerBounds() ?: return null
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == selected } ?: return null
        val side = item.size.width.toFloat()
        val left = box.left + item.offset.x
        val top = box.top + item.offset.y - info.viewportStartOffset
        val grow = side * (GRID_GROW - 1f) / 2f
        return Rect(left - grow, top - grow, left + side + grow, top + side + grow)
    }

    override fun enter(from: Rect?, dir: NavDir?) {
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || visible.any { it.index == selected } || from == null) return
        val box = containerBounds() ?: return
        val nearest = visible.minBy {
            abs(box.left + it.offset.x + it.size.width / 2f - from.center.x) + abs(box.top + it.offset.y + it.size.height / 2f - from.center.y)
        }
        select(nearest.index)
    }

    override val cursorKey: Any get() = selected

    override fun activate(): Boolean {
        onActivate()
        return true
    }
}
