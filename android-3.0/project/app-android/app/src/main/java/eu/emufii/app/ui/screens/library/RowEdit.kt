package eu.emufii.app.ui.screens.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.library.LastPlayed
import eu.emufii.app.library.LibrarySort
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.components.labelRes
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.theme.TouchTarget
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.themeColor
import kotlin.math.roundToInt

internal enum class RowPanel { Look, Rest, Order }

/** The places the home row keeps for the games opened last, and its cases' size in percent. */
internal interface RowMeasures {
    var places: Int
    var size: Int
}

internal class StoredMeasures(private val settings: SettingsStore) : RowMeasures {
    override var places: Int
        get() = settings.recentFirst.value
        set(count) = settings.setRecentFirst(count)
    override var size: Int
        get() = settings.rowSize.value
        set(percent) = settings.setRowSize(percent)
}

/**
 * The library's row while its owner arranges it, in the page editor's keys. What the arrows make of a case in hand is
 * [store]d once it is set down, the row and its place in it, and B puts it back.
 */
internal class RowEdit<T : Any>(private val measures: RowMeasures, private val store: (row: List<T>, opening: Int, at: Int) -> Unit) {
    private class InHand<T>(val row: List<T>, val opening: Int, val entry: T?, val places: Int, val size: Int)

    var on by mutableStateOf(false)
        private set

    var hold by mutableStateOf<Hold?>(null)
        private set

    var row by mutableStateOf<List<T>?>(null)
        private set

    private var panels by mutableStateOf(emptyList<RowPanel>())
    private var hand: InHand<T>? = null

    private var once = false

    val panel: RowPanel? get() = panels.lastOrNull()

    var left: RowPanel? = null
        private set

    fun start() {
        end()
        on = true
    }

    fun moveOne(shown: List<T>, opening: Int, at: Int) {
        start()
        once = true
        grab(Hold.Move, shown, opening, at)
    }

    fun end() {
        letGo()
        close()
    }

    fun back() = when {
        panels.isNotEmpty() -> {
            left = panel
            panels = panels.dropLast(1)
        }
        hold == null || once -> end()
        else -> letGo()
    }

    fun open(panel: RowPanel) {
        if (hold != null) return
        left = null
        panels = panels + panel
    }

    fun grab(how: Hold, shown: List<T>, opening: Int, at: Int) {
        if (hold != null || panels.isNotEmpty() || how == Hold.Move && at !in shown.indices) return
        hand = InHand(shown, opening, shown.getOrNull(at), measures.places, measures.size)
        hold = how
    }

    fun drop() {
        val held = hand ?: return
        val now = row
        if (hold == Hold.Move && now != null && now != held.row) store(now, held.opening, now.indexOf(held.entry)) else row = null
        hold = null
        hand = null
        if (once) close()
    }

    private fun letGo() {
        val held = hand ?: return
        if (hold == Hold.Size) {
            measures.places = held.places
            measures.size = held.size
        }
        row = null
        hold = null
        hand = null
    }

    private fun close() {
        panels = emptyList()
        once = false
        on = false
    }

    fun settled() {
        if (hold != Hold.Move) row = null
    }

    fun carry(to: Int) {
        val held = hand?.takeIf { hold == Hold.Move } ?: return
        val now = row ?: held.row
        val from = now.indexOf(held.entry)
        val into = to.coerceIn(reach(held.opening, now.size, from))
        if (into != from) row = now.toMutableList().apply { add(into, removeAt(from)) }
    }

    /** What an arrow does of its own here, over [at] of [count] cases: false, it steps along the row. */
    fun step(dir: NavDir, home: Boolean, count: Int, at: Int): Boolean {
        val along = when (dir) {
            NavDir.Left -> -1
            NavDir.Right -> 1
            else -> 0
        }
        when (hold) {
            Hold.Move -> return along == 0 || at + along !in reach(hand?.opening ?: 0, count, at)
            Hold.Size -> when {
                along == 0 -> measures.size = SettingsStore.ROW_SIZES.stepped(measures.size, if (dir == NavDir.Up) 1 else -1)
                home -> measures.places = (measures.places + along).coerceIn(0, SettingsStore.RECENT_FIRST_MAX)
            }
            null -> return along == 0 || at + along !in 0..count
        }
        return true
    }

    companion object {
        /** A case moves among the ones opened last, or among the others: which it is one of is not the arrows' to say. */
        fun reach(opening: Int, count: Int, at: Int): IntRange = if (at < opening) 0 until opening else opening until count
    }
}

private fun List<Int>.stepped(now: Int, by: Int): Int = this[(indexOf(now) + by).coerceIn(indices)]

/**
 * What is being done to a shelf's row of [count] cases: the first [opening] were opened last, out of [places] kept for
 * games, none in a pile's row; the others are [name]'s.
 */
internal class RowArranging(
    val edit: RowEdit<ShelfEntry>, val opening: Int, val places: Int?, val count: Int, val name: String, val pad: Boolean, val press: (NavKey) -> Unit,
) {
    fun step(dir: NavDir, at: Int): Boolean = edit.step(dir, places != null, count, at)
}

/** Where entries [from] until [to] stand in the row, in its own pixels; past its edge where they run off it, null when none shows. */
internal fun LazyListLayoutInfo.spanOf(from: Int, to: Int, past: Int): IntRange? {
    val seen = visibleItemsInfo.filter { it.index in from until to }
    val first = seen.firstOrNull() ?: return null
    val last = seen.last()
    val left = if (first.index == from) first.offset - viewportStartOffset else -past
    val right = if (last.index == to - 1) last.offset - viewportStartOffset + last.size else viewportSize.width + past
    return left..right
}

@Composable
internal fun BoxScope.RowGlass(arranging: RowArranging, state: LazyListState, gap: Dp, foot: Dp) = Arranged(arranging, Modifier.zIndex(-1f).cutAtSides()) {
    val split = arranging.opening
    val seam = seamOf(gap)
    if (split > 0) Zone(state, 0, split, ZONE_PAD, seam, foot, stringResource(R.string.page_recent), arranging.places)
    if (arranging.count > split) Zone(state, split, arranging.count, if (split > 0) seam else ZONE_PAD, ZONE_PAD, foot, arranging.name, null)
}

@Composable
internal fun BoxScope.RowTools(
    arranging: RowArranging, state: LazyListState, owner: ShelfOwner, gap: Dp, foot: Dp, caseHeight: (Int) -> Float,
) = Arranged(arranging, Modifier.zIndex(2f)) {
    val edit = arranging.edit
    val accent = accentUi()
    if (edit.hold == Hold.Size && arranging.opening > 0) {
        Spacer(Modifier.overZone(state, 0, arranging.opening, ZONE_PAD, seamOf(gap), foot).drawBehind { blockFrame(accent) })
    } else if (owner.selected < arranging.count) Spacer(Modifier.overCase(state, owner, caseHeight).drawBehind { blockFrame(accent) })
    if (edit.panel != null) return@Arranged
    Row(
        Modifier
            .layout { measurable, constraints ->
                val tools = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val info = state.layoutInfo
                    val item = info.visibleItemsInfo.firstOrNull { it.index == owner.selected } ?: return@layout
                    val x = item.offset - info.viewportStartOffset + (item.size - tools.width) / 2f
                    val edge = TOOLS_EDGE.toPx()
                    tools.place(
                        x.coerceIn(edge, (constraints.maxWidth - tools.width - edge).coerceAtLeast(edge)).roundToInt(),
                        constraints.maxHeight - foot.roundToPx() - tools.height / 2,
                    )
                }
            }
            .height(TouchTarget)
            .toolPlate()
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        fun key(name: String) = name.takeIf { arranging.pad }
        when (edit.hold) {
            null -> {
                if (owner.selected < arranging.count) Tool(key("A"), stringResource(R.string.page_tool_move)) { owner.activate() }
                Tool(key("X"), stringResource(R.string.page_tool_size)) { arranging.press(NavKey.X) }
                Tool(key("R3"), stringResource(R.string.page_look)) { arranging.press(NavKey.R3) }
                if (owner.selected < arranging.opening) Tool(
                    key("Select"), stringResource(R.string.page_tool_remove), tint = themeColor("library.page.tool-remove", 0xFFFF9AA9),
                ) { arranging.press(NavKey.Select) }
            }
            Hold.Move -> {
                ToolTurn("◀", "▶", stringResource(R.string.page_tool_move), { owner.move(NavDir.Left) }) { owner.move(NavDir.Right) }
                Tool(key("A"), stringResource(R.string.page_tool_drop)) { owner.activate() }
            }
            Hold.Size -> {
                if (arranging.places != null) ToolTurn("◀", "▶", stringResource(R.string.page_recent), { owner.move(NavDir.Left) }) { owner.move(NavDir.Right) }
                ToolTurn("▼", "▲", stringResource(R.string.page_look_size), { owner.move(NavDir.Down) }) { owner.move(NavDir.Up) }
                Tool(key("A"), stringResource(R.string.page_tool_drop)) { owner.activate() }
            }
        }
    }
}

@Composable
private fun BoxScope.Arranged(arranging: RowArranging, modifier: Modifier, content: @Composable BoxScope.() -> Unit) = AnimatedVisibility(
    arranging.edit.on, modifier.matchParentSize(), enter = fadeIn(Motion.enter()), exit = fadeOut(Motion.exit()),
) { Box(Modifier.fillMaxSize(), content = content) }

private fun Modifier.cutAtSides(): Modifier = drawWithContent {
    clipRect(top = -size.height, bottom = size.height * 2f) { this@drawWithContent.drawContent() }
}

/** What a zone keeps past its last case, or before its first: its margin, or half of what the gap leaves two of them. */
private fun seamOf(gap: Dp): Dp = minOf(ZONE_PAD, gap / 2f - 2.dp).coerceAtLeast(0.dp)

private fun Modifier.overZone(state: LazyListState, from: Int, to: Int, before: Dp, after: Dp, foot: Dp): Modifier = layout { measurable, constraints ->
    val span = state.layoutInfo.spanOf(from, to, ZONE_PAST.roundToPx())
    if (span == null) return@layout layout(0, 0) {}
    val left = span.first - before.roundToPx()
    val plate = measurable.measure(Constraints.fixed((span.last + after.roundToPx() - left).coerceAtLeast(0), (constraints.maxHeight - foot.roundToPx()).coerceAtLeast(0)))
    layout(constraints.maxWidth, constraints.maxHeight) { plate.place(left, 0) }
}

private fun Modifier.overCase(state: LazyListState, owner: ShelfOwner, height: (Int) -> Float): Modifier = layout { measurable, constraints ->
    val info = state.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == owner.selected } ?: return@layout layout(0, 0) {}
    val out = CASE_FRAME.roundToPx() * 2
    val wide = (item.size * owner.grow).roundToInt() + out
    val tall = (owner.itemHeight * height(item.index) * owner.grow).roundToInt() + out
    val frame = measurable.measure(Constraints.fixed(wide, tall))
    layout(constraints.maxWidth, constraints.maxHeight) {
        frame.place(item.offset - info.viewportStartOffset + (item.size - wide) / 2, constraints.maxHeight - owner.bottomPad.roundToInt() + out / 2 - tall)
    }
}

@Composable
private fun Zone(state: LazyListState, from: Int, to: Int, before: Dp, after: Dp, foot: Dp, title: String, places: Int?) {
    val ink = MaterialTheme.colorScheme.onSurface
    Box(Modifier.overZone(state, from, to, before, after, foot).blockGlass(soft = false) { state.layoutInfo.viewportStartOffset.toFloat() }) {
        Row(
            Modifier
                .offset {
                    val left = state.layoutInfo.spanOf(from, to, ZONE_PAST.roundToPx())?.first ?: 0
                    IntOffset((before.roundToPx() - left).coerceAtLeast(0), 0)
                }
                .padding(start = 11.dp, top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title.uppercase(), fontSize = 9.5.sp, lineHeight = 12.sp, letterSpacing = 0.126.em, fontWeight = FontWeight.ExtraBold,
                color = ink.copy(alpha = 0.7f), maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
            )
            if (places != null) Text(
                places.toString(), fontSize = 9.5.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = ink.copy(alpha = 0.5f), maxLines = 1,
            )
        }
    }
}

@Composable
internal fun RowEditKeys(edit: RowEdit<*>, pad: Boolean) {
    when {
        edit.panel != null -> {
            if (pad && edit.panel == RowPanel.Look) FootKey("◀ ▶", stringResource(R.string.page_edit_adjust), null)
            else if (pad) FootKey("A", stringResource(R.string.pad_hint_choose), null)
            FootKey("B".takeIf { pad }, stringResource(R.string.pad_hint_back), edit::back, glyph = SettingGlyph.Check)
        }
        edit.hold != null -> FootKey("B".takeIf { pad }, stringResource(R.string.rename_cancel), edit::back, glyph = SettingGlyph.Ban)
        else -> FootKey("B".takeIf { pad }, stringResource(R.string.page_edit_done), edit::end, glyph = SettingGlyph.Check)
    }
}

/** How the row looks and what it holds, down the side of the screen: a layer of its own, except on the rear [panel], which takes no key. */
@Composable
internal fun RowSide(edit: RowEdit<*>, ui: LibraryUiState, padding: PaddingValues, gutter: Dp, panel: Boolean, modifier: Modifier = Modifier) {
    val settings = SettingsStore.get(LocalContext.current)
    val side: @Composable () -> Unit = {
        val outside = if (edit.panel != null) Modifier.pointerInput(edit) { detectTapGestures { edit.back() } } else Modifier
        Box(modifier.fillMaxSize().then(outside).padding(padding)) {
            SidePanel(edit.panel, start = false, gutter) { shown, here ->
                when (shown) {
                    RowPanel.Look -> RowLookLines(edit, ui, settings, here)
                    RowPanel.Rest -> RestLines(edit, ui, settings, here)
                    RowPanel.Order -> OrderLines(edit, settings, here)
                }
            }
        }
    }
    if (panel) side() else NavLayer(onBack = edit::back, active = edit.panel != null) {
        NavLanding(edit.panel)
        side()
    }
}

@Composable
private fun RowLookLines(edit: RowEdit<*>, ui: LibraryUiState, settings: SettingsStore, live: Boolean) {
    val home = ui.tab.pile == null
    val recent by settings.recentFirst.collectAsStateWithLifecycle()
    val apps by settings.recentApps.collectAsStateWithLifecycle()
    val rest by settings.rowRest.collectAsStateWithLifecycle()
    val sort by settings.librarySort.collectAsStateWithLifecycle()
    val size by settings.rowSize.collectAsStateWithLifecycle()
    val gap by settings.rowGap.collectAsStateWithLifecycle()
    val hand by LastPlayed.hand.collectAsStateWithLifecycle()
    fun <T> put(now: T, next: T, set: (T) -> Unit) {
        if (next == now) return
        Sfx.click()
        set(next)
    }
    val most = SettingsStore.RECENT_FIRST_MAX
    Column(Modifier.fadingScroll().padding(horizontal = 9.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        PanelTitle(
            if (home) stringResource(R.string.row_name) else pileName(ui.tab.pile, ui.folders), stringResource(R.string.page_look),
            Modifier.padding(start = 9.dp, end = 9.dp, bottom = 5.dp),
        )
        if (home) {
            LookSlider(
                stringResource(R.string.page_recent),
                if (recent == 0) stringResource(R.string.page_starts_nothing) else pluralStringResource(R.plurals.settings_pill_games, recent, recent),
                recent / most.toFloat(), 0f, live,
                onTurn = { put(recent, (recent + it).coerceIn(0, most), settings::setRecentFirst) },
                onSlide = { put(recent, (it * most).roundToInt(), settings::setRecentFirst) },
                preferred = edit.left == null,
            )
            LookSwitch(stringResource(R.string.row_apps), apps, live, settings::setRecentApps)
            LookPick(
                stringResource(R.string.row_rest),
                if (rest == RowRest.NOTHING) stringResource(R.string.row_rest_nothing) else pileName(ui.rest, ui.folders), live,
                preferred = edit.left == RowPanel.Rest,
            ) { edit.open(RowPanel.Rest) }
        }
        LookPick(stringResource(R.string.lib_sort), stringResource(sort.labelRes), live, preferred = !home || edit.left == RowPanel.Order) { edit.open(RowPanel.Order) }
        MeasureSlider(R.string.page_look_size, size, SettingsStore.ROW_SIZES, live) { put(size, it, settings::setRowSize) }
        MeasureSlider(R.string.page_look_spacing, gap, SettingsStore.ROW_GAPS, live) { put(gap, it, settings::setRowGap) }
        if (home && hand.touched) LookField(live, onTurn = null, onActivate = { LastPlayed.reset(); edit.back() }) { LookLabel(stringResource(R.string.row_reset)) }
    }
}

@Composable
private fun MeasureSlider(label: Int, value: Int, values: List<Int>, live: Boolean, onPick: (Int) -> Unit) = LookSlider(
    stringResource(label), stringResource(R.string.jingle_percent, value), values.indexOf(value) / (values.size - 1f), 0f, live,
    onTurn = { onPick(values.stepped(value, it)) },
    onSlide = { onPick(values[(it * (values.size - 1)).roundToInt().coerceIn(values.indices)]) },
)

@Composable
private fun RestLines(edit: RowEdit<*>, ui: LibraryUiState, settings: SettingsStore, live: Boolean) {
    val rest by settings.rowRest.collectAsStateWithLifecycle()
    val shown = ui.rest?.token ?: rest.takeIf { it == RowRest.NOTHING } ?: RowRest.ALL
    fun line(token: String, name: String, count: Int?, face: @Composable () -> Unit) = PanelLine(
        "rest:$token", name, open = { settings.setRowRest(token); edit.back() }, value = count?.toString(),
        end = if (token == shown) LineEnd.Chosen else LineEnd.None, face = face,
    )
    val lines = listOf(
        line(RowRest.ALL, stringResource(R.string.library_tab_all), ui.total) { KindMark(BlockKind.Shelf) },
        line(RowRest.NOTHING, stringResource(R.string.row_rest_nothing), null) { GlyphMark(SettingGlyph.Ban) },
    ) + ui.piles.map { pile -> line(pile.id.token, pileName(pile.id, ui.folders), pile.count) { PileMark(pile) } }
    PanelLines(stringResource(R.string.row_rest), stringResource(R.string.row_rest_about), lines, live, at = lines.indexOfFirst { it.end == LineEnd.Chosen })
}

@Composable
private fun OrderLines(edit: RowEdit<*>, settings: SettingsStore, live: Boolean) {
    val sort by settings.librarySort.collectAsStateWithLifecycle()
    val lines = LibrarySort.entries.map { order ->
        PanelLine(
            order, stringResource(order.labelRes), open = { settings.setLibrarySort(order); edit.back() },
            end = if (order == sort) LineEnd.Chosen else LineEnd.None,
        )
    }
    PanelLines(stringResource(R.string.lib_sort), null, lines, live, at = LibrarySort.entries.indexOf(sort))
}

private val ZONE_PAD = 10.dp
private val ZONE_PAST = 40.dp
private val CASE_FRAME = 4.dp
private val TOOLS_EDGE = 8.dp
