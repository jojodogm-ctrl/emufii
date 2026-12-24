package eu.emufii.app.ui.screens.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kyant.backdrop.Backdrop
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.library.GameFolder
import eu.emufii.app.library.PlayLog
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.rememberListNavOwner
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.tapOrHold
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.delay

/** What the page's tiles do: a pile, or the apps, opens in the home row, a game plays, and held or on Y it shows its card. */
internal class PageActions(
    val pile: (PileId) -> Unit,
    val play: (Rom) -> Unit,
    val card: (Rom) -> Unit,
    val search: () -> Unit,
    val apps: () -> Unit,
    val close: () -> Unit,
    val change: (HomePage) -> Unit,
    val reset: () -> Unit,
)

/** The game under the page's cursor, for Y and the keys at the sheet's foot: a pile has none. */
internal class PageCursor {
    var rom by mutableStateOf<Rom?>(null)
        private set
    private var row: Any? = null

    fun on(row: Any, rom: Rom?) {
        this.row = row
        this.rom = rom
    }

    fun off(row: Any) {
        if (this.row !== row) return
        this.row = null
        rom = null
    }
}

/**
 * The player's page, risen over the home row: its blocks line by line, each drawn the way its own look says. The
 * cursor lands on [landOn], the pile the row was showing, else on the first block. On the rear [panel] it is no layer
 * of its own, that window taking no key: its rows are the panel's stops, renewed at each [epoch] so a card closing
 * over them lands the cursor back, and the screen that shows it answers B and Y.
 */
@Composable
internal fun PageSheet(
    open: Boolean,
    page: HomePage,
    ui: LibraryUiState,
    backdrop: Backdrop,
    landOn: PileId?,
    apps: Int,
    cursor: PageCursor,
    edit: PageEdit,
    actions: PageActions,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
    panel: Boolean = false,
    epoch: Int = 0,
) {
    LaunchedEffect(open) { if (!open) edit.end() }
    AnimatedVisibility(
        open,
        modifier.fillMaxSize(),
        enter = slideInVertically(tween(SHEET_IN_MS)) { it / 4 } + fadeIn(tween(SHEET_IN_MS)),
        exit = slideOutVertically(tween(SHEET_OUT_MS)) { it / 4 } + fadeOut(tween(SHEET_OUT_MS)),
    ) {
        if (panel) PageFace(open, page, ui, backdrop, landOn, apps, cursor, edit, actions, padding, keys = true, epoch)
        else NavLayer(onBack = actions.close) {
            NavBack(enabled = edit.on) { edit.back() }
            NavLanding(edit.on to edit.block)
            NavShortcut(NavKey.Y) { if (!edit.on) cursor.rom?.let(actions.card) }
            NavShortcut(NavKey.X, NavKey.Select) { if (!edit.on) actions.search() }
            // A key nothing takes comes back from Android as a centre press, on the tile under the cursor.
            NavShortcut(NavKey.R3, NavKey.L3) { }
            val pad = LocalInputModeManager.current.inputMode == InputMode.Keyboard
            PageFace(open, page, ui, backdrop, landOn, apps, cursor, edit, actions, padding, keys = pad, epoch)
        }
    }
}

@Composable
private fun PageFace(
    live: Boolean,
    page: HomePage,
    ui: LibraryUiState,
    backdrop: Backdrop,
    landOn: PileId?,
    apps: Int,
    cursor: PageCursor,
    edit: PageEdit,
    actions: PageActions,
    padding: PaddingValues,
    keys: Boolean,
    epoch: Int,
) {
    val shape = RoundedCornerShape(SHEET_CORNER)
    val lines = remember(page) { page.lines() }
    val first = remember(lines, landOn, ui.piles) { landingBlock(lines, landOn, ui.piles) }
    // The block the cursor was last on: where it comes back once a card over the page has closed.
    var held by remember { mutableStateOf<String?>(null) }
    val landing = held ?: first
    val stops = remember(live, cursor, epoch, landing, edit) { PageStops(live, cursor, epoch, landing, edit) { held = it } }
    // A tap beside the sheet closes it, and none goes through it to the row it covers.
    Box(
        Modifier
            .fillMaxSize()
            .focusProperties { canFocus = false }
            .tap(remember { MutableInteractionSource() }, null, onClick = actions.close)
            .padding(padding),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // As tall as its blocks, standing on the screen's foot: a short page leaves the game's art over it.
        Column(
            Modifier
                .fillMaxWidth()
                .glass(backdrop, shape, LocalEmufiiDarkTheme.current, lift = 10.dp)
                .clip(shape)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            PageHead(live, edit, actions)
            CompositionLocalProvider(LocalPageStops provides stops) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(start = SHEET_PAD, end = SHEET_PAD, bottom = if (keys) 0.dp else SHEET_PAD),
                    verticalArrangement = Arrangement.spacedBy(LINE_GAP),
                ) {
                    for (line in lines) key(line.first().id) {
                        Row(horizontalArrangement = Arrangement.spacedBy(LINE_GAP)) {
                            for (block in line) {
                                Box(Modifier.weight(block.span.coerceIn(1, HomePage.COLUMNS).toFloat())) {
                                    PageBlockFace(block, ui, landOn, apps, actions)
                                }
                            }
                        }
                        line.firstOrNull { it.id == edit.block }?.let { block ->
                            LookPlate(block, live) { look -> actions.change(page.changed(block.id) { it.looking(look) }) }
                        }
                    }
                }
            }
            if (keys) PageKeys(game = cursor.rom != null, edit)
        }
    }
}

/** The block the cursor lands on: the first that shows [landOn], else the page's first. */
private fun landingBlock(lines: List<List<PageBlock>>, landOn: PileId?, piles: List<Pile>): String? {
    val blocks = lines.flatten()
    val showing = if (landOn == null) null else blocks.firstOrNull { block ->
        block is PageBlock.Piles && if (block.piles.isEmpty()) piles.any { it.id == landOn } else landOn in block.piles
    }
    return (showing ?: blocks.firstOrNull())?.id
}

/** What the page's rows share: whether they take the cursor, where it lands, and who hears which game it is on. */
private class PageStops(
    val live: Boolean,
    val cursor: PageCursor,
    val epoch: Int,
    val landing: String?,
    val edit: PageEdit,
    val hold: (String) -> Unit,
)

private val LocalPageStops = compositionLocalOf<PageStops?> { null }

@OptIn(ExperimentalFoundationApi::class)
private val LocalBlockBring = compositionLocalOf<BringIntoViewRequester?> { null }

@Composable
private fun PageKeys(game: Boolean, edit: PageEdit) {
    Row(
        Modifier.fillMaxWidth().height(KEYS_ROOM),
        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            edit.block != null -> {
                KeyCap("◀ ▶", stringResource(R.string.settings_hint_toggle))
                KeyCap("B", stringResource(R.string.pad_hint_back))
            }
            edit.on -> {
                KeyCap("A", stringResource(if (edit.under != null) R.string.page_edit_adjust else R.string.panel_hint_choose))
                KeyCap("B", stringResource(R.string.page_edit_done))
            }
            else -> {
                KeyCap("A", stringResource(if (game) R.string.library_play else R.string.pad_hint_confirm))
                if (game) KeyCap("Y", stringResource(R.string.library_hint_multi))
                KeyCap("B", stringResource(R.string.pad_hint_back))
            }
        }
    }
}

/**
 * The sheet's head: back up to the games, for a finger as for the pad coming up off the first line, and the way into
 * arranging the page. Arranged, it holds the way out and the page as it shipped, which asks twice.
 */
@Composable
private fun PageHead(live: Boolean, edit: PageEdit, actions: PageActions) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.fillMaxWidth().height(HANDLE_ROOM).padding(horizontal = SHEET_PAD)) {
        if (edit.on) {
            var asked by remember { mutableStateOf(false) }
            LaunchedEffect(asked) {
                if (!asked) return@LaunchedEffect
                delay(RESET_ASK_MS)
                asked = false
            }
            // With a look open the cursor stays on its lines: these two are then a finger's only.
            val stop = edit.block == null
            HeadPill(
                stringResource(if (asked) R.string.page_edit_reset_again else R.string.page_edit_reset), SettingGlyph.Refresh,
                if (asked) errorTone() else ink, live, stop, Modifier.align(Alignment.CenterStart),
            ) {
                if (asked) {
                    if (edit.block != null) edit.back()
                    actions.reset()
                }
                asked = !asked
            }
            HeadPill(stringResource(R.string.page_edit_done), SettingGlyph.Check, accentUi(), live, stop, Modifier.align(Alignment.CenterEnd), edit::end)
        } else {
            Row(
                Modifier
                    .align(Alignment.Center)
                    .pageStop(RoundedCornerShape(50), live, onClick = actions.close)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(12.dp, 7.dp)) {
                    val w = 1.8.dp.toPx()
                    drawLine(ink, Offset(0f, size.height), Offset(size.width / 2f, 0f), w, StrokeCap.Round)
                    drawLine(ink, Offset(size.width / 2f, 0f), Offset(size.width, size.height), w, StrokeCap.Round)
                }
                Text(stringResource(R.string.library_tab_all), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
            }
            HeadPill(stringResource(R.string.page_edit), SettingGlyph.Pen, ink, live, true, Modifier.align(Alignment.CenterEnd), edit::start)
        }
    }
}

@Composable
private fun HeadPill(label: String, glyph: SettingGlyph, ink: Color, enabled: Boolean, stop: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .pageStop(shape, enabled, stop, onClick)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(13.dp)) { drawSettingGlyph(glyph, ink) }
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
    }
}

/** A stop for the pad and a target for the finger, without `skyTap`'s 48 dp floor: the sheet's head is lower than that. */
@Composable
private fun Modifier.pageStop(shape: Shape, enabled: Boolean, stop: Boolean = true, onClick: () -> Unit): Modifier = this
    .controlRing(shape, enabled = enabled && stop, onActivate = onClick, ringMax = RING)
    .clip(shape)
    .tap(remember { MutableInteractionSource() }, null, enabled = enabled, onClick = onClick)

/** A block while the page is arranged: one stop, which A opens, and which says when the cursor is on it. */
private class BlockOwner : NavOwner() {
    var onActivate: () -> Unit = {}
    override fun move(dir: NavDir): Boolean = false
    override fun origin(): Rect? = if (focused) containerBounds() else null
    override fun activate(): Boolean {
        onActivate()
        return true
    }
}

/** The open block's look, under its line and brought into view with it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LookPlate(block: PageBlock, live: Boolean, onLook: (BlockLook) -> Unit) {
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(block.id) { bring.bringIntoView() }
    Box(Modifier.fillMaxWidth().bringIntoViewRequester(bring), contentAlignment = Alignment.Center) {
        LookLines(block, live, onLook, Modifier.widthIn(max = LOOK_WIDTH))
    }
}

private sealed interface PileSlot {
    val key: String

    class Of(val pile: Pile) : PileSlot {
        override val key: String get() = "pile:" + pile.id.token
    }

    class Apps(val count: Int) : PileSlot {
        override val key: String get() = "apps"
    }
}

@Composable
private fun PageBlockFace(block: PageBlock, ui: LibraryUiState, landOn: PileId?, apps: Int, actions: PageActions) {
    when (block) {
        is PageBlock.Piles -> {
            val named = block.piles
            val piles = if (named.isEmpty()) ui.piles else named.mapNotNull { id -> ui.piles.firstOrNull { it.id == id } }
            // The row of every pile ends on the apps' shelf, which opens in the home row as a pile does.
            val slots = remember(piles, named.isEmpty(), apps) {
                piles.map<Pile, PileSlot> { PileSlot.Of(it) } + listOfNotNull(PileSlot.Apps(apps).takeIf { named.isEmpty() && apps > 0 })
            }
            val open: (PileSlot) -> Unit = { slot -> if (slot is PileSlot.Of) actions.pile(slot.pile.id) else actions.apps() }
            BlockPlate(block) {
                TileRow(
                    tiles = slots,
                    key = { it.key },
                    shape = RoundedCornerShape(10.dp),
                    ring = RING,
                    spacing = CASE * block.look.size * block.look.spacing.coerceAtLeast(0f),
                    block = block.id,
                    rom = { null },
                    onOpen = open,
                    startAt = slots.indexOfFirst { it is PileSlot.Of && it.pile.id == landOn }.coerceAtLeast(0),
                ) { slot, _, drawn, _ ->
                    when (slot) {
                        is PileSlot.Of -> PileTile(slot.pile, ui.folders, block.look, drawn) { open(slot) }
                        is PileSlot.Apps -> AppsTile(slot.count, block.look, drawn) { open(slot) }
                    }
                }
            }
        }
        is PageBlock.Shelf -> {
            val held = ui.rows[block.source].orEmpty()
            val games = remember(held, block.recent) {
                if (block.recent) homeRow(held, held.size, PlayLog::lastAt) else held
            }
            var under by remember { mutableStateOf<Rom?>(null) }
            BlockPlate(block) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (block.look.names) BlockTitle(
                        when {
                            !block.recent -> pileName(block.source, ui.folders)
                            block.source == null -> stringResource(R.string.page_recent)
                            else -> stringResource(R.string.page_block_recent, pileName(block.source, ui.folders))
                        },
                        games.size,
                        under?.displayName,
                    )
                    GameRow(games, block, actions) { under = it }
                }
            }
        }
        is PageBlock.Game -> ui.shown.pinned(block.game)?.let { rom ->
            BlockPlate(block) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    GameRow(remember(rom) { listOf(rom) }, block, actions) {}
                    if (block.look.names) TileName(rom.displayName, caseWidth(rom, CASE * block.look.size) + 24.dp)
                }
            }
        }
    }
}

/**
 * The block's own plate, a recess in the sheet, or nothing at all when its look leaves it out. While the page is
 * arranged the whole block is one stop, outlined once its look is open, and none of its tiles answers a finger.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BlockPlate(block: PageBlock, content: @Composable () -> Unit) {
    val stops = LocalPageStops.current ?: return
    val edit = stops.edit
    val shape = RoundedCornerShape(18.dp)
    val fill = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
    val bring = remember { BringIntoViewRequester() }
    val open = { stops.hold(block.id); if (edit.block == block.id) edit.back() else edit.open(block.id) }
    val owner = remember { BlockOwner() }
    owner.onActivate = open
    LaunchedEffect(owner.focused) {
        edit.over(block.id, owner.focused)
        if (owner.focused) bring.bringIntoView()
    }
    Box(
        Modifier
            .bringIntoViewRequester(bring)
            .then(
                if (edit.on) Modifier.navTarget(
                    owner = owner, preferred = edit.block == null && block.id == (edit.last ?: stops.landing), enabled = stops.live && edit.block == null,
                    shape = shape, ringMax = RING, renew = edit.block == null,
                ) else Modifier
            )
            .then(if (edit.on && edit.block == block.id) Modifier.border(1.5.dp, accentUi(), shape) else Modifier)
            .then(if (block.look.plate) Modifier.clip(shape).background(fill).padding(horizontal = 12.dp, vertical = 10.dp) else Modifier.padding(vertical = 4.dp))
            .fillMaxWidth(),
    ) {
        CompositionLocalProvider(LocalBlockBring provides bring, content = content)
        if (edit.on) Box(Modifier.matchParentSize().tap(remember { MutableInteractionSource() }, null, onClick = open))
    }
}

/** The block's name and how many games it holds, then the game [under] the cursor: a spine is too narrow to read. */
@Composable
private fun BlockTitle(title: String, count: Int, under: String?) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count.toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        if (under != null) Text(under, Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accentUi(), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TileName(name: String, width: Dp, count: Int? = null) {
    Row(Modifier.widthIn(max = width), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f, fill = false), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text(count.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** A pile's name as its tile and its row show it. */
@Composable
internal fun pileName(id: PileId?, folders: List<GameFolder>): String = when (id) {
    null -> stringResource(R.string.library_tab_all)
    PileId.Favorites -> stringResource(R.string.library_tab_favorites)
    PileId.Online -> stringResource(R.string.pile_online)
    is PileId.OfConsole -> id.console.label
    is PileId.Folder -> folders.firstOrNull { it.id == id.id }?.name.orEmpty()
}

/**
 * A block's row as one stop of the pad, which walks its tiles and scrolls to the one under the cursor: on the rear
 * panel no tile ever holds the focus, and a row longer than the sheet has tiles that are not there yet.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T : Any> TileRow(
    tiles: List<T>,
    key: (T) -> Any,
    shape: Shape,
    ring: Dp,
    spacing: Dp,
    block: String,
    rom: (T) -> Rom?,
    onOpen: (T) -> Unit,
    startAt: Int = 0,
    onUnder: (T?) -> Unit = {},
    tile: @Composable (T, Int, Modifier, Boolean) -> Unit,
) {
    val stops = LocalPageStops.current ?: return
    val bring = LocalBlockBring.current
    val state = rememberLazyListState()
    var at by remember { mutableIntStateOf(startAt) }
    val index = at.coerceIn(0, (tiles.size - 1).coerceAtLeast(0))
    val owner = rememberListNavOwner(state, tiles.size, index, onSelect = { at = it }, onActivate = { tiles.getOrNull(index)?.let(onOpen) }, margin = ROW_MARGIN)
    val here = owner.focused
    val under = tiles.getOrNull(index).takeIf { here }
    LaunchedEffect(here) {
        if (!here) return@LaunchedEffect
        stops.hold(block)
        bring?.bringIntoView()
    }
    LaunchedEffect(under) {
        onUnder(under)
        if (here) stops.cursor.on(owner, under?.let(rom)) else stops.cursor.off(owner)
    }
    DisposableEffect(owner) { onDispose { stops.cursor.off(owner) } }
    LazyRow(
        Modifier.navTarget(
            // Preferred while switched off, a row would be waited for and the cursor land nowhere.
            owner = owner, preferred = stops.landing == block && !stops.edit.on, enabled = stops.live && !stops.edit.on && tiles.isNotEmpty(),
            shape = shape, ringMax = ring, renew = stops.epoch to stops.edit.on,
        ),
        state = state,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.Bottom,
    ) {
        items(tiles.size, key = { key(tiles[it]) }) { i -> tile(tiles[i], i, Modifier.navItem(owner, i), here && i == index) }
    }
}

/** A pile: its cases one behind the other, the front one whole, and its name with how many games it holds. */
@Composable
private fun PileTile(pile: Pile, folders: List<GameFolder>, look: BlockLook, drawn: Modifier, onOpen: () -> Unit) {
    val height = CASE * look.size
    val step = PILE_STEP * look.size
    val front = pile.front
    val width = (front?.let { caseWidth(it, height) } ?: height * 0.72f) + step * (PILE_DEPTH - 1)
    val shape = RoundedCornerShape(10.dp)
    Column(
        drawn
            .focusProperties { canFocus = false }
            .clip(shape)
            .tap(remember { MutableInteractionSource() }, null, onClick = onOpen)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(width, height), contentAlignment = Alignment.BottomStart) {
            if (front == null) EmptyPile(Modifier.size(height * 0.72f, height))
            pile.cases.asReversed().forEachIndexed { i, rom ->
                val depth = pile.cases.lastIndex - i
                val tall = height * (1f - PILE_SHRINK * depth) * shelfScale(rom)
                CaseFace(rom, tall, Modifier.padding(start = step * depth), shade = PILE_SHADE * depth)
            }
        }
        if (look.names) TileName(pileName(pile.id, folders), maxOf(width, PILE_NAME_ROOM), pile.count)
    }
}

@Composable
private fun EmptyPile(modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
    Canvas(modifier) {
        val w = 1.5.dp.toPx()
        val r = 6.dp.toPx()
        drawRoundRect(ink, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(
            w, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
        ))
    }
}

/** The apps' shelf among the piles: their folder's dots on a disc, and how many there are. */
@Composable
private fun AppsTile(count: Int, look: BlockLook, drawn: Modifier, onOpen: () -> Unit) {
    val height = CASE * look.size
    val disc = height * APPS_DISC
    val ink = MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(10.dp)
    Column(
        drawn
            .focusProperties { canFocus = false }
            .clip(shape)
            .tap(remember { MutableInteractionSource() }, null, onClick = onOpen)
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(disc, height), contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.size(disc)) {
                drawCircle(ink.copy(alpha = 0.1f))
                val dot = size.minDimension * 0.05f
                val step = size.minDimension * 0.17f
                for (row in -1..1) for (col in -1..1) drawCircle(ink.copy(alpha = 0.85f), dot, center + Offset(col * step, row * step))
            }
        }
        if (look.names) TileName(stringResource(R.string.panel_apps), maxOf(disc, PILE_NAME_ROOM), count)
    }
}

/** A row of games that scrolls sideways, face on or stood on their spines, as far apart or as overlapped as the block's look says. */
@Composable
private fun GameRow(games: List<Rom>, block: PageBlock, actions: PageActions, onUnder: (Rom?) -> Unit) {
    val look = block.look
    val height = CASE * look.size
    if (look.spines) {
        TileRow(
            tiles = games,
            key = { it.libraryKey },
            shape = RoundedCornerShape(SPINE_CORNER),
            ring = SPINE_RING,
            spacing = SPINE_GAP * (1f + look.spacing).coerceAtLeast(0f),
            block = block.id,
            rom = { it },
            onOpen = actions.play,
            onUnder = onUnder,
        ) { rom, _, drawn, _ -> SpineTile(rom, height, drawn, actions) }
    } else {
        TileRow(
            tiles = games,
            key = { it.libraryKey },
            shape = RoundedCornerShape(CASE_CORNER),
            ring = RING,
            spacing = 0.dp,
            block = block.id,
            rom = { it },
            onOpen = actions.play,
            onUnder = onUnder,
        ) { rom, i, drawn, under ->
            val width = caseWidth(rom, height * shelfScale(rom))
            val lead = if (i == 0) 0.dp else width * look.spacing.coerceIn(BlockLook.SPACING_MIN, BlockLook.SPACING_MAX)
            // Overlapped cases keep the first one whole: each next one lies on the one before it, and the one under
            // the cursor on both its neighbours.
            Box(Modifier.zIndex(if (under) Float.MAX_VALUE else i.toFloat()).layout { measurable, constraints ->
                val tile = measurable.measure(constraints)
                val shift = lead.roundToPx()
                layout((tile.width + shift).coerceAtLeast(0), tile.height) { tile.place(shift, 0) }
            }) { CaseTile(rom, height, drawn, actions) }
        }
    }
}

@Composable
private fun CaseTile(rom: Rom, height: Dp, drawn: Modifier, actions: PageActions) {
    val shape = RoundedCornerShape(CASE_CORNER)
    Box(
        drawn
            .focusProperties { canFocus = false }
            .clip(shape)
            .tapOrHold(remember { MutableInteractionSource() }, null, onLongClick = { actions.card(rom) }, onClick = { actions.play(rom) }),
    ) { CaseFace(rom, height * shelfScale(rom)) }
}

/** A case face on, at its console's proportions. */
@Composable
private fun CaseFace(rom: Rom, height: Dp, modifier: Modifier = Modifier, shade: Float = 0f) {
    Box(modifier.size(caseWidth(rom, height), height)) {
        CoverArt(rom, Modifier.fillMaxSize(), shape = RoundedCornerShape(CASE_CORNER), initialsSize = 16.sp)
        if (shade > 0f) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(CASE_CORNER)).background(Color.Black.copy(alpha = shade)))
    }
}

private fun caseWidth(rom: Rom, height: Dp): Dp =
    if (rom.console.usesShelfIcon) height else height * FACE_ASPECT.getValue(shelfModel(rom.console))

/** A case stood on its spine: the scan's own spine when the game has one, else its name on its cover's colour. */
@Composable
private fun SpineTile(rom: Rom, height: Dp, drawn: Modifier, actions: PageActions) {
    val context = LocalContext.current
    val tall = height * shelfScale(rom)
    val width = if (rom.console.usesShelfIcon) tall * 0.12f else tall * spineWidth(shelfModel(rom.console), 1000) / 1000f
    val shape = RoundedCornerShape(SPINE_CORNER)
    val revision by ArtworkStore.revision.collectAsStateWithLifecycle()
    val key = PageSpines.Key(rom.libraryKey, rom.displayName, shelfModel(rom.console), revision)
    val scan by androidx.compose.runtime.key(key) {
        produceState(PageSpines.known(key)) {
            if (value == null) value = PageSpines.of(context, rom, key)
        }
    }
    val tone = coverTone(rom) ?: MaterialTheme.colorScheme.surfaceVariant
    Box(
        drawn
            .focusProperties { canFocus = false }
            .size(width.coerceAtLeast(SPINE_MIN), tall)
            .clip(shape)
            .background(tone)
            .tapOrHold(remember { MutableInteractionSource() }, null, onLongClick = { actions.card(rom) }, onClick = { actions.play(rom) }),
        contentAlignment = Alignment.Center,
    ) {
        val image = scan
        if (image != null) {
            Image(remember(image) { image.asImageBitmap() }, rom.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        } else {
            Text(
                rom.displayName,
                Modifier
                    .layout { measurable, constraints ->
                        val line = measurable.measure(constraints.copy(minWidth = 0, maxWidth = (constraints.maxHeight - 8.dp.roundToPx()).coerceAtLeast(0), minHeight = 0, maxHeight = constraints.maxWidth))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            line.place((constraints.maxWidth - line.width) / 2, (constraints.maxHeight - line.height) / 2)
                        }
                    }
                    .rotate(90f),
                fontSize = 8.sp,
                lineHeight = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (tone.luminance() > 0.5f) Color.Black.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.92f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val SHEET_CORNER = 26.dp
private val SHEET_PAD = 14.dp
private val HANDLE_ROOM = 34.dp
private val KEYS_ROOM = 34.dp
private val LINE_GAP = 10.dp
private val CASE = 104.dp
private val CASE_CORNER = 3.dp
private val PILE_STEP = 15.dp
private const val PILE_SHRINK = 0.1f
private const val PILE_SHADE = 0.2f
private const val APPS_DISC = 0.72f
private val SPINE_GAP = 1.5.dp
private val SPINE_MIN = 6.dp
private val SPINE_CORNER = 1.5.dp
private val RING = 7.dp
private val SPINE_RING = 4.dp
private val ROW_MARGIN = 24.dp
private val LOOK_WIDTH = 440.dp
// A pile shrunk small keeps this much for its name.
private val PILE_NAME_ROOM = 96.dp
private const val RESET_ASK_MS = 3000L
private const val SHEET_IN_MS = 220
private const val SHEET_OUT_MS = 140
