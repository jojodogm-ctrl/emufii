package eu.emufii.app.ui.screens.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.theme.ArtScreen
import eu.emufii.app.theme.ArtSurface
import eu.emufii.app.theme.ThemeArtProject
import eu.emufii.app.ui.wallpaper.ArtPicture
import eu.emufii.app.ui.wallpaper.LocalArtScene
import eu.emufii.app.ui.wallpaper.ThemeArtBackdrop
import eu.emufii.app.ui.wallpaper.rememberArtBank
import eu.emufii.app.ui.wallpaper.rememberArtFrame
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.library.GameFolder
import eu.emufii.app.library.LastPlayed
import eu.emufii.app.library.PlayLog
import eu.emufii.app.library.Rom
import eu.emufii.app.settings.EmufiiOnline
import eu.emufii.app.ui.FrostKind
import eu.emufii.app.ui.LocalOnGlass
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.components.accented
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.nav.RING_ROOM
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.rememberListNavOwner
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.sky.RAIL_TABS
import eu.emufii.app.ui.sky.ShellTab
import eu.emufii.app.ui.sky.SkyIcon
import eu.emufii.app.ui.sky.SkyPrimaryButton
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.tapOrHold
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.liftShadow
import eu.emufii.app.ui.theme.themeColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sign

/** What the page's tiles do: a pile opens in the home row, a game plays, an app and one of Emufii's pages open, and a game held or on Y shows its card. */
internal class PageActions(
    val pile: (PileId) -> Unit,
    val play: (Rom) -> Unit,
    val card: (Rom) -> Unit,
    val app: (LauncherApp) -> Unit,
    val search: () -> Unit,
    val apps: () -> Unit,
    val tab: (ShellTab) -> Unit,
    val gameArt: () -> Unit,
    val close: () -> Unit,
    val reset: () -> Unit,
)

/** The game or the pile under the page's cursor, for Y and the keys at the page's foot: an app is neither. */
internal class PageCursor {
    var rom by mutableStateOf<Rom?>(null)
        private set
    var pile by mutableStateOf<PileId?>(null)
        private set
    /** On a picture that starts nothing: A has nothing to say. */
    var idle by mutableStateOf(false)
        private set
    private var row: Any? = null

    fun on(row: Any, rom: Rom?, pile: PileId?, idle: Boolean) {
        this.row = row
        this.rom = rom
        this.pile = pile
        this.idle = idle
    }

    fun off(row: Any) {
        if (this.row !== row) return
        this.row = null
        rom = null
        pile = null
        idle = false
    }
}

internal val PageKeys = arrayOf(NavKey.X, NavKey.Y, NavKey.Select, NavKey.R3)

internal fun pageKey(key: NavKey, page: HomePage, cursor: PageCursor, edit: PageEdit, actions: PageActions) {
    val rom = cursor.rom
    val pile = cursor.pile
    when {
        edit.on -> edit.press(key)
        edit.panel != null -> Unit
        key == NavKey.X -> edit.start(page)
        key == NavKey.Select -> actions.search()
        key == NavKey.Y && rom != null -> actions.card(rom)
        key == NavKey.Y && pile != null -> edit.open(PagePanel.Pile(pile))
    }
}

/**
 * The player's page, risen in the home row's place: its blocks line by line, each on a glass of its own, drawn the way
 * its look says, in a window of [area]. The cursor lands on [landOn], the pile the row was showing, else on the first
 * block. On the rear [panel] it is no layer of its own, that window taking no key: its rows are the panel's stops,
 * renewed at each [epoch] so a card closing over them lands the cursor back, and the screen that shows it answers B and
 * Y. [soft], the picture behind it is blurred already.
 */
@Composable
internal fun PageSheet(
    open: Boolean,
    page: HomePage,
    ui: LibraryUiState,
    landOn: PileId?,
    cursor: PageCursor,
    edit: PageEdit,
    actions: PageActions,
    area: DpSize,
    padding: PaddingValues,
    gutter: Dp,
    soft: Boolean,
    modifier: Modifier = Modifier,
    panel: Boolean = false,
    epoch: Int = 0,
) {
    LaunchedEffect(open) { if (!open) edit.end() }
    AnimatedVisibility(
        open,
        modifier.fillMaxSize(),
        enter = slideInVertically(tween(SHEET_IN_MS)) { it / 5 } + fadeIn(tween(SHEET_IN_MS)),
        exit = slideOutVertically(tween(SHEET_OUT_MS)) { it / 5 } + fadeOut(tween(SHEET_OUT_MS)),
    ) {
        if (panel) PageFace(open, page, ui, landOn, cursor, edit, actions, area, padding, gutter, soft, pad = true, epoch, panel = true)
        else NavLayer(onBack = actions.close) {
            NavBack(enabled = edit.open) { edit.back() }
            NavLanding(edit.landing)
            NavShortcut(*PageKeys) { pageKey(it, page, cursor, edit, actions) }
            val pad = LocalInputModeManager.current.inputMode == InputMode.Keyboard
            PageFace(open, page, ui, landOn, cursor, edit, actions, area, padding, gutter, soft, pad, epoch, panel = false)
        }
    }
}

@Composable
private fun PageFace(
    live: Boolean,
    page: HomePage,
    ui: LibraryUiState,
    landOn: PileId?,
    cursor: PageCursor,
    edit: PageEdit,
    actions: PageActions,
    area: DpSize,
    padding: PaddingValues,
    gutter: Dp,
    soft: Boolean,
    pad: Boolean,
    epoch: Int,
    panel: Boolean,
) {
    val apps = rememberPageApps()
    val arranged = edit.page ?: page
    val bank = rememberArtBank()
    val slots = remember(arranged, ui.rows, ui.piles, ui.shown, apps, bank, edit.on) { arranged.slots { edit.on || it.holds(ui, apps, bank) } }
    val first = remember(slots, landOn, ui.piles) { landingBlock(slots, landOn, ui.piles) }
    // The block the cursor was last on: where it comes back once a card over the page has closed.
    var held by remember { mutableStateOf<String?>(null) }
    val landing = held?.takeIf { id -> slots.any { it.block.id == id } } ?: first
    val scroll = rememberScrollState()
    val stops = remember(live, cursor, epoch, landing, edit, slots, scroll, soft) {
        PageStops(live, cursor, epoch, landing, edit, slots.filter { it.line == 0 }.map { it.block.id }, scroll, soft, actions.close) { held = it }
    }
    val room = area.height - padding.calculateTopPadding() - padding.calculateBottomPadding() - FOOT_LINE - if (edit.on) TOOLS_ROOM else 0.dp
    val heights = remember(slots, room) { lineHeights(slots, room) }
    val online = rememberOnlineNow(live, ui.shown)
    val onlineAt = remember(slots) { onlineBlock(slots) }
    KeepInSight(edit, slots, heights, scroll)
    // A line a frame: made at once, a whole page held back the first frame of its own rise.
    val last = slots.lastOrNull()?.line ?: 0
    var made by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (made < last) {
            withFrameNanos { }
            made++
        }
        made = Int.MAX_VALUE
    }
    LaunchedEffect(edit.landed) {
        if (edit.landed) return@LaunchedEffect
        repeat(LANDING_FRAMES) { withFrameNanos { } }
        edit.landed = true
    }
    CompositionLocalProvider(LocalPageStops provides stops) {
        Box(Modifier.fillMaxSize()) {
            // None of its taps goes through to the row under it: on the page's own ground, one lets go of the block in hand.
            Column(Modifier.fillMaxSize().pointerInput(edit) { detectTapGestures { if (edit.panel != null) edit.back() else if (edit.on) edit.touch(null) } }.padding(padding)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Box(Modifier.fillMaxSize().fadingScroll(scroll).padding(horizontal = gutter)) {
                        PageGrid(slots, heights, edit, pad, Modifier.heightIn(min = if (edit.on) room + TOOLS_ROOM else 0.dp)) { slot, spot ->
                            if (slot.line <= made || slot.block.id == landing) PageBlockFace(slot, spot, ui, landOn, apps, actions, online.takeIf { !edit.on && slot.block.id == onlineAt })
                        }
                    }
                    if (slots.isEmpty()) EmptyPage(stops, Modifier.align(Alignment.Center)) {
                        if (!edit.on) edit.start(page)
                        edit.open(PagePanel.Kinds)
                    }
                    val inHand = slots.firstOrNull { it.block.id == edit.at }
                    // On the side the block leaves free, unless what it shows has yet to be a block.
                    val start = inHand != null && inHand.at > 0f && inHand.at + inHand.wide >= HomePage.COLUMNS - 0.01f && edit.panel.aboutBlock
                    PageSide(edit, ui, apps, actions, start, narrow = area.width < NARROW_PAGE, live, gutter)
                }
                PageFoot(live, pad, page, slots.isEmpty(), cursor, edit, actions, Modifier.padding(start = gutter, end = gutter + FOOT_END - FOOT_START))
            }
            if (live && edit.panel == null) CompositionLocalProvider(LocalArtScene provides LocalArtScene.current.copy(visible = true)) {
                ThemeArtBackdrop(if (panel) ArtScreen.Panel else ArtScreen.Main, ArtSurface.Page, Modifier.matchParentSize())
            }
        }
    }
}

@Composable
private fun EmptyPage(stops: PageStops, modifier: Modifier, onAdd: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Column(
        modifier.widthIn(max = EMPTY_WIDTH).blockGlass(stops) { 0f }.padding(horizontal = 26.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.page_empty), fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Black, color = ink, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.page_empty_about), Modifier.padding(top = 5.dp, bottom = 15.dp),
            fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, color = ink.copy(alpha = 0.7f), textAlign = TextAlign.Center,
        )
        // A stop of its own each time the cursor lands afresh: it comes back here, not on the keys at the page's foot.
        key(stops.edit.landing) { OnGlass { SkyPrimaryButton(stringResource(R.string.page_add), onAdd, preferred = true) } }
    }
}

private val PagePanel?.aboutBlock: Boolean get() = this == PagePanel.Look || this == PagePanel.Starts || this is PagePanel.Shows && !fresh

@Composable
private fun KeepInSight(edit: PageEdit, slots: List<PageSlot>, heights: List<Dp>, scroll: ScrollState) {
    val slot = slots.firstOrNull { it.block.id == edit.at } ?: return
    val density = LocalDensity.current
    val top = remember(heights) { lineTops(heights) }[slot.line]
    val foot = top + heights[slot.line] + TOOLS_ROOM + RING_ROOM * 2
    LaunchedEffect(top, foot, scroll.viewportSize) {
        if (!edit.on || scroll.viewportSize == 0) return@LaunchedEffect
        val from = with(density) { top.roundToPx() }
        val to = with(density) { foot.roundToPx() } - scroll.viewportSize
        val at = if (scroll.value > from) from else if (scroll.value < to) minOf(to, from) else return@LaunchedEffect
        scroll.animateScrollTo(at)
    }
}

private fun PageBlock.holds(ui: LibraryUiState, apps: List<LauncherApp>, bank: ThemeArtProject): Boolean = when (this) {
    is PageBlock.Piles -> piles.isEmpty() || ui.piles.any { it.id in piles }
    is PageBlock.Shelf -> !ui.rows[source].isNullOrEmpty()
    is PageBlock.Game -> ui.shown.pinned(game) != null
    is PageBlock.Apps -> apps.isNotEmpty()
    is PageBlock.App -> apps.any { it.key == app }
    is PageBlock.Picture -> bank.asset(asset) != null
    is PageBlock.Shortcuts -> tabs(EmufiiOnline.enabled.value).isNotEmpty()
}

private fun PageBlock.Shortcuts.tabs(online: Boolean): List<ShellTab> =
    RAIL_TABS.filter { it != ShellTab.Library && (online || !it.online) && holds(it.name) }

private fun onlineBlock(slots: List<PageSlot>): String? {
    val shows = slots.filter { slot ->
        val block = slot.block
        slot.wide >= ONLINE_SPAN && block.look.names && when (block) {
            is PageBlock.Piles -> block.piles.isEmpty() || PileId.Online in block.piles
            is PageBlock.Shelf -> block.source == PileId.Online
            else -> false
        }
    }
    return (shows.firstOrNull { it.block is PageBlock.Piles } ?: shows.firstOrNull())?.block?.id
}

private fun PageBlock.height(): Dp {
    val case = CASE * look.size
    val body = when (this) {
        is PageBlock.Piles -> case * (1f + PILE_RISE) + TILE_PAD * 2 + (if (look.names && !alone) NAME_ROOM else 0.dp) + PILES_FOOT
        is PageBlock.Apps, is PageBlock.App -> case * MEDAL_SHARE + PLATE_FOOT
        is PageBlock.Shortcuts -> case * KEY_SHARE + (if (look.names) NAME_ROOM else 0.dp) + PLATE_FOOT
        else -> case + PLATE_FOOT
    }
    return body + if (look.names) PLATE_TOP + TITLE_ROOM + TITLE_GAP else PLATE_TOP
}

/** Each line as tall as its tallest block. A page nearly as tall as its [room] fills it, the rest shared between its lines. */
private fun lineHeights(slots: List<PageSlot>, room: Dp): List<Dp> {
    val own = slots.groupBy { it.line }.values.map { line -> line.maxOf { it.block.height() } }
    val spare = room - own.fold(0.dp) { sum, it -> sum + it } - BLOCK_GAP * (own.size - 1).coerceAtLeast(0)
    if (own.isEmpty() || spare <= 0.dp || spare > room * SPARE_SHARED) return own
    return own.map { it + spare / own.size }
}

/** The block the cursor lands on: the first that shows [landOn], else the page's first. */
private fun landingBlock(slots: List<PageSlot>, landOn: PileId?, piles: List<Pile>): String? {
    val blocks = slots.map { it.block }
    val showing = if (landOn == null) null else blocks.firstOrNull { block ->
        block is PageBlock.Piles && if (block.piles.isEmpty()) piles.any { it.id == landOn } else landOn in block.piles
    }
    return (showing ?: blocks.firstOrNull())?.id
}

/**
 * What the page's rows share: whether they take the cursor, where it lands, who hears which game it is on, and which
 * blocks stand on the [top] line, whose Up goes back to the games.
 */
private class PageStops(
    val live: Boolean,
    val cursor: PageCursor,
    val epoch: Int,
    val landing: String?,
    val edit: PageEdit,
    val top: List<String>,
    val scroll: ScrollState,
    val soft: Boolean,
    val close: () -> Unit,
    val hold: (String) -> Unit,
)

private val LocalPageStops = compositionLocalOf<PageStops?> { null }

@OptIn(ExperimentalFoundationApi::class)
private val LocalBlockBring = compositionLocalOf<BringIntoViewRequester?> { null }

@Composable
private fun rememberPageApps(): List<LauncherApp> {
    val context = LocalContext.current
    val apps by LauncherApps.apps.collectAsStateWithLifecycle()
    return remember(apps) {
        val recents = AppRecents.read(context).withIndex().associate { (i, key) -> key to i }
        apps.orEmpty().sortedBy { recents[it.key] ?: Int.MAX_VALUE }
    }
}

/**
 * The page's foot: the way back up to the games, the way into arranging the page, which the pad also reaches under the
 * last line, and the keys. Arranged, it says so, and holds the ways to add a block and out, and the page as it shipped,
 * which asks twice.
 */
@Composable
private fun PageFoot(live: Boolean, pad: Boolean, page: HomePage, empty: Boolean, cursor: PageCursor, edit: PageEdit, actions: PageActions, modifier: Modifier) {
    val rom = cursor.rom
    val pile = cursor.pile
    FootLine(modifier, end = {
        when {
            edit.panel != null -> {
                if (pad && edit.panel == PagePanel.Look) FootKey("◀ ▶", stringResource(R.string.page_edit_adjust), null)
                else if (pad) FootKey("A", stringResource(R.string.pad_hint_choose), null)
                FootKey("B".takeIf { pad }, stringResource(R.string.pad_hint_back), edit::back, glyph = SettingGlyph.Check)
            }
            edit.hold != null -> FootKey("B".takeIf { pad }, stringResource(R.string.rename_cancel), edit::back, glyph = SettingGlyph.Ban)
            edit.on -> {
                FootKey("Y".takeIf { pad }, stringResource(R.string.page_add), { edit.press(NavKey.Y) }, glyph = SettingGlyph.Grid, stop = live)
                FootKey("B".takeIf { pad }, stringResource(R.string.page_edit_done), edit::end, glyph = SettingGlyph.Check)
            }
            else -> {
                FootKey("X".takeIf { pad }, stringResource(R.string.page_edit), { edit.start(page) }, glyph = SettingGlyph.Pen, stop = live)
                if (pad && (rom != null || pile != null)) FootKey("Y", stringResource(R.string.library_hint_multi), { pageKey(NavKey.Y, page, cursor, edit, actions) })
                if (pad && !empty && !cursor.idle) FootKey("A", stringResource(if (rom != null) R.string.library_play else R.string.pad_hint_confirm), null)
            }
        }
    }) {
        if (edit.on) {
            FootChip(stringResource(R.string.page_editing))
            if (edit.hold == null) ResetKey(live && edit.panel == null, edit, actions.reset)
        } else FootWay(stringResource(R.string.apps_hint_games), up = true, actions.close)
    }
}

@Composable
private fun ResetKey(stop: Boolean, edit: PageEdit, onReset: () -> Unit) {
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(asked) {
        if (!asked) return@LaunchedEffect
        delay(RESET_ASK_MS)
        asked = false
    }
    FootKey(null, stringResource(if (asked) R.string.page_edit_reset_again else R.string.page_edit_reset), {
        if (asked) {
            onReset()
            edit.start(HomePage.Shipped)
        }
        asked = !asked
    }, glyph = SettingGlyph.Refresh, stop = stop)
}

private class BlockOwner(private val edit: PageEdit) : NavOwner() {
    /** Nothing of the page lies over it: Up would leave for the screen above. */
    var top = false
    override val rests: Boolean get() = false
    override fun move(dir: NavDir): Boolean = edit.step(dir) || top && dir == NavDir.Up
    override fun origin(): Rect? = containerBounds()
    override fun activate(): Boolean {
        edit.activate()
        return true
    }
}

private sealed interface PileSlot {
    val key: String

    class Of(val pile: Pile) : PileSlot {
        override val key: String get() = "pile:" + pile.id.token
    }

    data object Apps : PileSlot {
        override val key: String get() = "apps"
    }
}

@Composable
internal fun blockName(block: PageBlock, ui: LibraryUiState, apps: List<LauncherApp>): String = when (block) {
    is PageBlock.Piles -> if (block.piles.size == 1) pileName(block.piles[0], ui.folders) else stringResource(R.string.page_block_folders)
    is PageBlock.Shelf -> when {
        !block.recent -> pileName(block.source, ui.folders)
        block.source == null -> stringResource(R.string.page_recent)
        else -> stringResource(R.string.page_block_recent, pileName(block.source, ui.folders))
    }
    is PageBlock.Game -> ui.shown.pinned(block.game)?.displayName.orEmpty()
    is PageBlock.Apps -> stringResource(R.string.panel_apps)
    is PageBlock.App -> apps.firstOrNull { it.key == block.app }?.label.orEmpty()
    is PageBlock.Picture -> rememberArtBank().asset(block.asset)?.label.orEmpty()
    is PageBlock.Shortcuts -> stringResource(R.string.page_kind_shortcuts)
}

@Composable
private fun PageBlockFace(
    slot: PageSlot, spot: PageSpot, ui: LibraryUiState, landOn: PileId?, apps: List<LauncherApp>, actions: PageActions, online: OnlineNow?,
) {
    val block = slot.block
    val name = if (block is PageBlock.Game) stringResource(R.string.page_block_game) else blockName(block, ui, apps)
    val pile = (block as? PageBlock.Piles)?.takeIf { it.alone }?.let { alone -> ui.piles.firstOrNull { it.id == alone.piles[0] } }
    var under by remember { mutableStateOf<String?>(null) }
    val title: @Composable () -> Unit = {
        BlockTitle(name, pile?.count, under, one = slot.wide < 2f) {
            if (online != null) OnlinePill(online) { actions.tab(ShellTab.Sessions) }
        }
    }
    BlockPlate(block, spot, title) {
        when (block) {
            is PageBlock.Piles -> if (!block.alone) PilesRow(block, ui, landOn, apps, actions)
            else Fitted(block, { height -> pileFace(pile, height) * (1f + PILE_LEAN * 2f) }, TILE_SIDE * 2) {
                PilesRow(it.looking(it.look.copy(names = false)) as PageBlock.Piles, ui, landOn, apps, actions, titled = block.look.names)
            }
            is PageBlock.Shelf -> {
                val held = ui.rows[block.source].orEmpty()
                val hand by LastPlayed.hand.collectAsStateWithLifecycle()
                val games = remember(held, block.recent, hand) {
                    if (block.recent) startingOn(hand.sorted(held, Rom::preferenceKey, PlayLog::lastAt), held, Rom::libraryKey) else held
                }
                GameRow(games, block, actions) { under = it?.displayName }
            }
            is PageBlock.Game -> ui.shown.pinned(block.game)?.let { rom ->
                Fitted(block, { height -> if (block.look.spines) 0.dp else caseWidth(rom, height * shelfScale(rom)) }) {
                    GameRow(remember(rom) { listOf(rom) }, it, actions) { game -> under = game?.displayName }
                }
            }
            is PageBlock.Apps -> MedalRow(apps, block, actions) { under = it?.label }
            is PageBlock.App -> Fitted(block, { it * MEDAL_SHARE }) { fitted ->
                MedalRow(remember(apps, block.app) { apps.filter { it.key == block.app } }, fitted, actions) {}
            }
            is PageBlock.Picture -> PictureRow(block, ui, actions)
            is PageBlock.Shortcuts -> KeyRow(block, actions)
        }
    }
}

/** A thing alone in its block shrinks to it when its size asks for more: [wide] is its width for a case that tall, [sides] what it keeps around it at any size. */
@Composable
private fun Fitted(block: PageBlock, wide: (Dp) -> Dp, sides: Dp = 0.dp, content: @Composable (PageBlock) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = maxWidth - PLATE_SIDE * 2 - sides - 1.dp
        val own = wide(CASE * block.look.size)
        content(if (own <= room) block else block.looking(block.look.copy(size = block.look.size * (room / own))))
    }
}

@Composable
private fun MedalRow(apps: List<LauncherApp>, block: PageBlock, actions: PageActions, onUnder: (LauncherApp?) -> Unit) = TileRow(
    tiles = apps,
    key = { it.key },
    shape = CircleShape,
    ring = RING,
    spacing = CASE * block.look.size * block.look.spacing.coerceAtLeast(0f),
    block = block,
    onOpen = actions.app,
    onUnder = onUnder,
    called = if (block.look.names) null else { app -> app.label },
) { app, _, drawn, _ -> MedalTile(app, CASE * block.look.size * MEDAL_SHARE, drawn) { actions.app(app) } }

/** A picture on the page. One that starts nothing still answers: it hops. */
@Composable
private fun PictureRow(block: PageBlock.Picture, ui: LibraryUiState, actions: PageActions) {
    val asset = rememberArtBank().asset(block.asset) ?: return
    val frame = rememberArtFrame(asset) ?: return
    val rom = block.game?.let { ui.shown.pinned(it) }
    val scope = rememberCoroutineScope()
    val hop = remember { Animatable(0f) }
    val up = Motion.tween<Float>(HOP_MS)
    val down = Motion.arrival<Float>()
    val press: () -> Unit = {
        if (rom != null) actions.play(rom) else scope.launch {
            hop.animateTo(1f, up)
            hop.animateTo(0f, down)
        }
    }
    Fitted(block, { it * frame.aspect }) { fitted ->
        val height = CASE * fitted.look.size
        TileRow(
            tiles = remember(asset) { listOf(asset) },
            key = { it.id },
            shape = RoundedCornerShape(CASE_CORNER),
            ring = RING,
            spacing = 0.dp,
            block = fitted,
            rom = { rom },
            idle = rom == null,
            onOpen = { press() },
            called = if (rom == null || block.look.names) null else { _ -> rom.displayName },
        ) { _, _, drawn, _ ->
            val shape = RoundedCornerShape(CASE_CORNER)
            ArtPicture(
                asset,
                drawn
                    .size(height * frame.aspect, height)
                    .graphicsLayer { translationY = -HOP.toPx() * hop.value }
                    .then(if (frame.solid) Modifier.footShadow().clip(shape) else Modifier)
                    .focusProperties { canFocus = false }
                    .tapOrHold(remember { MutableInteractionSource() }, null, onLongClick = { if (rom != null) actions.card(rom) }, onClick = press),
                blockName(block, ui, emptyList()),
                pixels = frame.pixels,
            )
        }
    }
}

@Composable
private fun KeyRow(block: PageBlock.Shortcuts, actions: PageActions) {
    val online by EmufiiOnline.enabled.collectAsStateWithLifecycle()
    val tabs = remember(online, block.pages) { block.tabs(online) }
    val names = block.look.names
    val called = if (names) null else tabs.associateWith { stringResource(it.label) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val own = CASE * block.look.size * KEY_SHARE
        val spacing = CASE * block.look.size * block.look.spacing.coerceAtLeast(0f)
        val share = (maxWidth - PLATE_SIDE * 2 - 1.dp - spacing * (tabs.size - 1).coerceAtLeast(0)) / tabs.size.coerceAtLeast(1)
        val room = (if (names) maxOf(own, KEY_NAME_ROOM) else own).coerceAtMost(share).coerceAtLeast(KEY_MIN)
        val size = minOf(own, room)
        TileRow(
            tiles = tabs,
            key = { it.name },
            shape = CircleShape,
            ring = RING,
            spacing = spacing,
            block = block,
            onOpen = actions.tab,
            named = names,
            called = called?.let { all -> all::getValue },
            centred = true,
        ) { tab, _, drawn, lit ->
            val label = stringResource(tab.label)
            Column(
                drawn
                    .width(room)
                    .semantics { contentDescription = label }
                    .focusProperties { canFocus = false }
                    .tap(remember { MutableInteractionSource() }, null) { actions.tab(tab) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(size).risen(lit && names).liftShadow(CircleShape, 3.dp, LocalEmufiiDarkTheme.current).background(raisedInk(), CircleShape),
                    Alignment.Center,
                ) {
                    SkyIcon(tab.glyph, if (lit) accentUi() else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f), size = size * 0.5f)
                }
                if (names) TileName(label, room, lit = lit, small = room < KEY_NAME_SMALL)
            }
        }
    }
}

@Composable
private fun PilesRow(block: PageBlock.Piles, ui: LibraryUiState, landOn: PileId?, apps: List<LauncherApp>, actions: PageActions, titled: Boolean = false) {
    val named = block.piles
    val piles = if (named.isEmpty()) ui.piles else named.mapNotNull { id -> ui.piles.firstOrNull { it.id == id } }
    val slots = remember(piles, named.isEmpty(), apps.isEmpty()) {
        piles.map<Pile, PileSlot> { PileSlot.Of(it) } + listOfNotNull(PileSlot.Apps.takeIf { named.isEmpty() && apps.isNotEmpty() })
    }
    val open: (PileSlot) -> Unit = { slot -> if (slot is PileSlot.Of) actions.pile(slot.pile.id) else actions.apps() }
    val called = if (block.look.names || titled) null else slots.associate { slot ->
        slot.key to if (slot is PileSlot.Of) pileName(slot.pile.id, ui.folders) else stringResource(R.string.panel_apps)
    }
    TileRow(
        tiles = slots,
        key = { it.key },
        shape = RoundedCornerShape(10.dp),
        ring = RING,
        spacing = CASE * block.look.size * block.look.spacing.coerceAtLeast(0f),
        block = block,
        onOpen = open,
        pile = { (it as? PileSlot.Of)?.pile?.id },
        startAt = slots.indexOfFirst { it is PileSlot.Of && it.pile.id == landOn }.coerceAtLeast(0),
        named = block.look.names,
        called = called?.let { names -> { slot -> names.getValue(slot.key) } },
    ) { slot, _, drawn, lit ->
        when (slot) {
            is PileSlot.Of -> PileTile(slot.pile, ui.folders, block.look, drawn, lit) { open(slot) }
            is PileSlot.Apps -> AppsTile(apps, block.look, drawn, lit) { open(slot) }
        }
    }
}

/**
 * The block's own glass, or nothing at all when its look leaves it out: its name over what it holds. While the page is
 * arranged the whole block is one stop, and none of its tiles answers a finger.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BlockPlate(block: PageBlock, spot: PageSpot, title: @Composable () -> Unit, content: @Composable () -> Unit) {
    val stops = LocalPageStops.current ?: return
    val edit = stops.edit
    val bring = remember { BringIntoViewRequester() }
    val owner = remember(edit) { BlockOwner(edit) }
    owner.top = block.id in stops.top
    val under = remember { booleanArrayOf(false) }
    LaunchedEffect(owner.focused, edit.landed) {
        if (!edit.on || !edit.landed || !owner.focused && !under[0]) return@LaunchedEffect
        under[0] = owner.focused
        edit.over(block.id, owner.focused)
        if (owner.focused) stops.hold(block.id)
    }
    Box(
        Modifier
            .bringIntoViewRequester(bring)
            .then(
                if (edit.on) Modifier.navTarget(
                    owner = owner, preferred = edit.panel == null && block.id == (edit.at ?: stops.landing), enabled = stops.live && edit.panel == null,
                    shape = BlockShape, ringMax = RING, renew = edit.panel == null, focusIndicator = { Modifier },
                ) else Modifier
            )
            .then(if (block.look.plate) Modifier.blockGlass(stops) { stops.scroll.value + spot.moved() } else Modifier)
            .then(if (edit.on) Modifier.dotsUnder(spot) else Modifier),
    ) {
        CompositionLocalProvider(LocalBlockBring provides bring, LocalOnGlass provides block.look.plate) {
            Column(Modifier.fillMaxSize().padding(top = PLATE_TOP)) {
                if (block.look.names) title()
                val foot = block.look.names || !block.look.plate
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = if (foot) Alignment.BottomStart else Alignment.CenterStart) { content() }
            }
        }
        if (edit.on) Box(Modifier.matchParentSize().focusProperties { canFocus = false }.tap(remember { MutableInteractionSource() }, null) { edit.touch(block.id) })
    }
}

@Composable
private fun Modifier.blockGlass(stops: PageStops, moved: () -> Float): Modifier = blockGlass(stops.soft, moved)

/** Over a picture [soft] already, nothing is blurred twice; [moved] is what carries the plate over it. */
@Composable
internal fun Modifier.blockGlass(soft: Boolean, moved: () -> Float): Modifier {
    val frost = frost(SurfaceNames.CARD, FrostKind.Block) ?: return glass(BlockShape, BLOCK_LIFT, kind = FrostKind.Block)
    return liftShadow(BlockShape, BLOCK_LIFT, LocalEmufiiDarkTheme.current)
        .frostFace(if (soft) frost.still() else frost, BlockShape, moved = moved)
}

/**
 * The block's name and how many games it holds, then what is [under] the cursor, a spine being too narrow to read, or
 * [aside] while nothing is. A block [one] thing wide has room for one name at a time.
 */
@Composable
private fun BlockTitle(title: String, count: Int?, under: String?, one: Boolean, aside: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = PLATE_SIDE).height(TITLE_ROOM)) {
        val tight = one && maxWidth < COUNTED
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            if (under == null || !one) Text(
                title.uppercase(), if (one) Modifier.weight(1f, fill = false) else Modifier,
                autoSize = TextAutoSize.StepBased(minFontSize = 7.5.sp, maxFontSize = 9.5.sp, stepSize = 0.25.sp),
                lineHeight = 12.sp, letterSpacing = if (tight) 0.02.em else 0.126.em, fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (count != null && !tight) Text(
                count.toString(), fontSize = 9.5.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), maxLines = 1,
            )
            if (under != null) Text(
                under, Modifier.weight(1f), fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold,
                color = accentUi(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            ) else aside()
        }
    }
}

@Composable
private fun OnlinePill(now: OnlineNow, onOpen: () -> Unit) {
    val ink = toolInk()
    val edge = if (LocalEmufiiDarkTheme.current) Modifier.border(1.dp, ink.copy(alpha = 0.16f), CircleShape) else Modifier
    val dot = themeColor("library.page.online", 0xFF2FD3A6)
    Row(
        Modifier
            .wrapContentHeight(unbounded = true)
            .height(ONLINE_PILL)
            .clip(CircleShape)
            .background(toolFloor())
            .then(edge)
            .focusProperties { canFocus = false }
            .tap(remember { MutableInteractionSource() }, null, onClick = onOpen)
            .padding(start = 7.dp, end = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).background(dot.copy(alpha = 0.28f), CircleShape), Alignment.Center) { Box(Modifier.size(5.5.dp).background(dot, CircleShape)) }
        Text(
            accented(pluralStringResource(R.plurals.page_online_now, now.players, now.players, now.rom.displayName), ink),
            fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, color = ink.copy(alpha = 0.88f), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TileName(name: String, width: Dp, count: Int? = null, lit: Boolean = false, small: Boolean = false) {
    val on by animateFloatAsState(if (lit) 1f else 0f, tween(LIT_MS), label = "name-lit")
    val pill = raisedInk()
    val accent = accentUi()
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .widthIn(max = width)
            .height(NAME_ROOM)
            .drawBehind {
                if (on == 0f) return@drawBehind
                val reach = (if (count == null) NAME_REACH else TILE_SIDE).toPx()
                val end = (if (count == null) NAME_REACH else 0.dp).toPx()
                val tall = NAME_PILL.toPx()
                val top = (size.height - tall) / 2f
                val box = Size(size.width + reach + end, tall)
                drawRoundRect(Color.Black.copy(alpha = 0.12f * on), Offset(-reach, top + 1.dp.toPx()), box, CornerRadius(tall / 2f))
                drawRoundRect(pill, Offset(-reach, top), box, CornerRadius(tall / 2f), alpha = on)
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name, Modifier.weight(1f, fill = false), fontSize = if (small) 10.sp else 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
            color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (count != null) Text(
            count.toString(),
            Modifier
                .padding(start = 2.dp, end = 2.dp)
                .drawBehind { if (on > 0f) drawRoundRect(accent.copy(alpha = 0.17f), cornerRadius = CornerRadius(size.height / 2f), alpha = on) }
                .padding(horizontal = 4.5.dp),
            fontSize = 10.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = lerp(ink.copy(alpha = 0.66f), accent, on), maxLines = 1,
        )
    }
}

@Composable
private fun Modifier.risen(lit: Boolean): Modifier {
    val up = animateFloatAsState(if (lit) 1f else 0f, tween(LIT_MS), label = "tile-lit")
    return graphicsLayer {
        transformOrigin = TransformOrigin(0.5f, 1f)
        scaleX = 1f + LIT_RISE * up.value
        scaleY = 1f + LIT_RISE * up.value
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
 * panel no tile ever holds the focus, and a row longer than the block has tiles that are not there yet. It runs to the
 * plate's edges and fades there. The tiles of a [named] row show the cursor themselves, on their name; where the block
 * shows none, the cursor says what the tile under it is [called].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T : Any> TileRow(
    tiles: List<T>,
    key: (T) -> Any,
    shape: Shape,
    ring: Dp,
    spacing: Dp,
    block: PageBlock,
    onOpen: (T) -> Unit,
    startAt: Int = 0,
    rom: (T) -> Rom? = { null },
    pile: (T) -> PileId? = { null },
    idle: Boolean = false,
    onUnder: (T?) -> Unit = {},
    named: Boolean = false,
    called: ((T) -> String)? = null,
    centred: Boolean = block.alone,
    tile: @Composable (T, Int, Modifier, Boolean) -> Unit,
) {
    val stops = LocalPageStops.current ?: return
    val bring = LocalBlockBring.current
    val state = rememberLazyListState()
    var at by remember { mutableIntStateOf(startAt) }
    val index = at.coerceIn(0, (tiles.size - 1).coerceAtLeast(0))
    val owner = rememberListNavOwner(
        state, tiles.size, index, onSelect = { at = it }, onActivate = { tiles.getOrNull(index)?.let(onOpen) }, margin = ROW_MARGIN,
        rests = false,
        hold = { dir -> dir == NavDir.Up && block.id in stops.top && run { stops.close(); true } },
    )
    val here = owner.focused
    val under = tiles.getOrNull(index).takeIf { here }
    LaunchedEffect(here) {
        if (!here) return@LaunchedEffect
        stops.hold(block.id)
        bring?.bringIntoView()
    }
    LaunchedEffect(under, idle) {
        onUnder(under)
        if (here) stops.cursor.on(owner, under?.let(rom), under?.let(pile), idle) else stops.cursor.off(owner)
    }
    DisposableEffect(owner) { onDispose { stops.cursor.off(owner) } }
    LazyRow(
        Modifier
            .fillMaxWidth()
            .rowEdges(state)
            .navTarget(
                // Preferred while switched off, a row would be waited for and the cursor land nowhere.
                owner = owner, preferred = stops.landing == block.id && !stops.edit.open, enabled = stops.live && !stops.edit.open && tiles.isNotEmpty(),
                shape = shape, ringMax = ring, renew = stops.epoch to stops.edit.open, name = called?.let { under?.let(it) },
                focusIndicator = if (named) { _ -> Modifier } else null,
            ),
        state = state,
        // The plate's foot is the row's: a case's shadow falls there, and the row draws nothing past its own edges.
        contentPadding = PaddingValues(start = PLATE_SIDE, end = PLATE_SIDE, bottom = if (block is PageBlock.Piles) PILES_FOOT else PLATE_FOOT),
        horizontalArrangement = if (centred) Arrangement.spacedBy(spacing, Alignment.CenterHorizontally) else Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.Bottom,
    ) {
        items(tiles.size, key = { key(tiles[it]) }) { i -> tile(tiles[i], i, Modifier.navItem(owner, i), here && i == index) }
    }
}

@Composable
private fun Modifier.rowEdges(state: LazyListState): Modifier {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    val before = animateFloatAsState(if (state.canScrollBackward) 1f else 0f, tween(EDGE_MS), label = "row-before")
    val after = animateFloatAsState(if (state.canScrollForward) 1f else 0f, tween(EDGE_MS), label = "row-after")
    return this
        .graphicsLayer { compositingStrategy = if (before.value > 0f || after.value > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
        .drawWithContent {
            drawContent()
            val reach = EDGE_REACH.toPx()
            if (before.value > 0f) drawRect(
                Brush.horizontalGradient(listOf(Color.Black.copy(alpha = before.value), Color.Transparent), endX = reach),
                size = Size(reach, size.height), blendMode = BlendMode.DstOut,
            )
            if (after.value <= 0f) return@drawWithContent
            drawRect(
                Brush.horizontalGradient(0f to Color.Transparent, 0.7f to Color.Black.copy(alpha = 0.94f * after.value), 1f to Color.Black.copy(alpha = after.value), startX = size.width - reach, endX = size.width),
                topLeft = Offset(size.width - reach, 0f), size = Size(reach, size.height), blendMode = BlendMode.DstOut,
            )
            val dx = 3.dp.toPx()
            val tip = Offset(size.width - 9.dp.toPx(), size.height / 2f)
            val line = 2.2.dp.toPx()
            val tint = ink.copy(alpha = ink.alpha * after.value)
            drawLine(tint, tip + Offset(-dx, -dx * 1.7f), tip, line, StrokeCap.Round)
            drawLine(tint, tip, tip + Offset(-dx, dx * 1.7f), line, StrokeCap.Round)
        }
}

@Composable
private fun PileTile(pile: Pile, folders: List<GameFolder>, look: BlockLook, drawn: Modifier, lit: Boolean, onOpen: () -> Unit) {
    val height = CASE * look.size
    val front = pile.front
    val face = pileFace(pile, height)
    val shape = RoundedCornerShape(10.dp)
    Column(
        drawn
            .focusProperties { canFocus = false }
            .clip(shape)
            .tap(remember { MutableInteractionSource() }, null, onClick = onOpen)
            .padding(horizontal = TILE_SIDE, vertical = TILE_PAD),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(face * (1f + PILE_LEAN * 2f), height * (1f + PILE_RISE)).risen(lit && look.names), contentAlignment = Alignment.BottomCenter) {
            if (front == null) EmptyPile(Modifier.size(face, height))
            Box(Modifier.size(face, height).footShadow())
            pile.cases.asReversed().forEachIndexed { i, rom ->
                val behind = PileBehind.getOrNull(pile.cases.lastIndex - i - 1)
                if (behind == null || front == null) {
                    CaseFace(rom, height * shelfScale(rom))
                    return@forEachIndexed
                }
                // Whatever its console, as tall as the front one and no wider: a small case would not show behind it.
                val tall = height * maxOf(shelfScale(rom), shelfScale(front)) * behind.size
                val wide = caseWidth(rom, tall)
                val fit = minOf(1f, face / wide)
                CaseFace(
                    rom, tall * fit,
                    Modifier.graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        translationX = face.toPx() * behind.aside + (face * behind.size - wide * fit).toPx().coerceAtLeast(0f) / 2f * sign(behind.aside)
                        translationY = -height.toPx() * behind.up
                        rotationZ = behind.lean
                    },
                    shade = behind.shade,
                )
            }
        }
        if (look.names) TileName(pileName(pile.id, folders), maxOf(face, PILE_NAME_ROOM), pile.count, lit)
    }
}

private fun pileFace(pile: Pile?, height: Dp): Dp = pile?.front?.let { caseWidth(it, height * shelfScale(it)) } ?: (height * 0.72f)

/** How a case behind a pile's front one stands, in shares of the front one's size. */
private class Behind(val aside: Float, val up: Float, val lean: Float, val size: Float, val shade: Float)

private val PileBehind = listOf(Behind(-0.062f, 0.072f, -2.6f, 0.955f, 0.07f), Behind(0.07f, 0.112f, 3.1f, 0.93f, 0.13f))

@Composable
private fun EmptyPile(modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
    Canvas(modifier) {
        val w = 1.5.dp.toPx()
        val r = 6.dp.toPx()
        drawRoundRect(ink, cornerRadius = CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(
            w, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
        ))
    }
}

/** The apps' shelf among the piles: their medals one behind the other, the last opened in front. */
@Composable
private fun AppsTile(apps: List<LauncherApp>, look: BlockLook, drawn: Modifier, lit: Boolean, onOpen: () -> Unit) {
    val height = CASE * look.size
    val coin = height * MEDAL_SHARE
    val step = MEDAL_STEP * look.size
    Column(
        drawn
            .focusProperties { canFocus = false }
            .clip(RoundedCornerShape(10.dp))
            .tap(remember { MutableInteractionSource() }, null, onClick = onOpen)
            .padding(horizontal = TILE_SIDE, vertical = TILE_PAD),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(coin + step * 2, height).risen(lit && look.names), contentAlignment = Alignment.BottomStart) {
            for (i in 2 downTo 0) Medal(apps.firstOrNull()?.icon.takeIf { i == 0 }, coin, Modifier.padding(start = step * i))
        }
        if (look.names) TileName(stringResource(R.string.panel_apps), maxOf(coin, PILE_NAME_ROOM), apps.size, lit)
    }
}

@Composable
private fun MedalTile(app: LauncherApp, size: Dp, drawn: Modifier, onOpen: () -> Unit) {
    Box(
        drawn
            .semantics { contentDescription = app.label }
            .focusProperties { canFocus = false }
            .tap(remember { MutableInteractionSource() }, null, onClick = onOpen),
    ) { Medal(app.icon, size) }
}

/** A row of games that scrolls sideways, face on or stood on their spines, as far apart or as overlapped as the block's look says. */
@Composable
private fun GameRow(games: List<Rom>, block: PageBlock, actions: PageActions, onUnder: (Rom?) -> Unit) {
    val look = block.look
    val height = CASE * look.size
    val called: ((Rom) -> String)? = if (look.names) null else { rom -> rom.displayName }
    if (look.spines) {
        TileRow(
            tiles = games,
            key = { it.libraryKey },
            shape = RoundedCornerShape(SPINE_CORNER),
            ring = SPINE_RING,
            spacing = SPINE_GAP * (1f + look.spacing).coerceAtLeast(0f),
            block = block,
            rom = { it },
            onOpen = actions.play,
            onUnder = onUnder,
            called = called,
        ) { rom, _, drawn, _ -> SpineTile(rom, height, drawn, actions) }
    } else {
        TileRow(
            tiles = games,
            key = { it.libraryKey },
            shape = RoundedCornerShape(CASE_CORNER),
            ring = RING,
            spacing = 0.dp,
            block = block,
            rom = { it },
            onOpen = actions.play,
            onUnder = onUnder,
            called = called,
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
            .footShadow()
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
            .footShadow(1.dp)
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

private val BlockShape = RoundedCornerShape(BLOCK_CORNER)
private val BLOCK_LIFT = 2.dp
/** How much of its room a page may leave empty and still be stretched to fill it. */
private const val SPARE_SHARED = 0.25f
private val PLATE_SIDE = 12.dp
private val PLATE_TOP = 7.dp
private val PLATE_FOOT = 12.dp
private val PILES_FOOT = 3.dp
private val TITLE_ROOM = 15.dp
private val TITLE_GAP = 5.dp
private val TILE_PAD = 4.dp
private val TILE_SIDE = 6.dp
private val NAME_ROOM = 19.dp
private val NAME_PILL = 17.dp
private val NAME_REACH = 7.dp
private const val LIT_RISE = 0.05f
private const val LIT_MS = 130
private val HOP = 11.dp
private const val HOP_MS = 110
private val ONLINE_PILL = 18.dp
/** A title with less room than this keeps it all for the name. */
private val COUNTED = 72.dp
/** Under this many columns a block's title has no room for how many are playing. */
private const val ONLINE_SPAN = 3f
private val CASE = 104.dp
private val CASE_CORNER = 3.dp
/** The room the cases behind a pile's front one lean into, over it and on either side, in shares of its size. */
private const val PILE_RISE = 0.09f
private const val PILE_LEAN = 0.12f
private const val MEDAL_SHARE = 0.86f
private const val KEY_SHARE = 0.6f
private val KEY_NAME_ROOM = 70.dp
private val KEY_NAME_SMALL = 58.dp
private val KEY_MIN = 40.dp
/** Under this wide a page's column has no room for one case. */
private val NARROW_PAGE = 640.dp
private val EMPTY_WIDTH = 330.dp
private val MEDAL_STEP = 7.dp
private val SPINE_GAP = 1.5.dp
private val SPINE_MIN = 6.dp
private val SPINE_CORNER = 1.5.dp
private val RING = 7.dp
private val SPINE_RING = 4.dp
private val ROW_MARGIN = 24.dp
private val EDGE_REACH = 34.dp
private const val EDGE_MS = 160
// A pile shrunk small keeps this much for its name.
private val PILE_NAME_ROOM = 108.dp
private const val RESET_ASK_MS = 3000L
private const val LANDING_FRAMES = 6
private const val SHEET_IN_MS = 220
private const val SHEET_OUT_MS = 140
