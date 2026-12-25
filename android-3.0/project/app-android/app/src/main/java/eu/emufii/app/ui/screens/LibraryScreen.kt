package eu.emufii.app.ui.screens


import eu.emufii.app.ui.components.fadingScroll
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.animateContentSize
import eu.emufii.app.ui.screens.library.alignment
import eu.emufii.app.ui.screens.library.playSelectionJingles
import eu.emufii.app.ui.screens.library.LibraryTab
import eu.emufii.app.ui.screens.library.pile
import eu.emufii.app.ui.screens.library.NeighborJingle
import eu.emufii.app.ui.screens.library.jingleBrowseDelay
import eu.emufii.app.ui.screens.library.canPrecomputeJingle
import eu.emufii.app.ui.screens.library.jingleNeighbors
import eu.emufii.app.ui.screens.library.mediaStreamAudible
import eu.emufii.app.ui.screens.library.sameJingle
import eu.emufii.app.ui.screens.library.CaseZoom
import eu.emufii.app.ui.screens.library.ShelfFinger
import eu.emufii.app.ui.components.Leaving
import androidx.compose.runtime.setValue
import eu.emufii.app.ui.PopupClock
import eu.emufii.app.ui.rememberOptionsClock
import eu.emufii.app.ui.rememberPopupClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import android.net.Uri
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.AddGameSheet
import eu.emufii.app.ui.screens.library.FOOT_END
import eu.emufii.app.ui.screens.library.FOOT_LINE
import eu.emufii.app.ui.screens.library.FOOT_START
import eu.emufii.app.ui.screens.library.FootChip
import eu.emufii.app.ui.screens.library.FootKey
import eu.emufii.app.ui.screens.library.FootLine
import eu.emufii.app.ui.screens.library.FootVeil
import eu.emufii.app.ui.screens.library.FootWay
import eu.emufii.app.ui.sky.HomePictureFace
import eu.emufii.app.ui.sky.HomePictureVeil
import eu.emufii.app.ui.sky.homePicture
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.Teal
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import eu.emufii.app.ui.theme.PillShape
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.zIndex
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import eu.emufii.app.R
import eu.emufii.app.artwork.GameJingles
import eu.emufii.app.artwork.rememberTileArt
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.compat.LocalCompatDb
import eu.emufii.app.library.LibraryLayout
import eu.emufii.app.library.LibrarySort
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.profile.Profile
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.LocalCardRom
import eu.emufii.app.ui.LocalSharedMotion
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.PageArt
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.components.AddGamesChip
import eu.emufii.app.ui.components.BankSeam
import eu.emufii.app.ui.components.FolderMark
import eu.emufii.app.ui.components.HideRomDialog
import eu.emufii.app.ui.components.IconPickerDialog
import eu.emufii.app.ui.components.RenameRomDialog
import eu.emufii.app.ui.components.SearchChip
import eu.emufii.app.ui.components.SearchField
import eu.emufii.app.ui.components.STACKED_CONSOLES
import eu.emufii.app.ui.components.ToolBank
import eu.emufii.app.ui.components.ViewChip
import eu.emufii.app.ui.components.drawFolderGlyph
import eu.emufii.app.ui.components.drawImageGlyph
import eu.emufii.app.ui.components.drawLayoutGlyph
import eu.emufii.app.ui.components.drawSortGlyph
import eu.emufii.app.ui.components.labelRes
import eu.emufii.app.ui.components.physicalMediaWebViewAvailable
import eu.emufii.app.ui.components.rememberPhysicalGameLaunch
import eu.emufii.app.ui.dual.DualPanel
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavBumpers
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.riseIn
import eu.emufii.app.ui.screens.library.CardPage
import eu.emufii.app.ui.screens.library.GameCardActions
import eu.emufii.app.ui.screens.library.ADD_KEY
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.screens.library.GameCardFaces
import eu.emufii.app.ui.screens.library.GameCardMultiplayer
import eu.emufii.app.ui.screens.library.GameCardSheet
import eu.emufii.app.library.LastPlayed
import eu.emufii.app.ui.screens.library.CarouselOptionsCard
import eu.emufii.app.ui.screens.library.rememberGameCardMultiplayer
import eu.emufii.app.secondscreen.PanelLent
import eu.emufii.app.secondscreen.appDisplayId
import eu.emufii.app.secondscreen.panelDisplayId
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.theme.ThemeStore
import eu.emufii.app.ui.dual.PanelStage
import eu.emufii.app.ui.screens.library.openApp
import eu.emufii.app.ui.screens.library.openAppInfo
import eu.emufii.app.ui.screens.library.AppMenuFace
import eu.emufii.app.ui.screens.library.AppsRayon
import eu.emufii.app.ui.screens.library.rememberRounds
import eu.emufii.app.ui.screens.library.rememberShelfSwap
import eu.emufii.app.ui.screens.library.CollectionActions
import eu.emufii.app.ui.screens.library.ShelfHints
import eu.emufii.app.ui.screens.library.ShelfRoom
import eu.emufii.app.ui.screens.library.usesShelfIcon
import eu.emufii.app.ui.screens.library.roomWallIsOpaque
import eu.emufii.app.ui.screens.library.coverTone
import eu.emufii.app.ui.screens.library.ConsoleStripTabs
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.screens.library.CoverGrid
import eu.emufii.app.ui.screens.library.CoverList
import eu.emufii.app.ui.screens.library.HeroBackdrop
import eu.emufii.app.ui.screens.library.HeroLogo
import eu.emufii.app.ui.screens.library.WindowBleed
import eu.emufii.app.ui.screens.library.KeyCap
import eu.emufii.app.ui.screens.library.LauncherApp
import eu.emufii.app.ui.screens.library.LibraryFriend
import eu.emufii.app.ui.screens.library.LibraryUiState
import eu.emufii.app.ui.screens.library.MenuEntry
import eu.emufii.app.ui.screens.library.MenuSheet
import eu.emufii.app.ui.screens.library.Shelf
import eu.emufii.app.ui.screens.library.ShelfEntry
import eu.emufii.app.ui.screens.library.TileAction
import eu.emufii.app.ui.screens.library.drawLensGlyph
import eu.emufii.app.ui.screens.library.launchSolo
import eu.emufii.app.ui.screens.library.DsSoloDialog
import eu.emufii.app.ui.screens.library.LibraryScreenState
import eu.emufii.app.ui.screens.library.Hold
import eu.emufii.app.ui.screens.library.RowArranging
import eu.emufii.app.ui.screens.library.RowEdit
import eu.emufii.app.ui.screens.library.RowEditKeys
import eu.emufii.app.ui.screens.library.RowPanel
import eu.emufii.app.ui.screens.library.RowSide
import eu.emufii.app.ui.screens.library.StoredMeasures
import eu.emufii.app.ui.screens.library.tabOrder
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.sky.LocalShellNavigation
import eu.emufii.app.ui.sky.LocalShellPadding
import eu.emufii.app.ui.sky.LocalSky
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.NavStyle
import eu.emufii.app.ui.sky.RAIL_GAP
import eu.emufii.app.ui.sky.STATUS_BOX_WIDTH
import eu.emufii.app.ui.sky.SkyCoverEffect
import eu.emufii.app.ui.sky.SkyGhostButton
import eu.emufii.app.ui.sky.SkyPrimaryButton
import eu.emufii.app.ui.sky.SkyTint
import eu.emufii.app.ui.sky.SkyTintEffect
import eu.emufii.app.ui.sky.labelPlate
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Spacing
import eu.emufii.app.ui.theme.themeBlock
import eu.emufii.app.ui.theme.plate
import eu.emufii.app.ui.wallpaper.LibraryWallpaper
import eu.emufii.app.ui.wallpaper.SingleScreenWallpaper
import eu.emufii.app.ui.wallpaper.ThemeArtBackdrop
import eu.emufii.app.theme.ArtScreen
import eu.emufii.app.theme.ArtSurface
import eu.emufii.app.ui.wallpaper.ArtScene
import eu.emufii.app.ui.wallpaper.SceneInput
import eu.emufii.app.ui.wallpaper.sceneInput
import eu.emufii.app.ui.wallpaper.LocalArtScene
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface OpenMenu {
    data class Game(val rom: Rom) : OpenMenu
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun LibraryScreen(
    state: LibraryScreenState,
    profile: Profile,
    onlineFriends: Int = 0,
    pendingRequests: Int = 0,
    onOpenFriends: () -> Unit,
    onOpenFinder: () -> Unit,
    onCreate: (Rom, private: Boolean) -> Unit,
    onCreateNsmbBeta: (Rom) -> Unit,
    onJoinWith: (Rom) -> Unit,
    onPlayPublic: suspend (Rom) -> Boolean,
    onTab: (eu.emufii.app.ui.sky.ShellTab) -> Unit,
    onFolderPicked: (Uri) -> Unit,
    active: Boolean,
    musicReturnVisit: Long?,
    friends: List<LibraryFriend> = emptyList(),
) {
    val compatDb = LocalCompatDb.current
    LaunchedEffect(compatDb) { state.setCompat(compatDb) }
    val library by state.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val settings = remember(context) { SettingsStore.get(context) }
    val dual = dualScreen()
    val stageLayout = library.layout == LibraryLayout.CAROUSEL || dual
    val rowEdit = remember {
        RowEdit<ShelfEntry>(StoredMeasures(settings)) { row, opening, at ->
            val rom = row[at].rom
            if (at < opening) LastPlayed.place(row.take(opening).map { it.place }) else if (rom != null) {
                if (settings.librarySort.value != LibrarySort.MANUAL) Notices.info(context.getString(R.string.row_by_hand))
                state.place(rom, after = row.getOrNull(at - 1)?.takeIf { at > opening }?.rom, before = row.getOrNull(at + 1)?.rom)
            }
        }
    }
    val carried = rowEdit.row
    // The apps opened lately stand on the carousel alone: a grid and a list are the games'.
    val ui = remember(library, stageLayout, state.typed, carried) {
        library.copy(
            typed = state.typed,
            row = if (stageLayout) carried ?: library.row else library.games.map(ShelfEntry::Game),
            games = carried?.mapNotNull { it.rom } ?: library.games,
        )
    }
    LaunchedEffect(library.row) { rowEdit.settled() }
    LaunchedEffect(active, ui.tab, ui.searchOpen) { rowEdit.end() }
    LaunchedEffect(rowEdit.on) { if (rowEdit.on) Nav.landOnPage() }

    // The library's files are read for their identity only while it is in front: never under a game or another page.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        eu.emufii.app.library.DumpCheck.allowed = true
        onPauseOrDispose { eu.emufii.app.library.DumpCheck.allowed = false }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) onFolderPicked(uri)
    }

    // The selection is a game, not a slot: switching consoles keeps it when the game is still shown.
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectionIndices = remember(ui.row) {
        buildMap<String, Int>(ui.row.size) {
            ui.row.forEachIndexed { i, entry ->
                putIfAbsent(entry.key, i)
                entry.rom?.versions?.forEach { putIfAbsent(it.libraryKey, i) }
            }
        }
    }
    val index = when {
        rowEdit.hold == Hold.Size && ui.opening > 0 -> ui.opening - 1
        selectedKey == ADD_KEY -> ui.row.size
        // On a game: an app opened after it stands before it, read a moment later.
        else -> selectionIndices[selectedKey] ?: ui.row.indexOfFirst { it.rom != null }.coerceAtLeast(0)
    }
    val gameIndex = remember(ui.row, index) { ui.row.take(index).count { it.rom != null } }
    if (eu.emufii.app.ui.SplashGate.pending && ui.games.isNotEmpty()) {
        LaunchedEffect(ui.games, gameIndex) {
            eu.emufii.app.artwork.ArtworkPreload.openingShelf(ui.games, gameIndex)
        }
    }
    var browseDirection by remember(ui.tab) { mutableIntStateOf(1) }
    var quietLanding by remember(musicReturnVisit) { mutableStateOf(musicReturnVisit != null) }
    var requestedTab by remember(musicReturnVisit) { mutableStateOf<LibraryTab?>(null) }
    fun browseTab(tab: LibraryTab) {
        if (quietLanding) requestedTab = tab.takeIf { it != ui.tab }
        state.showTab(tab)
    }
    if (quietLanding && ui.tab == requestedTab) {
        androidx.compose.runtime.SideEffect { quietLanding = false }
    }
    val select: (Int) -> Unit = { i ->
        if (i != index) quietLanding = false
        if (rowEdit.hold == Hold.Move) rowEdit.carry(i) else {
            if (i != index && i in ui.row.indices) browseDirection = if (i > index) 1 else -1
            selectedKey = ui.row.getOrNull(i)?.key ?: ADD_KEY
        }
    }
    val entry = ui.row.getOrNull(index)
    val hovered = entry?.rom
    val takeOff: (ShelfEntry) -> Unit = { gone ->
        if (gone == entry) selectedKey = (ui.row.getOrNull(if (index + 1 < ui.opening) index + 1 else index - 1) ?: ui.row.getOrNull(index + 1))?.key
        gone.app?.let { eu.emufii.app.ui.screens.library.AppRecents.leave(context, it) }
        gone.rom?.let {
            LastPlayed.leave(it.preferenceKey, eu.emufii.app.library.PlayLog.lastAt(it))
            Notices.info(context.getString(R.string.row_left, it.displayName))
        }
    }
    fun arrange(i: Int) {
        if (rowEdit.hold != null) {
            rowEdit.carry(i)
            rowEdit.drop()
        } else ui.row.getOrNull(i)?.let {
            selectedKey = it.key
            rowEdit.grab(Hold.Move, ui.row, ui.opening, i)
        }
    }

    // A run of the d-pad would restart the art's crossfade and its load on every step; at a few steps a second it
    // still did, and the carousel lagged between a slow scroll and a held one.
    var settledEntry by remember { mutableStateOf(entry) }
    val settled = settledEntry?.rom
    // Under a finger the art waits for the row to rest: a slow drag outlasted the settle on every game, and each one
    // crossfaded the whole screen and set off the game's launch preparations.
    val fingerDown = eu.emufii.app.ui.screens.library.ShelfFinger.down
    LaunchedEffect(entry, fingerDown) {
        if (fingerDown) return@LaunchedEffect
        if (settledEntry != entry && ui.hasEntries) delay(ART_SETTLE_MS)
        settledEntry = entry
    }
    val artSettings = remember(context) { eu.emufii.app.settings.SettingsStore.get(context) }
    val artKey by artSettings.steamGridDbKey.collectAsStateWithLifecycle()
    val artSources by artSettings.artSources.collectAsStateWithLifecycle()
    val launchBoxState by eu.emufii.app.artwork.LaunchBoxDb.state.collectAsStateWithLifecycle()
    // Once the splash has lifted: under it, the splash's own pass already holds the whole library. Every game shown,
    // not the tab's: a game added to another console's folder was prepared only once its tab opened, under the cursor.
    LaunchedEffect(ui.shown, artKey, artSources, (launchBoxState as? eu.emufii.app.artwork.LaunchBoxState.Ready)?.at) {
        snapshotFlow { eu.emufii.app.ui.SplashGate.pending }.first { !it }
        eu.emufii.app.artwork.ArtworkPreload.follow(context, ui.shown)
    }
    // The splash parses the case model of every console the library holds; a console whose first game is added later
    // is parsed once the pad rests, or its first case parsed it mid-step, a few hundred milliseconds on the main thread.
    LaunchedEffect(ui.shown) {
        snapshotFlow { eu.emufii.app.ui.SplashGate.pending }.first { !it }
        if (ui.shown.isEmpty()) return@LaunchedEffect
        val consoles = ui.shown.map { it.console }.toSet()
        val known = ShelfConsoles.warmed ?: consoles.also { ShelfConsoles.warmed = it }
        val fresh = ui.shown.filter { it.console !in known }
        if (fresh.isEmpty()) return@LaunchedEffect
        lifecycle.awaitShelfIdle(STAGE_IDLE_MS)
        eu.emufii.app.ui.screens.library.prewarmShelf(context, fresh)
        ShelfConsoles.warmed = known + consoles
    }
    LaunchedEffect(hovered?.libraryKey, selectionIndices, artKey, fingerDown) {
        if (fingerDown) return@LaunchedEffect
        val key = hovered?.libraryKey ?: return@LaunchedEffect
        lifecycle.awaitShelfIdle(PREPARE_IDLE_MS)
        val at = selectionIndices[key] ?: return@LaunchedEffect
        val near = listOf(0, 1, -1, 2, -2, 3, -3).mapNotNull { ui.row.getOrNull(at + it)?.rom }
        eu.emufii.app.artwork.GameArt.prefetch(context, near, artKey)
    }
    // Two screens, or one with its carousel of cases: the launch's pages made and the settled game's models parsed
    // while the player browses.
    val bay = !dual && ui.layout == LibraryLayout.CAROUSEL
    val boxOpening by remember(context) { SettingsStore.get(context).boxOpening }.collectAsStateWithLifecycle()
    if ((dual || bay) && boxOpening && physicalMediaWebViewAvailable) {
        // Again whenever the panel comes back: it is a new window after a game, and its page has to be remade.
        val panel = if (dual) eu.emufii.app.ui.dual.PanelStage.context else null
        LaunchedEffect(settled?.console, panel, bay, fingerDown) {
            if (fingerDown || settled?.console !in STACKED_CONSOLES) return@LaunchedEffect
            lifecycle.awaitShelfIdle(LAUNCH_WARM_MS)
            eu.emufii.app.ui.components.LaunchPages.warm(context, panel, settled?.console, if (bay) "bay" else "upper")
        }
        // And the selected game's scene itself, built and held at its first frame: A then only starts it.
        val top = androidx.compose.ui.platform.LocalView.current
        val artRevision by eu.emufii.app.artwork.ArtworkStore.revision.collectAsStateWithLifecycle()
        val shellRevision by eu.emufii.app.artwork.ArtworkStore.shellRevision.collectAsStateWithLifecycle()
        LaunchedEffect(hovered?.libraryKey, settled?.libraryKey, panel, bay, fingerDown, artRevision, shellRevision) {
            val rom = settled?.takeIf { !fingerDown && it.libraryKey == hovered?.libraryKey } ?: return@LaunchedEffect
            if (rom.console !in STACKED_CONSOLES) return@LaunchedEffect
            // Again each time a launch hands its page back unstaged: the same game pressed again after a game or a
            // cancel replayed its whole build, a second before its case moved. Once the library is back in front.
            snapshotFlow { eu.emufii.app.ui.components.LaunchPages.freed }.collectLatest {
                // Once the pad has rested on it: stepping game by game, every one passed re-encoded its whole case and
                // kept three cores busy, the fans turning.
                lifecycle.awaitShelfIdle(PREPARE_IDLE_MS)
                fun frames() = if (bay) eu.emufii.app.ui.components.bayLayout(top, rom)
                    else eu.emufii.app.ui.components.stackedLayout(top, eu.emufii.app.ui.dual.PanelStage.view, rom.libraryKey)
                // The art and the payloads at once, off the main thread: an A pressed right after landing finds them made
                // or under way, where it made them itself.
                val ready = eu.emufii.app.ui.components.LaunchPages.prepare(rom.uri.toString()) {
                    kotlinx.coroutines.coroutineScope {
                        // The art first, the longest part, and it does not depend on where the row stands.
                        val art = async { runCatching { eu.emufii.app.ui.components.shelfArtwork(context, rom) }.getOrNull() }
                        // The layout once the row has come to rest under the selection: the key holds the slot, and one
                        // read mid-glide matched no press.
                        var layout = frames()
                        for (frame in 0 until LAYOUT_SETTLE_FRAMES) {
                            androidx.compose.runtime.withFrameNanos { }
                            val next = frames()
                            val still = next == layout
                            layout = next
                            if (still && next != null) break
                        }
                        val frames = layout
                        if (frames == null) {
                            art.cancel()
                            return@coroutineScope null
                        }
                        val key = eu.emufii.app.ui.components.stackKey(rom, frames)
                        // Staged without a face it would play the blank sleeve on A: the press then makes its own.
                        val artwork = eu.emufii.app.ui.components.LaunchPages.prepared(key)?.also { art.cancel() }
                        artwork ?: art.await()?.takeIf {
                            (it.has("front") || it.has("full")) && (rom.console != Console.PSP || it.has("media"))
                        }?.let { found ->
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                fun text(view: String) = eu.emufii.app.ui.components.payloadText(
                                    eu.emufii.app.ui.components.stackedPayload(eu.emufii.app.ui.components.launchPayload(context, rom, found), view, frames, key))
                                eu.emufii.app.ui.components.LaunchPages.Prepared(key, text(if (bay) "bay" else "upper"), if (bay) null else text("lower"))
                            }
                        }
                    }
                } ?: return@collectLatest
                // The scene itself only once the pad has rested: its build shares the GPU with the row.
                lifecycle.awaitShelfIdle(STAGE_IDLE_MS)
                eu.emufii.app.ui.components.LaunchPages.stage(ready.key, ready.upper, ready.lower, keep = true)
            }
        }
        DisposableEffect(Unit) { onDispose { eu.emufii.app.ui.components.LaunchPages.clear() } }
    }
    // The box viewer's page on the screen its zoom or dialog opens on, made once the pad rests: made on the press,
    // the case waited on Chromium and a 20 MB script before it could open.
    val inspectWindow = if (dual) eu.emufii.app.ui.dual.PanelStage.context else context
    LaunchedEffect(inspectWindow) {
        if (!physicalMediaWebViewAvailable) return@LaunchedEffect
        lifecycle.awaitShelfIdle(INSPECT_IDLE_MS)
        eu.emufii.app.ui.components.InspectPages.warm(listOfNotNull(inspectWindow))
    }
    DisposableEffect(Unit) { onDispose { eu.emufii.app.ui.components.InspectPages.clear() } }
    LaunchedEffect(hovered?.libraryKey, settled?.libraryKey, fingerDown, dual, bay) {
        val rom = settled?.takeIf { !fingerDown && it.libraryKey == hovered?.libraryKey } ?: return@LaunchedEffect
        if ((dual || bay) && rom.console.usesShelfIcon) return@LaunchedEffect
        // After the hero and its neighbours: the box viewer's scans are only wanted once the player stops.
        lifecycle.awaitShelfIdle(PHYSICAL_PRELOAD_MS)
        eu.emufii.app.artwork.PhysicalMediaArtwork.preload(context, rom)
    }
    // The art, its logo, the room's light and the sky change together, once all of the next game's pictures are decoded.
    val shown = eu.emufii.app.ui.screens.library.rememberStaged(entry,
        ready = !fingerDown && (entry == null || entry == settledEntry), dual = dual)
    val staged = shown?.rom
    val addStage = shown == null && ui.hasEntries && (ui.games.isNotEmpty() || ui.query.isBlank())
    if (addStage) SkyTintEffect(SkyTint(accentUi()))
    else SkyCoverEffect(staged?.let { rememberTileArt(it).value.model }, staged?.accentArgb?.let(::Color))
    eu.emufii.app.ui.sky.HomePictureEffect(staged)
    val atmosphere = remember(context) { eu.emufii.app.settings.Atmosphere.get(context) }
    val musicOn by atmosphere.music.collectAsStateWithLifecycle()
    val musicVolume by atmosphere.musicVolume.collectAsStateWithLifecycle()
    val mixer by remember(context) { eu.emufii.app.audio.Mixer.get(context).state }.collectAsStateWithLifecycle()
    val deviceAudible = mediaStreamAudible(context)
    val overrides by eu.emufii.app.library.GameOverrides.revision.collectAsStateWithLifecycle()
    val foreground by eu.emufii.app.notify.AppForeground.visible.collectAsStateWithLifecycle()
    val launcherVisible by eu.emufii.app.notify.AppForeground.launcherVisible.collectAsStateWithLifecycle()
    val sky = LocalSky.current
    val skyHeight = LocalSkyLayout.current.height
    LaunchedEffect(sky, stageLayout, dual, ui.total, skyHeight) {
        // No horizon on either layout: one screen stands its carousel in the panel's room, two screens fill the top
        // with the art, and a grid or a list scrolls over a plain sky.
        sky?.horizon = null
    }

    var openMenu by remember { mutableStateOf<OpenMenu?>(null) }
    var adding by state.adding
    var anchor by remember { mutableStateOf<Rect?>(null) }
    var panelAnchor by remember { mutableStateOf<Rect?>(null) }
    val panelOptionsHint = remember(dual) { mutableStateOf<Rect?>(null) }
    var cardPage by remember { mutableStateOf(CardPage.Main) }
    val nameEntry = remember { eu.emufii.app.ui.screens.library.NameEntry() }
    val studioTabs = remember { eu.emufii.app.ui.screens.library.StudioTabs() }
    // B on the card: erase while naming, back to the main face from any other, then close.
    val cardBack: () -> Unit = {
        when {
            cardPage == CardPage.Name -> if (!nameEntry.erase()) cardPage = CardPage.Edit
            cardPage == CardPage.ImageSearch -> if (!nameEntry.erase()) cardPage = CardPage.Edit
            cardPage == CardPage.Video -> cardPage = CardPage.Edit
            cardPage != CardPage.Main -> cardPage = CardPage.Main
            else -> openMenu = null
        }
    }
    // A finger outside the card: one face back like B, but never B's erasing of the name being typed.
    val cardOutside: () -> Unit = {
        when (cardPage) {
            CardPage.Name -> cardPage = CardPage.Edit
            CardPage.ImageSearch, CardPage.Video -> cardPage = CardPage.Edit
            CardPage.Main -> openMenu = null
            else -> cardPage = CardPage.Main
        }
    }
    val saveName: (() -> Unit)? = (openMenu as? OpenMenu.Game)?.rom?.let { rom ->
        {
            eu.emufii.app.library.RomNames(context).setName(rom, nameEntry.text)
            state.refresh()
            cardPage = CardPage.Edit
        }
    }
    // A renamed or refreshed game comes back as a new object: the open card follows it.
    LaunchedEffect(ui.games) {
        val shown = (openMenu as? OpenMenu.Game)?.rom ?: return@LaunchedEffect
        selectionIndices[shown.libraryKey]?.let { ui.row[it].rom }?.takeIf { it != shown }?.let { openMenu = OpenMenu.Game(it) }
    }
    val openCard: (Rom, CardPage) -> Unit = { rom, page ->
        quietLanding = false
        if (page == CardPage.Edit) studioTabs.open(rom)
        cardPage = page
        openMenu = OpenMenu.Game(rom)
    }
    val notInstalled = stringResource(R.string.library_solo_missing)
    var missingDsPlayer by rememberSaveable { mutableStateOf(false) }
    val scrapeNeedsKey = stringResource(R.string.scrape_needs_key)
    val physicalLaunch = rememberPhysicalGameLaunch(carousel = true)
    val runSolo: suspend (Rom) -> Boolean = { rom ->
        val result = launchSolo(context, rom)
        when (result) {
            null -> openCard(rom, CardPage.Main)
            LaunchResult.Success -> {
                eu.emufii.app.library.NewGames.seen(rom)
                if (eu.emufii.app.library.GameOverrides.tracksPlaytime(rom)) {
                    eu.emufii.app.library.PlayLog.arm(eu.emufii.app.library.PlayLog.keyOf(rom), sticky = false, name = rom.displayName, console = rom.console)
                }
            }
            LaunchResult.NotInstalled -> if (rom.console == Console.DS) {
                missingDsPlayer = true
            } else {
                Notices.error(notInstalled.format(rom.console.label))
            }
            is LaunchResult.Error -> Notices.error(result.message)
            else -> openCard(rom, CardPage.Main)
        }
        result == LaunchResult.Success
    }
    var setupFor by remember { mutableStateOf<Pair<Rom, () -> Unit>?>(null) }
    val setupFirst: (Rom, () -> Unit) -> Unit = { rom, go ->
        if (eu.emufii.app.library.ConsoleSetup.wanted(context, rom)) setupFor = rom to go else go()
    }
    val playSolo: (Rom) -> Unit = { rom ->
        val fromCard = dual && openMenu is OpenMenu.Game
        openMenu = null
        setupFirst(rom) {
            physicalLaunch(rom, eu.emufii.app.library.LaunchMode.SOLO, keepPanelShade = fromCard) { runSolo(rom) }
        }
    }
    val addGames = { adding = true }
    eu.emufii.app.ui.components.Leaving(Unit.takeIf { adding }) {
        AddGameSheet(ui.shown, panelOptionsHint.value.takeIf { dual }, state::addFile,
            onDismiss = { adding = false },
            onAdded = { rom ->
                state.closeSearch()
                browseTab(LibraryTab(rom.console))
                selectedKey = rom.libraryKey
                adding = false
            })
    }
    fun launch(app: LauncherApp, preferPanel: Boolean) {
        val panel = if (dual) panelDisplayId(context) else null
        val display = appDisplayId(panel, PanelLent.upperApp, preferPanel)
        val launcher = if (display == panel) PanelStage.context ?: context else context
        if (launcher.openApp(app, display) && panel != null) PanelLent.opened(onPanel = display == panel)
    }
    val launchApp: (LauncherApp) -> Unit = { launch(it, preferPanel = false) }
    val launchBelow: (LauncherApp) -> Unit = { launch(it, preferPanel = true) }
    // An app's own card, Y on it; it keeps its app while it folds away.
    var appMenuOpen by remember { mutableStateOf(false) }
    val menuApp = remember { arrayOfNulls<LauncherApp>(1) }
    val openAppMenu: (LauncherApp) -> Unit = { app ->
        menuApp[0] = app
        appMenuOpen = true
    }
    val pressAt: (Int) -> Unit = { i ->
        quietLanding = false
        val pressed = ui.row.getOrNull(i)
        when {
            rowEdit.on -> arrange(i)
            pressed == null -> addGames()
            else -> {
                pressed.rom?.let(playSolo)
                pressed.app?.let(launchApp)
            }
        }
    }
    val menuAt: (Int) -> Unit = { i ->
        val pressed = ui.row.getOrNull(i)
        when {
            rowEdit.on -> arrange(i)
            pressed == null -> addGames()
            else -> {
                pressed.rom?.let { openCard(it, CardPage.Main) }
                pressed.app?.let(openAppMenu)
            }
        }
    }
    val actions = CollectionActions(
        activate = pressAt,
        menu = { rom -> openCard(rom, CardPage.Main) },
        menuAction = { rom, action -> onMenuAction(state::openMenu, state::pickIcon, state::rename, state::hide, { it?.let { r -> openCard(r, CardPage.Edit) } }, rom, action) },
        dismissMenu = { state.openMenu(null) },
        join = { rom -> onJoinWith(rom) },
    )

    // The carousel, on one screen or two: the player's page rises over the home row, and a pile it opens shows in the row.
    var pageOpen by rememberSaveable { mutableStateOf(false) }
    var leftPile by remember { mutableStateOf<eu.emufii.app.ui.screens.library.PileId?>(null) }
    val pageCursor = remember { eu.emufii.app.ui.screens.library.PageCursor() }
    val pageEdit = remember { eu.emufii.app.ui.screens.library.PageEdit(eu.emufii.app.ui.screens.library.HomePages::set) }
    if (pageOpen && (!stageLayout || !ui.hasEntries || ui.searchOpen)) pageOpen = false
    val homePage by eu.emufii.app.ui.screens.library.HomePages.page.collectAsStateWithLifecycle()
    val openPage = {
        leftPile = ui.tab.pile
        pageOpen = true
    }
    NavBack(enabled = ui.tab != LibraryTab.All && !ui.searchOpen) {
        // Out of a pile, back on the page it was opened from, on that pile.
        if (stageLayout) openPage()
        browseTab(LibraryTab.All)
    }
    NavBack(enabled = ui.searchOpen) { state.closeSearch() }
    // The panel's page is no layer of its own: B for it is answered here, and its keys once its actions are made.
    NavBack(enabled = dual && pageOpen) { pageOpen = false }
    NavBack(enabled = dual && pageOpen && pageEdit.open) { pageEdit.back() }
    NavBack(enabled = dual && openMenu != null) { if (openMenu is OpenMenu.Game) cardBack() else openMenu = null }
    // The apps are a row of the shelf, as a console is: open, the row shows them in the games' place.
    var appsOpen by remember { mutableStateOf(false) }
    val appsShelf = remember { eu.emufii.app.ui.screens.library.AppsShelf() }
    val showApps: (Boolean) -> Unit = { open ->
        if (open && !appsOpen) appsShelf.open(eu.emufii.app.ui.screens.library.AppRecents.read(context))
        appsOpen = open
    }
    if (appsOpen && (!stageLayout || !ui.hasEntries)) appsOpen = false
    LaunchedEffect(state.homeAsked) {
        if (!state.homeAsked) return@LaunchedEffect
        state.homeAsked = false
        rowEdit.end()
        pageOpen = false
        appsOpen = false
        state.closeSearch()
        if (ui.tab != LibraryTab.All) browseTab(LibraryTab.All)
    }
    if (appMenuOpen && !appsOpen && entry?.app?.key != menuApp[0]?.key) appMenuOpen = false
    NavBack(enabled = appsOpen) { appsOpen = false }
    // B on the favourites goes back to every app first, as B on a console goes back to every game.
    NavBack(enabled = appsOpen && appsShelf.favoritesOnly) { appsShelf.favoritesOnly = false }
    NavBack(enabled = dual && appMenuOpen) { appMenuOpen = false }
    NavBack(enabled = rowEdit.on) { rowEdit.back() }
    // Read ahead once the splash has lifted: the row opens on icons already decoded and uploaded.
    val appIconPx = eu.emufii.app.ui.screens.library.rememberAppIconPx()
    LaunchedEffect(lifecycle, appIconPx) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { eu.emufii.app.ui.screens.library.AppRecents.refresh(context, appIconPx) }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { eu.emufii.app.ui.SplashGate.pending }.first { !it }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { eu.emufii.app.ui.screens.library.AppFavorites.load(context) }
        eu.emufii.app.ui.screens.library.LauncherApps.refresh(context, appIconPx)
    }
    val launcherApps by eu.emufii.app.ui.screens.library.LauncherApps.apps.collectAsStateWithLifecycle()
    val appFavorites by eu.emufii.app.ui.screens.library.AppFavorites.keys.collectAsStateWithLifecycle()
    val appTabs = remember(launcherApps, appFavorites, appsShelf.favoritesOnly) {
        eu.emufii.app.ui.screens.library.AppTabs(
            all = launcherApps.orEmpty().size,
            favorites = eu.emufii.app.ui.screens.library.favoriteCount(launcherApps.orEmpty(), appFavorites) { it.key },
            favoritesOnly = appsShelf.favoritesOnly,
            onPick = { appsShelf.favoritesOnly = it },
        )
    }
    val panelFree = openMenu == null && !appsOpen && !adding && !pageOpen && !appMenuOpen && !rowEdit.on
    val requestedGame = (openMenu as? OpenMenu.Game)?.rom
    val gameOpen = requestedGame != null
    val multiplayer = rememberGameCardMultiplayer(requestedGame ?: settled?.takeIf { foreground }, gameOpen)
    val heldCard = remember { arrayOfNulls<Pair<Rom, GameCardMultiplayer?>>(1) }
    var preparedOnce by remember { mutableStateOf(false) }
    var preparedCard by remember(hovered?.libraryKey) { mutableStateOf<Pair<Rom, GameCardMultiplayer>?>(null) }
    LaunchedEffect(dual, foreground, hovered, settled, gameOpen, multiplayer) {
        val rom = settled?.takeIf { it == hovered } ?: return@LaunchedEffect
        if (!dual || !foreground || gameOpen || preparedOnce || multiplayer == null || heldCard[0] != null) return@LaunchedEffect
        lifecycle.awaitShelfIdle(STAGE_IDLE_MS)
        preparedCard = rom to multiplayer
        preparedOnce = true
    }
    // X on two screens: the selected app opened on the rear panel.
    NavShortcut(NavKey.X, enabled = dual && appsOpen && !appMenuOpen) { appsShelf.current?.let(launchBelow) }
    // With no favourite yet there is no app to open a card for: Y goes back to every app, where one can be starred.
    val appOptions: () -> Unit = { appsShelf.current?.let(openAppMenu) ?: run { appsShelf.favoritesOnly = false } }
    NavShortcut(NavKey.Y, enabled = (appsOpen || appMenuOpen) && openMenu == null && (dual || !appMenuOpen)) {
        if (appMenuOpen) appMenuOpen = false else appOptions()
    }
    val appActions = menuApp[0]?.let { app ->
        eu.emufii.app.ui.screens.library.AppMenuActions(
            open = { appMenuOpen = false; launchApp(app) },
            openBelow = if (dual && !PanelLent.upperApp) ({ appMenuOpen = false; launchBelow(app) }) else null,
            favorite = {
                eu.emufii.app.ui.Sfx.toggle()
                eu.emufii.app.ui.screens.library.AppFavorites.toggle(context, app)
            },
            filter = if (appsOpen) ({ appMenuOpen = false; appsShelf.favoritesOnly = !appsShelf.favoritesOnly }) else null,
            leave = if (appsOpen) null else ({
                appMenuOpen = false
                entry?.takeIf { it.app?.key == app.key }?.let(takeOff)
            }),
            info = { appMenuOpen = false; context.openAppInfo(app) },
        )
    }
    // LB and RB step through the consoles, and through the apps' two shelves while they show.
    NavBumpers(enabled = !ui.searchOpen && (appsOpen || (panelFree && (ui.consoles.isNotEmpty() || ui.favorites > 0)))) { step ->
        if (appsOpen) {
            if (!appMenuOpen) appsShelf.favoritesOnly = !appsShelf.favoritesOnly
            return@NavBumpers
        }
        val tabs = if (stageLayout) listOf(LibraryTab.All) + ui.piles.map { LibraryTab.of(it.id) } else tabOrder(ui.consoles, ui.favorites, ui.tabOrder)
        val at = tabs.indexOf(ui.tab).coerceAtLeast(0)
        val next = (at + step + tabs.size) % tabs.size
        if (next != at) browseTab(tabs[next])
    }
    // LB and RB together: the tabs' order, wherever the bumpers step through them.
    NavShortcut(NavKey.Shoulders, enabled = !ui.searchOpen && panelFree && ui.consoles.isNotEmpty()) {
        eu.emufii.app.ui.screens.library.ConsoleOrder.show()
    }
    eu.emufii.app.ui.screens.library.ConsoleOrderHost(
        tabs = eu.emufii.app.ui.screens.library.tabEntries(ui.consoles, ui.total, ui.favorites, ui.tabOrder),
        current = ui.tab,
        games = ui.shown,
        favoritesRevision = overrides,
        onOrder = state::orderTabs,
        onReset = state::resetTabOrder,
    )
    val searching = cardPage == CardPage.ImageSearch
    val naming = dual && gameOpen && (cardPage == CardPage.Name || searching)
    // Above the shell's Start, which opens the rail at priority 1.
    NavShortcut(NavKey.Y, enabled = naming, priority = 2) { nameEntry.shift = !nameEntry.shift }
    NavShortcut(NavKey.X, enabled = naming, priority = 2) { cardPage = CardPage.Edit }
    NavShortcut(NavKey.Start, enabled = naming, priority = 2) {
        if (!searching) saveName?.invoke() else {
            studioTabs.searched(nameEntry.text)
            cardPage = CardPage.Edit
        }
    }
    NavBumpers(enabled = dual && gameOpen && cardPage == CardPage.Edit) { studioTabs.turn(it) }
    NavShortcut(NavKey.Y, enabled = ui.hasEntries && (panelFree || dual && gameOpen && !naming)) {
        if (gameOpen) openMenu = null else menuAt(index)
    }
    NavShortcut(NavKey.Select, enabled = ui.hasEntries && !appMenuOpen && (panelFree || appsOpen)) {
        if (appsOpen) showApps(false)
        if (ui.searchOpen) state.closeSearch() else state.openSearch()
    }
    // R3 holds the selected case up close; on two screens it stays on the panel, over the carousel it came from.
    var zoomed by remember { mutableStateOf<Rom?>(null) }
    var zoomOpen by remember { mutableStateOf(false) }
    val zoomable = hovered?.takeIf { stageLayout && physicalMediaWebViewAvailable && !it.console.usesShelfIcon }
    NavShortcut(NavKey.X, enabled = ui.games.isNotEmpty() && panelFree && zoomed == null) {
        if (ui.searchOpen) state.closeSearch() else rowEdit.start()
    }
    val rowPress: (NavKey) -> Unit = { key ->
        when (key) {
            NavKey.X -> if (rowEdit.hold == Hold.Size) rowEdit.drop() else rowEdit.grab(Hold.Size, ui.row, ui.opening, index)
            NavKey.R3 -> rowEdit.open(RowPanel.Look)
            NavKey.Select -> entry?.takeIf { rowEdit.hold == null && index < ui.opening }?.let(takeOff)
            else -> Unit
        }
    }
    NavShortcut(NavKey.X, NavKey.R3, NavKey.Select, enabled = rowEdit.on && rowEdit.panel == null, onPress = rowPress)
    NavShortcut(NavKey.Start, enabled = rowEdit.hold != null, priority = 2) { }
    NavShortcut(NavKey.R3, enabled = (zoomable != null || zoomed != null) && panelFree) {
        quietLanding = false
        if (zoomed != null) zoomOpen = !zoomOpen else {
            zoomed = zoomable
            zoomOpen = true
        }
    }
    NavBack(enabled = zoomed != null && zoomOpen) { zoomOpen = false }
    LaunchedEffect(hovered?.libraryKey) { if (zoomed != null && zoomed?.libraryKey != hovered?.libraryKey) zoomOpen = false }
    val closeZoom = { zoomOpen = false }
    val browsedRom = hovered?.takeIf {
        active && musicOn && musicVolume > 0 && mixer.gain(eu.emufii.app.audio.MixerChannel.MUSIC) > 0f &&
            deviceAudible && launcherVisible &&
            panelFree && !ui.searchOpen && !zoomOpen &&
            !eu.emufii.app.ui.FriendsPopup.open && !eu.emufii.app.ui.MotionHold.held &&
            !eu.emufii.app.ui.SplashGate.pending
    }
    val audioRom = browsedRom?.takeIf { !fingerDown && it.libraryKey == settled?.libraryKey }
    val neighborScope = rememberCoroutineScope()
    val neighborCapture = remember(context, neighborScope) {
        NeighborJingle(neighborScope) { GameJingles.prepareNativeForSelection(context, it) }
    }
    val neighbors by androidx.compose.runtime.rememberUpdatedState(remember(ui.games, gameIndex, browseDirection) {
        jingleNeighbors(ui.games, gameIndex, browseDirection)
    })
    val manualClip = remember(browsedRom?.preferenceKey, overrides) {
        browsedRom?.let(eu.emufii.app.library.GameOverrides::music)
    }
    val latestSelection by androidx.compose.runtime.rememberUpdatedState(browsedRom?.takeIf { manualClip == null })
    androidx.compose.runtime.SideEffect { neighborCapture.keepRelevant(latestSelection, neighbors) }
    val playJingle = !quietLanding
    LaunchedEffect(audioRom?.libraryKey, audioRom?.preferenceKey, manualClip, playJingle) {
        val rom = audioRom ?: return@LaunchedEffect
        if (manualClip != null) {
            if (playJingle) eu.emufii.app.ui.GameMusic.play(context, manualClip, loop = true)
            return@LaunchedEffect
        }
        if (rom.console == Console.WII) {
            val started = GameJingles.wiiImports.value
            launch {
                GameJingles.wiiImports.collectLatest {
                    if (it != started) GameJingles.prepareNativeForSelection(context, rom)
                }
            }
        }
        var neighborScheduled = false
        fun afterCurrentPrepared() {
            if (neighborScheduled || neighbors.isEmpty()) return
            neighborScheduled = true
            launch {
                lifecycle.awaitShelfIdle(NEIGHBOR_JINGLE_IDLE_MS)
                val candidates = neighbors
                val missing = withContext(Dispatchers.IO) {
                    candidates.filter {
                        eu.emufii.app.library.GameOverrides.music(it) == null && GameJingles.local(context, it)?.native == null
                    }
                }
                // One at a time: the capture service has a single worker.
                for (next in missing) {
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || ShelfFinger.down ||
                        !rom.sameJingle(latestSelection) || neighbors.none(next::sameJingle) ||
                        !canPrecomputeJingle(context)) break
                    neighborCapture.start(rom, next).join()
                }
            }
        }
        playSelectionJingles(
            cachedTracks = GameJingles.revision.map { withContext(Dispatchers.IO) { GameJingles.local(context, rom) } },
            prepareNative = {
                GameJingles.prepareNativeForSelection(context, rom) { jingleBrowseDelay(PREPARE_IDLE_MS) }
                afterCurrentPrepared()
            },
            play = {
                if (it.native != null) afterCurrentPrepared()
                if (playJingle) eu.emufii.app.ui.GameMusic.play(context, it, overSoundtrack = true)
            },
        )
    }
    // A move while a case is held up puts it back first, then moves: the row never slides under the zoom.
    var pendingStep by remember { mutableIntStateOf(0) }
    val holdForZoom: ((eu.emufii.app.ui.nav.NavDir) -> Boolean)? = if (zoomed != null) ({ dir ->
        when (dir) {
            eu.emufii.app.ui.nav.NavDir.Left -> pendingStep = -1
            eu.emufii.app.ui.nav.NavDir.Right -> pendingStep = 1
            else -> Unit
        }
        zoomOpen = false
        true
    }) else null
    // The zoom's own Play: the game went into the console on the box viewer's page, only the black hand-off is left.
    val zoomPlay: (Rom) -> Unit = { rom ->
        zoomOpen = false
        zoomed = null
        setupFirst(rom) {
            physicalLaunch.inserted(rom, eu.emufii.app.library.LaunchMode.SOLO) { runSolo(rom) }
        }
    }
    val zoomClosed = {
        zoomed = null
        val step = pendingStep
        pendingStep = 0
        if (step != 0) (index + step).takeIf { it in 0..ui.row.size }?.let(select)
    }
    // The panel's menu is not a layer of its own (the panel never takes keys): the cursor is sent to it.
    if (dual) NavLanding(listOf(openMenu, zoomed != null, appMenuOpen, pageOpen, pageEdit.landing, rowEdit.panel))

    // The card keeps the game and its options while it folds away.
    if (requestedGame != null) heldCard[0] = requestedGame to multiplayer
    val card = heldCard[0] ?: preparedCard
    val inspectBox = eu.emufii.app.ui.components.rememberPhysicalGameInspect()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val lastPlayed by LastPlayed.hand.collectAsStateWithLifecycle()
    val cardActions = card?.first?.let { rom ->
        val onRow = stageLayout && !pageOpen && ui.query.isBlank() && hovered == rom
        val playedLast = if (pageOpen) lastPlayed.at(rom.preferenceKey, eu.emufii.app.library.PlayLog.lastAt(rom)) > 0L else onRow && index < ui.opening
        GameCardActions(
            play = { playSolo(rom) },
            host = { private -> openMenu = null; onCreate(rom, private) },
            meet = { openMenu = null; eu.emufii.app.meet.Meet.open(rom) },
            hostNsmbBeta = { openMenu = null; onCreateNsmbBeta(rom) },
            join = { openMenu = null; onJoinWith(rom) },
            online = {
                openMenu = null
                if (rom.console == eu.emufii.app.library.Console.DS) scope.launch { onPlayPublic(rom) }
                else physicalLaunch(rom, keepPanelShade = dual) { onPlayPublic(rom) }
            },
            studio = studioTabs,
            box = if (physicalMediaWebViewAvailable) ({
                openMenu = null
                if (stageLayout && !rom.console.usesShelfIcon) {
                    zoomed = rom
                    zoomOpen = true
                } else {
                    inspectBox(rom) { playSolo(rom) }
                }
            }) else null,
            move = if (onRow) ({
                openMenu = null
                selectedKey = rom.libraryKey
                rowEdit.moveOne(ui.row, ui.opening, index)
            }) else null,
            leave = if (playedLast) ({
                openMenu = null
                takeOff(ShelfEntry.Game(rom))
            }) else null,
            reveal = if (eu.emufii.app.library.RomFileLocation.available(rom)) ({
                openMenu = null
                scope.launch {
                    val message = when (eu.emufii.app.library.RomFileLocation.reveal(context, rom)) {
                        eu.emufii.app.library.RomFileLocation.Result.Opened -> null
                        eu.emufii.app.library.RomFileLocation.Result.Unavailable -> R.string.card_reveal_unavailable
                        eu.emufii.app.library.RomFileLocation.Result.NoFileManager -> R.string.card_reveal_no_manager
                    }
                    if (message != null) Notices.error(context.getString(message))
                }
            }) else null,
            name = nameEntry,
            saveName = { saveName?.invoke() },
            hide = {
                openMenu = null
                eu.emufii.app.library.HiddenRoms(context.applicationContext).hide(rom)
                state.refresh()
            },
            page = { cardPage = it },
            version = { dump ->
                eu.emufii.app.library.DumpGroups.key(dump)?.let { eu.emufii.app.library.GameOverrides.setVersion(it, dump.uri.toString()) }
                state.regroup()
            },
        )
    }

    val pageActions = eu.emufii.app.ui.screens.library.PageActions(
        pile = { pile ->
            pageOpen = false
            appsOpen = false
            browseTab(LibraryTab.of(pile))
        },
        play = { rom ->
            pageOpen = false
            playSolo(rom)
        },
        card = { rom -> openCard(rom, CardPage.Main) },
        app = launchApp,
        search = state::openSearch,
        apps = {
            pageOpen = false
            showApps(true)
        },
        tab = { tab ->
            pageOpen = false
            onTab(tab)
        },
        gameArt = {
            pageOpen = false
            eu.emufii.app.ui.screens.settings.SettingsDeepLink.openGameArt()
            onTab(eu.emufii.app.ui.sky.ShellTab.Settings)
        },
        close = { pageOpen = false },
        reset = eu.emufii.app.ui.screens.library.HomePages::reset,
    )
    val pagePressed = dual && pageOpen && openMenu == null
    NavShortcut(*eu.emufii.app.ui.screens.library.PageKeys, enabled = pagePressed) {
        eu.emufii.app.ui.screens.library.pageKey(it, homePage, pageCursor, pageEdit, pageActions)
    }
    NavShortcut(NavKey.Start, enabled = pagePressed && pageEdit.hold != null, priority = 2) { }

    val recentFirst by settings.recentFirst.collectAsStateWithLifecycle()
    val arranging = RowArranging(
        rowEdit, ui.opening, recentFirst.takeIf { ui.tab.pile == null }, ui.row.size, restName(ui),
        pad = dual || LocalInputModeManager.current.inputMode == InputMode.Keyboard, rowPress,
    )
    val artScene = rememberArtScene(
        hovered, settled, browseDirection, active,
        canBurst = active && !fingerDown && !appsOpen && !pageOpen && !gameOpen,
    )
    if (dual && ui.hasEntries) {
        DualPanel(backdrop = false, active = active) {
            CompositionLocalProvider(LocalArtScene provides artScene) {
                PanelCarousel(
                    ui = ui,
                    index = index,
                    art = staged,
                    onSelect = select,
                    onActivate = pressAt,
                    onPress = menuAt,
                    gameOpen = gameOpen,
                    launchShade = physicalLaunch.keepsPanelShade,
                    gamePrepared = heldCard[0] == null && preparedCard != null,
                    gameCard = {
                        if (card != null && cardActions != null) {
                            LibraryCardArt(ArtScreen.Panel, card.first, gameOpen && cardPage == CardPage.Main) {
                                GameCardFaces(card.first, cardPage, enabled = gameOpen, cardActions, card.second)
                            }
                        }
                    },
                    appsOpen = appsOpen,
                    appsShelf = appsShelf,
                    appTabs = appTabs,
                    onApps = { openMenu = null; showApps(!appsOpen) },
                    onOpenApp = launchApp,
                    onAppMenu = openAppMenu,
                    appMenuOpen = appMenuOpen,
                    appCard = {
                        val app = menuApp[0]
                        if (app != null && appActions != null) AppMenuFace(app, appsShelf.favoritesOnly, enabled = appMenuOpen, appActions)
                    },
                    onDismiss = { if (appMenuOpen) appMenuOpen = false else if (openMenu is OpenMenu.Game) cardOutside() else openMenu = null },
                    onClearSearch = state::closeSearch,
                    zoom = {
                        zoomed?.let { rom -> eu.emufii.app.ui.screens.library.ShelfZoom(rom, panelAnchor, zoomOpen, closeZoom, zoomClosed, { zoomPlay(rom) }, holdForZoom) }
                    },
                    onAnchor = { panelAnchor = it },
                    optionsHint = panelOptionsHint,
                    arranging = arranging,
                    hold = holdForZoom,
                    zoomActive = zoomed != null,
                    page = homePage,
                    pageOpen = pageOpen,
                    landOn = leftPile,
                    onPage = openPage,
                    pageCursor = pageCursor,
                    pageEdit = pageEdit,
                    pageActions = pageActions,
                )
            }
        }
    }

    SharedTransitionLayout(Modifier.fillMaxSize()) {
    CompositionLocalProvider(LocalSharedMotion provides this, LocalCardRom provides ui.selected?.libraryKey, LocalArtScene provides artScene) {
    Box(Modifier.fillMaxSize().sceneInput(artScene.input)) {
        val page = LocalShellPadding.current
        val dir = LocalLayoutDirection.current
        val layout = LocalSkyLayout.current
        val nav = LocalShellNavigation.current
        val bottomNav = nav?.isShown == true && nav.style == NavStyle.Bottom
        val bottom = page.calculateBottomPadding() + if (bottomNav) Spacing.s else Spacing.m
        if (!dual && (!ui.hasEntries || !stageLayout)) {
            WindowBleed {
                SingleScreenWallpaper()
                ThemeArtBackdrop(ArtScreen.Main)
            }
        }
        if (dual) NameStage(nameEntry, cardPage == CardPage.Name && gameOpen)
        if (dual) eu.emufii.app.ui.screens.library.AchievementStage(cardPage == CardPage.Achievements && gameOpen)
        val statusEnd = if (!dual && layout.hasRail) STATUS_BOX_WIDTH + eu.emufii.app.ui.sky.railMargin() else 0.dp
        val statusTop = if (dual && ui.searchOpen) 72.dp else 8.dp
        if (stageLayout || !ui.hasEntries) {
            eu.emufii.app.ui.screens.library.ScrapePill(
                Modifier.align(Alignment.TopCenter).zIndex(10f).padding(
                    start = page.calculateStartPadding(dir), end = page.calculateEndPadding(dir) + statusEnd,
                    top = page.calculateTopPadding() + statusTop,
                )
            )
        }
        when {
            !ui.loading && ui.folderUri == null && !ui.hasEntries -> EmptyLibrary(
                title = stringResource(R.string.lib_no_folder_title),
                body = stringResource(R.string.lib_no_folder_body),
                onAdd = addGames,
                onPickFolder = { folderPicker.launch(null) },
                onRescan = null,
            )

            ui.loading && !ui.hasEntries -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.lib_scanning), Modifier.labelPlate(PillShape).padding(horizontal = 20.dp, vertical = 10.dp),
                    fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface,
                )
            }

            !ui.hasEntries -> EmptyLibrary(
                title = stringResource(R.string.library_empty_title),
                body = stringResource(R.string.library_empty_body),
                onAdd = addGames,
                onPickFolder = { folderPicker.launch(null) },
                onRescan = { state.refresh() },
            )

            dual -> TopStage(staged, addStage, shown?.app) {
                // The panel takes no keys: the search field and its keyboard stay on the top screen.
                if (ui.searchOpen) SearchField(value = ui.typed, onValueChange = state::onQuery, onClose = state::closeSearch)
            }

            ui.layout == LibraryLayout.CAROUSEL -> SingleStage(
                ui = ui,
                art = staged,
                app = shown?.app,
                adding = addStage,
                index = index,
                onSelect = select,
                onActivate = pressAt,
                onMenu = menuAt,
                onAnchor = { anchor = it },
                onQuery = state::onQuery,
                onCloseSearch = state::closeSearch,
                appsOpen = appsOpen,
                appsShelf = appsShelf,
                appTabs = appTabs,
                onApps = { showApps(!appsOpen) },
                onOpenApp = launchApp,
                onAppMenu = openAppMenu,
                onAppOptions = appOptions,
                bottom = eu.emufii.app.ui.sky.railMargin() - CAPTION_INSET,
                statusReserve = if (layout.hasRail) 0.dp else STATUS_BOX_WIDTH + 14.dp,
                arranging = arranging,
                page = homePage,
                pageOpen = pageOpen,
                landOn = leftPile,
                onPage = openPage,
                pageCursor = pageCursor,
                pageEdit = pageEdit,
                pageActions = pageActions,
            )

            else -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(start = page.calculateStartPadding(dir), end = page.calculateEndPadding(dir), top = page.calculateTopPadding())
            ) {
                val gutter = layout.gutter
                eu.emufii.app.ui.screens.library.ScrapePill(
                    Modifier.align(Alignment.CenterHorizontally).padding(top = statusTop, end = statusEnd)
                )
                TopRow(
                    ui = ui,
                    onTab = ::browseTab,
                    onOpenSearch = state::openSearch,
                    onQuery = state::onQuery,
                    onCloseSearch = state::closeSearch,
                    onPickLayout = settings::setLibraryLayout,
                    onPickSort = settings::setLibrarySort,
                    onAdd = addGames,
                    modifier = Modifier.padding(horizontal = gutter).padding(top = Spacing.s)
                )
                if (ui.games.isEmpty() && ui.query.isNotBlank()) {
                    NoMatch(ui.query, state::closeSearch, Modifier.weight(1f).fillMaxWidth())
                } else if (ui.layout == LibraryLayout.LIST) {
                    CoverList(
                        games = ui.games,
                        selected = index,
                        onSelect = select,
                        state = rememberLazyListState(),
                        actions = actions,
                        tileMenuFor = null,
                        contentPadding = PaddingValues(start = gutter, end = gutter, top = Spacing.l, bottom = bottom + Spacing.l),
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    CoverGrid(
                        games = ui.games,
                        selected = index,
                        onSelect = select,
                        state = rememberLazyGridState(),
                        actions = actions,
                        tileMenuFor = null,
                        contentPadding = PaddingValues(start = gutter, end = gutter, top = Spacing.xl, bottom = bottom + Spacing.l),
                        minCell = if (layout.isCompact) 100.dp else 120.dp * layout.scale,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        ThemeArtBackdrop(ArtScreen.Main, ArtSurface.Foreground, Modifier.matchParentSize())

        if (!dual) {
            GameCardSheet(
                open = gameOpen,
                onBack = cardBack,
                onClose = { openMenu = null },
                onOutside = cardOutside,
                clock = rememberOptionsClock(gameOpen),
                carousel = ui.layout == LibraryLayout.CAROUSEL,
            ) {
                if (card != null && cardActions != null) {
                    LibraryCardArt(ArtScreen.Main, card.first, gameOpen && cardPage == CardPage.Main) {
                        GameCardFaces(card.first, cardPage, enabled = gameOpen, cardActions, card.second)
                    }
                }
            }
        }

        if (!dual) {
            GameCardSheet(
                open = appMenuOpen,
                onBack = { appMenuOpen = false },
                onClose = { appMenuOpen = false },
            ) {
                val app = menuApp[0]
                if (app != null && appActions != null) AppMenuFace(app, appsShelf.favoritesOnly, enabled = appMenuOpen, appActions)
            }
        }

        if (!dual) zoomed?.let { rom ->
            eu.emufii.app.ui.screens.library.ShelfZoomWindow(rom, anchor, zoomOpen, closeZoom, zoomClosed) { zoomPlay(rom) }
        }

        eu.emufii.app.ui.screens.library.PagePicker(pageEdit)
        Leaving(pageEdit.naming) { naming ->
            eu.emufii.app.ui.screens.library.FolderNameDialog(naming) { pageEdit.naming = null }
        }
        Leaving(ui.renameFor) { rom ->
            RenameRomDialog(rom = rom, onRenamed = { state.rename(null); state.refresh() }, onDismiss = { state.rename(null) })
        }
        Leaving(ui.hideFor) { rom ->
            HideRomDialog(rom = rom, onHidden = { state.hide(null); state.refresh() }, onDismiss = { state.hide(null) })
        }
        Leaving(ui.pickIconFor) { rom ->
            IconPickerDialog(rom = rom, apiKey = ui.artworkKey, onDismiss = { state.pickIcon(null) })
        }
        Leaving(Unit.takeIf { missingDsPlayer }) {
            DsSoloDialog(onDismiss = { missingDsPlayer = false })
        }
        Leaving(setupFor) { (rom, go) ->
            eu.emufii.app.ui.components.ConsoleSetupDialog(rom.console, stringResource(R.string.console_setup_play),
                onDone = { setupFor = null; go() }, onDismiss = { setupFor = null })
        }
    }
    }
    }
}

@Composable
private fun rememberArtScene(
    hovered: Rom?, settled: Rom?, browseDirection: Int, active: Boolean, canBurst: Boolean,
): ArtScene {
    val game = settled?.preferenceKey
    var previous by remember { mutableStateOf(game) }
    var direction by remember { mutableIntStateOf(browseDirection) }
    var revision by remember { mutableIntStateOf(0) }
    LaunchedEffect(game, canBurst) {
        if (canBurst && game != null && previous != null && game != previous) {
            direction = browseDirection
            revision++
        }
        previous = game
    }
    return ArtScene(hovered?.preferenceKey, revision, direction, active, remember { SceneInput() })
}

@Composable
private fun LibraryCardArt(
    screen: ArtScreen, rom: Rom, shown: Boolean,
    body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        Column(content = body)
        androidx.compose.animation.AnimatedVisibility(
            visible = shown,
            modifier = Modifier.matchParentSize(),
            enter = androidx.compose.animation.fadeIn(Motion.enter()),
            exit = androidx.compose.animation.fadeOut(Motion.exit()),
        ) {
            CompositionLocalProvider(LocalArtScene provides LocalArtScene.current.copy(visible = shown)) {
                ThemeArtBackdrop(screen, ArtSurface.Card, game = rom.preferenceKey)
            }
        }
    }
}

/** Two screens, top: the game's art over the whole screen and its logo in the middle, nothing else. */
@Composable
private fun TopStage(rom: Rom?, adding: Boolean, app: LauncherApp?, search: @Composable () -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        WindowBleed {
            HeroBackdrop(rom, Modifier.fillMaxSize(), floorFrom = 1.08f, trimBorders = true, adding = adding, app = app, onHero = StageShown::hero)
            ThemeArtBackdrop(ArtScreen.Main)
        }
        val page = LocalShellPadding.current
        // The page starts one 14 dp gap right of the rail while the art shows from the rail's edge: centre on the art.
        val art = Modifier.padding(page).padding(end = if (LocalSkyLayout.current.hasRail) 14.dp else 0.dp)
        val placement = eu.emufii.app.artwork.rememberLogoPlacement(rom)
        // Off centre, the logo stays clear of the pills at the top and the status box at the bottom.
        Box(Modifier.fillMaxSize().then(art).padding(24.dp).themeBlock("home.logo")) {
            HeroLogo(
                rom,
                maxWidth = w * 0.5f,
                maxHeight = h * 0.42f,
                fontSize = (h.value * 0.11f).coerceIn(34f, 96f).sp,
                adding = adding,
                app = app,
                placement = placement,
                place = { at -> Modifier.fillMaxSize().padding(vertical = LOGO_CLEAR * kotlin.math.abs(at.y)).wrapContentSize(at.alignment()) },
                onShown = StageShown::logo,
            )
        }
        CoverTryOn(rom)
        Box(Modifier.fillMaxWidth().then(art).padding(top = 20.dp), contentAlignment = Alignment.TopCenter) { search() }
    }
}

/**
 * One screen: the art fills the top and melts into the sky at the carousel; the logo sits centred on the art;
 * the console strip, the carousel and the selected game's caption hold the bottom, clear of the status box.
 */
@Composable
private fun SingleStage(
    ui: LibraryUiState,
    art: Rom?,
    app: LauncherApp?,
    adding: Boolean,
    index: Int,
    onSelect: (Int) -> Unit,
    onActivate: (Int) -> Unit,
    onMenu: (Int) -> Unit,
    onAnchor: (Rect) -> Unit,
    onQuery: (String) -> Unit,
    onCloseSearch: () -> Unit,
    appsOpen: Boolean,
    appsShelf: eu.emufii.app.ui.screens.library.AppsShelf,
    appTabs: eu.emufii.app.ui.screens.library.AppTabs,
    onApps: () -> Unit,
    onOpenApp: (eu.emufii.app.ui.screens.library.LauncherApp) -> Unit,
    onAppMenu: (eu.emufii.app.ui.screens.library.LauncherApp) -> Unit,
    onAppOptions: () -> Unit,
    bottom: Dp,
    statusReserve: Dp,
    arranging: RowArranging,
    page: eu.emufii.app.ui.screens.library.HomePage,
    pageOpen: Boolean,
    landOn: eu.emufii.app.ui.screens.library.PileId?,
    onPage: () -> Unit,
    pageCursor: eu.emufii.app.ui.screens.library.PageCursor,
    pageEdit: eu.emufii.app.ui.screens.library.PageEdit,
    pageActions: eu.emufii.app.ui.screens.library.PageActions,
) {
    val layout = LocalSkyLayout.current
    val shell = LocalShellPadding.current
    val dir = LocalLayoutDirection.current
    val sky = LocalSky.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = maxHeight
        val stacked = !layout.isLandscape && maxWidth < 600.dp
        // Taller than 16:9, the art takes the extra height: the row keeps the size the Thor's height gives it.
        val rowRoom = minOf(h, ROW_ROOM)
        val fit = rowFit()
        val sized = if (stacked) (h * 0.13f).coerceIn(96.dp, 150.dp) else (rowRoom * 0.27f).coerceIn(76.dp, 250.dp)
        val cover = sized * fit.size
        // The art's lower line stays where the earlier, smaller row put it: the larger row rises into the art instead.
        val banner = if (stacked) sized else (rowRoom * 0.19f).coerceIn(76.dp, 200.dp)
        // The stage's share is of the page's height; laid out at the window's, the art keeps the same line. The window
        // as the layout knows it: the view's own height lagged a resize behind.
        val window = layout.height
        // Without the rail the notch stands under the page, over the bar: the line and the row over it end above it.
        val under = if (layout.hasRail) bottom else maxOf(bottom, eu.emufii.app.ui.sky.statusBoxTop() - (window - h) + NOTCH_CLEAR)
        val foot = under + FOOT_LINE
        val zone = STRIP + banner * 1.15f + 44.dp + foot
        // Worked out at the height the row is sized for, then stood on the window's foot like the row: a taller window's
        // extra height is art, and the melt, the floor and the light meet the row as they do on the Thor.
        val room = if (stacked) h else rowRoom
        val floorFrom = (1f - zone / room).coerceIn(0.35f, 0.8f)
        val artFoot = room * (1f - floorFrom - ART_REACH)
        // The panel's room under the whole screen, the art melting into it: the carousel stands on the same floor
        // as on two screens. The light stays in the middle and casts no case's shadow: the selection walks the row.
        var floorY by remember { mutableFloatStateOf(0f) }
        // Another console, or the apps: the cases sink into the floor and the next row rises from it, as on the panel.
        val swap = rememberShelfSwap(ui.tab, ui.row, index, appsRayon(appsOpen, appsShelf))
        val pad = LocalInputModeManager.current.inputMode == InputMode.Keyboard
        // The apps' name and letters want more room under the icons than the cases' band leaves over the screen's foot:
        // the icons stand that much higher, and the floor rises under them.
        val headroom = eu.emufii.app.ui.screens.library.shelfHeadroom(cover)
        val band = eu.emufii.app.ui.screens.library.shelfBand(cover)
        // [bottom] is the rail's margin less the caption's inset: the letters end level with the rail's foot.
        val appsFeet = maxOf(headroom, eu.emufii.app.ui.screens.library.APPS_CAPTION + CAPTION_INSET)
        // Over a smaller row of games they keep their size, their row reaching up past it.
        val appsCover = maxOf(cover, sized)
        val appsBand = eu.emufii.app.ui.screens.library.shelfBand(appsCover)
        val appsIcon = minOf(appsCover * APPS_SHARE_SINGLE, appsBand - appsFeet - eu.emufii.app.ui.screens.library.shelfHeadroom(appsCover)).coerceAtLeast(APPS_ICON_MIN)
        val raise = with(density) { (appsFeet - headroom).toPx() }
        val raised = animateFloatAsState(
            if (swap.apps) raise else 0f,
            eu.emufii.app.ui.beat(CONSOLE_IN_MS, androidx.compose.animation.core.LinearOutSlowInEasing),
            label = "floor-raise"
        )
        val rowWidth = maxWidth - shell.calculateStartPadding(dir) - shell.calculateEndPadding(dir)
        // The page starts a gap right of the rail: the line and the blocks stand from the rail's own edge.
        val lead = if (layout.hasRail) RAIL_GAP else 0.dp
        // Under the page the row is in the floor, its line and the logo gone, and the art has softened into what the
        // page's blocks stand on.
        val paging = animateFloatAsState(if (pageOpen) 1f else 0f, eu.emufii.app.ui.beat(CONSOLE_IN_MS, androidx.compose.animation.core.LinearOutSlowInEasing), label = "page-rise")
        val rowPresence = remember(swap) { { swap.gamesPresence() * (1f - paging.value) } }
        val arranged = animateFloatAsState(if (arranging.edit.on) 1f else 0f, Motion.enter(), label = "row-arranged")
        // The floor runs to the window's foot: its front edge and the line along it stay off screen.
        val lipY = with(density) { window.toPx() } + 1f
        val stripBackdrop = rememberLayerBackdrop()
        PageArt(stripBackdrop)
        val soft = homePicture(eu.emufii.app.ui.theme.SurfacePage.current)
        // Unseen under the page's picture, what moves there still had every plate of the page drawn again.
        val covered by remember(soft) { derivedStateOf { soft != null && paging.value >= 1f } }
        val crisp = themedArt(ArtScreen.Main)
        val area = androidx.compose.ui.unit.DpSize(maxWidth, maxHeight)
        WindowBleed {
            Box(Modifier.fillMaxSize().layerBackdrop(stripBackdrop)) {
                ShelfRoom(if (adding) accentUi() else art?.let { coverTone(it) }, floorY, lipY, caseWidth = 0.dp, raised = { raised.value }, design = room + (window - h))
                val shelfTop = window - artFoot - (room - artFoot) * 0.5f
                SingleScreenWallpaper(shelfTop = if (art != null || app != null || adding) shelfTop else 0.dp, still = covered)
                HeroBackdrop(
                    art,
                    Modifier.fillMaxSize().graphicsLayer { alpha = if (soft == null) 1f - paging.value else 1f },
                    floorFrom = (window - artFoot) / window, melt = true, meltHeight = room - artFoot, adding = adding, app = app, still = covered, onHero = StageShown::hero,
                )
                if (soft != null && paging.value > 0f) HomePictureFace(soft) { paging.value }
                ThemeArtBackdrop(ArtScreen.Main)
                FootVeil(under + FOOT_LINE, Modifier.align(Alignment.BottomCenter))
            }
            if (soft != null && paging.value > 0f) HomePictureVeil { paging.value }
        }
        Column(Modifier.fillMaxSize().padding(start = shell.calculateStartPadding(dir), end = shell.calculateEndPadding(dir))) {
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(top = shell.calculateTopPadding()).padding(horizontal = 24.dp, vertical = LOGO_PAD),
                contentAlignment = Alignment.Center
            ) {
                val placement = eu.emufii.app.artwork.rememberLogoPlacement(art)
                BoxWithConstraints(Modifier.themeBlock("home.logo").fillMaxSize().graphicsLayer { alpha = (1f - paging.value) * (1f - arranged.value) }) {
                    // The logo's room runs down past this band to just over the row's grown case: the band alone,
                    // squeezed by the row, left a logo filling its height no place to go up or down.
                    val below = LOGO_PAD + headroom - LOGO_OVER_ROW
                    HeroLogo(
                        art,
                        maxWidth = maxWidth * (if (stacked) 0.86f else 0.56f),
                        maxHeight = maxHeight * 0.8f,
                        fontSize = (maxHeight.value * 0.24f).coerceIn(26f, 80f).sp,
                        adding = adding,
                        app = app,
                        placement = placement,
                        place = { at -> Modifier.logoPlace(at, below) },
                        modifier = Modifier.logoRoom(below),
                        onShown = StageShown::logo,
                    )
                }
            }
            LandOnChange(swap.apps)
            val gamesLive = !swap.apps && !appsOpen
            val appsLive = swap.apps && appsOpen
            Box(Modifier.themeBlock("home.shelf").riseIn(1)) {
                if (swap.row.isEmpty() && ui.query.isNotBlank()) {
                    NoMatch(ui.query, { if (swap.gamesLive) onCloseSearch() }, Modifier.fillMaxWidth().height(band).graphicsLayer { alpha = swap.gamesShown() })
                } else {
                    Shelf(
                        row = swap.row,
                        selected = swap.index,
                        onSelect = { if (swap.steady && swap.gamesLive) onSelect(it) },
                        onActivate = { if (swap.gamesLive) onActivate(it) },
                        onPress = { if (swap.gamesLive) onActivate(it) },
                        onLongPress = { if (swap.gamesLive) onMenu(it) },
                        cover = cover,
                        gap = cover * fit.gap,
                        gutter = layout.gutter,
                        enabled = gamesLive,
                        captionEndReserve = statusReserve,
                        onAnchor = onAnchor,
                        onFloor = { floorY = it },
                        navEpoch = swap.epoch,
                        presence = rowPresence,
                        listKey = swap.showing,
                        hold = { dir -> gamesLive && swap.steady && !ui.searchOpen && if (arranging.edit.on) arranging.step(dir, index) else leaveRow(dir, onPage, onApps) },
                        stand = swap.gamesStand,
                        onOwner = { swap.gamesOwner = it },
                        arranging = arranging,
                    )
                }
                // Under the games while they show: on top, its hidden icons took the taps meant for the cases.
                eu.emufii.app.ui.screens.library.AppsRow(
                    shelf = appsShelf,
                    favoritesOnly = swap.rayon == AppsRayon.Favorites,
                    icon = appsIcon,
                    feet = appsFeet,
                    width = rowWidth,
                    presence = swap.appsPresence,
                    enabled = true,
                    inert = !appsLive,
                    caps = pad,
                    navEpoch = rememberRounds(appsLive),
                    stand = swap.appsStand,
                    onOwner = { swap.appsOwner = it },
                    onOpen = onOpenApp,
                    onMenu = onAppMenu,
                    modifier = Modifier.matchParentSize().zIndex(if (swap.apps) 0f else -1f).reachingUp(appsBand - band),
                )
            }
            HomeFoot(
                ui = ui,
                arranging = arranging,
                chip = rowName(ui, index),
                onPage = onPage,
                onQuery = onQuery,
                onCloseSearch = onCloseSearch,
                onOptions = { if (appsOpen) onAppOptions() else onMenu(index) },
                onOpen = when {
                    appsOpen -> ({ appsShelf.current?.let(onOpenApp) })
                    adding -> null
                    else -> ({ onActivate(index) })
                },
                onApps = onApps,
                onApp = ui.row.getOrNull(index)?.app != null,
                appsShown = appsOpen,
                appTabs = appTabs,
                words = !stacked,
                modifier = Modifier
                    .padding(start = FOOT_START - lead, end = FOOT_END)
                    // Over the row, whose band took the taps on the line's upper half.
                    .zIndex(1f)
                    .graphicsLayer { alpha = 1f - paging.value }
                    .riseIn(2)
            )
            Spacer(Modifier.height(under))
        }
        eu.emufii.app.ui.screens.library.PageSheet(
            open = pageOpen,
            page = page,
            ui = ui,
            landOn = landOn,
            cursor = pageCursor,
            edit = pageEdit,
            actions = pageActions,
            area = area,
            padding = PaddingValues(
                start = shell.calculateStartPadding(dir),
                top = shell.calculateTopPadding() + if (layout.hasRail) PAGE_UNDER_STATUS else 8.dp,
                end = shell.calculateEndPadding(dir),
                bottom = under,
            ),
            gutter = FOOT_START,
            soft = soft != null && !crisp,
            modifier = Modifier.zIndex(4f).reachingBack(lead),
        )
        RowSide(
            arranging.edit, ui,
            PaddingValues(top = shell.calculateTopPadding() + if (layout.hasRail) PAGE_UNDER_STATUS else 8.dp, end = shell.calculateEndPadding(dir), bottom = under + FOOT_LINE),
            gutter = FOOT_START, panel = false, Modifier.zIndex(4f),
        )
    }
}

/** The player's own measure of the home row, in shares of a case: how large it stands, and the gap to the next one. */
private class RowFit(val size: Float, val gap: Float)

@Composable
private fun rowFit(): RowFit {
    val settings = SettingsStore.get(LocalContext.current)
    val size by settings.rowSize.collectAsStateWithLifecycle()
    val gap by settings.rowGap.collectAsStateWithLifecycle()
    return RowFit(size / 100f, gap / 100f)
}

private fun Modifier.reachingBack(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val wide = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + extra))
    layout(wide.width - extra, wide.height) { wide.placeRelative(-extra, 0) }
}

private fun Modifier.reachingUp(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val tall = measurable.measure(constraints.copy(minHeight = constraints.minHeight + extra, maxHeight = constraints.maxHeight + extra))
    layout(tall.width, tall.height - extra) { tall.placeRelative(0, -extra) }
}

/** Lifted clear of a soft keyboard that would cover it, riding up with it; where it stands otherwise. */
@Composable
private fun Modifier.aboveKeyboard(): Modifier {
    val ime = androidx.compose.foundation.layout.WindowInsets.ime
    val density = LocalDensity.current
    // Its own bottom, laid out where it stands, and the window's foot, in root pixels.
    val at = remember { floatArrayOf(Float.NaN, 0f) }
    return onGloballyPositioned {
        at[0] = it.boundsInRoot().bottom
        at[1] = it.findRootCoordinates().size.height.toFloat()
    }.offset {
        val keys = ime.getBottom(density)
        if (keys == 0 || at[0].isNaN()) return@offset androidx.compose.ui.unit.IntOffset.Zero
        androidx.compose.ui.unit.IntOffset(0, -(at[0] + KEYBOARD_GAP.toPx() - (at[1] - keys)).coerceAtLeast(0f).roundToInt())
    }
}

/** The apps' shelf the player asked for, none while the games are wanted. */
private fun appsRayon(open: Boolean, shelf: eu.emufii.app.ui.screens.library.AppsShelf): AppsRayon? =
    if (!open) null else if (shelf.favoritesOnly) AppsRayon.Favorites else AppsRayon.All

/** The cursor lands again when [key] changes, never when it is first read: the page's own landing has that. */
@Composable
private fun LandOnChange(key: Any?) {
    val first = remember { booleanArrayOf(true) }
    remember(key) {
        if (first[0]) first[0] = false else eu.emufii.app.ui.nav.Nav.land()
        key
    }
}

private const val APPS_SHARE_SINGLE = 0.82f
private const val APPS_SHARE_PANEL = 0.72f
private val APPS_ICON_MIN = 56.dp

/** How far the caption's plate sits inside its slot: the plate, not the slot, ends on the rail's foot. */
private val CAPTION_INSET = 10.dp
private val LOGO_PAD = 12.dp
private val LOGO_OVER_ROW = 12.dp
/** The page's first blocks stand under the status box, which keeps its corner of the screen. */
private val PAGE_UNDER_STATUS = 46.dp
private const val ART_REACH = 0.1f

/**
 * The logo placed in its band by [placement], free to grow past it and to go [below] its foot: x from edge to edge,
 * y from the top of the band (-1) through its usual middle (0) to [below] under the band (1). It lays out inside
 * [logoRoom]'s area, [below] beyond the band on both sides: a fading logo is drawn in a layer cut to its bounds,
 * and one reaching past the band lost its foot until the fade was over.
 */
private fun Modifier.logoPlace(placement: eu.emufii.app.artwork.LogoPlacement, below: Dp): Modifier = layout { measurable, constraints ->
    val extra = below.roundToPx()
    val w = constraints.maxWidth
    val total = constraints.maxHeight
    val h = (total - extra * 2).coerceAtLeast(0)
    val logo = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = h + extra))
    layout(w, total) {
        val x = (w - logo.width) * (placement.x + 1f) / 2f
        val middle = (h - logo.height) / 2f
        val y = if (placement.y <= 0f) middle * (1f + placement.y) else middle + (h + extra - logo.height - middle) * placement.y
        logo.place(x.roundToInt(), extra + y.roundToInt())
    }
}

/** The band with [below] more room above and under it, for [logoPlace]; the band keeps its own size in the page. */
private fun Modifier.logoRoom(below: Dp): Modifier = layout { measurable, constraints ->
    val extra = below.roundToPx()
    val room = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight + extra * 2))
    layout(constraints.maxWidth, constraints.maxHeight) { room.place(0, -extra) }
}
/** The Thor's height on the design canvas. */
private val ROW_ROOM = 468.3.dp
private val KEYBOARD_GAP = 10.dp
/** The search field is taller than the line it opens on. */
private val SEARCH_LIFT = 10.dp
private val NOTCH_CLEAR = 4.dp

private fun leaveRow(dir: eu.emufii.app.ui.nav.NavDir, onPage: () -> Unit, onApps: () -> Unit): Boolean = when (dir) {
    eu.emufii.app.ui.nav.NavDir.Down -> { onPage(); true }
    eu.emufii.app.ui.nav.NavDir.Up -> { onApps(); true }
    else -> false
}

@Composable
private fun rowName(ui: LibraryUiState, index: Int): String = if (index < ui.opening) stringResource(R.string.page_recent) else restName(ui)

@Composable
private fun restName(ui: LibraryUiState): String = eu.emufii.app.ui.screens.library.pileName(ui.tab.pile ?: ui.rest, ui.folders)

/**
 * The line under the row: what the row shows, the page under it and the apps over it, then the keys. The search field
 * takes its start while it is open.
 */
@Composable
private fun HomeFoot(
    ui: LibraryUiState,
    arranging: RowArranging,
    chip: String,
    onPage: () -> Unit,
    onQuery: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onOptions: () -> Unit,
    onOpen: (() -> Unit)?,
    onApps: () -> Unit,
    onApp: Boolean,
    appsShown: Boolean,
    appTabs: eu.emufii.app.ui.screens.library.AppTabs,
    words: Boolean,
    modifier: Modifier = Modifier,
) {
    val pad = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    FootLine(modifier, end = {
        if (arranging.edit.on) return@FootLine RowEditKeys(arranging.edit, pad)
        if (ui.searchOpen || !appsShown && ui.games.isEmpty()) return@FootLine
        if (!appsShown) RowEditKey(arranging.edit, pad, words)
        FootKey("Y".takeIf { pad }, stringResource(R.string.library_hint_multi), onOptions, Modifier.themeBlock("home.options"), word = words)
        if (pad && onOpen != null) FootKey("A", stringResource(if (appsShown || onApp) R.string.panel_hint_open else R.string.library_play), onOpen)
    }) {
        if (ui.searchOpen) SearchField(
            value = ui.typed, onValueChange = onQuery, onClose = onCloseSearch,
            modifier = Modifier.weight(1f).offset(y = -SEARCH_LIFT).aboveKeyboard(),
        ) else if (arranging.edit.on) FootChip(stringResource(R.string.row_editing))
        else RowWays(ui, chip, onPage, onApps, appsShown, appTabs, pad, words)
    }
}

@Composable
private fun RowEditKey(edit: RowEdit<*>, pad: Boolean, word: Boolean) =
    FootKey("X".takeIf { pad }, stringResource(R.string.page_edit), edit::start, glyph = eu.emufii.app.ui.screens.settings.SettingGlyph.Pen, word = word)

/** What the row shows and the ways off it; while it shows the apps, their shelf and the way back to the games. */
@Composable
private fun RowWays(
    ui: LibraryUiState,
    chip: String,
    onPage: () -> Unit,
    onApps: () -> Unit,
    appsShown: Boolean,
    appTabs: eu.emufii.app.ui.screens.library.AppTabs,
    pad: Boolean,
    words: Boolean,
) {
    Box(Modifier.themeBlock("home.strip")) {
        if (appsShown) FootChip(
            stringResource(if (appTabs.favoritesOnly) R.string.library_tab_favorites else R.string.panel_apps),
            if (appTabs.favoritesOnly) appTabs.favorites else appTabs.all,
        ) { appTabs.onPick(!appTabs.favoritesOnly) }
        else FootChip(chip, ui.games.size.takeIf { ui.tab.pile != null }, onPage)
    }
    if (!appsShown) FootWay(stringResource(R.string.page_open), up = false, onPage)
    FootWay(
        stringResource(if (appsShown) R.string.apps_hint_games else R.string.panel_apps), up = !appsShown, onApps,
        Modifier.themeBlock("home.apps"), letter = "B".takeIf { appsShown && pad }, word = words || appsShown,
    )
}

/**
 * Two screens, bottom: the cases on a shelf in a dark room lit by the selected cover, the open pile's name or the way
 * down to the page under them with the app folder beside it, the pad's keys at the foot, and the page over it all.
 */
@Composable
private fun PanelCarousel(
    ui: LibraryUiState,
    index: Int,
    art: Rom?,
    onSelect: (Int) -> Unit,
    onActivate: (Int) -> Unit,
    onPress: (Int) -> Unit,
    gameOpen: Boolean,
    launchShade: Boolean,
    gamePrepared: Boolean,
    gameCard: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
    appsOpen: Boolean,
    appsShelf: eu.emufii.app.ui.screens.library.AppsShelf,
    appTabs: eu.emufii.app.ui.screens.library.AppTabs,
    onApps: () -> Unit,
    onOpenApp: (eu.emufii.app.ui.screens.library.LauncherApp) -> Unit,
    onAppMenu: (eu.emufii.app.ui.screens.library.LauncherApp) -> Unit,
    appMenuOpen: Boolean,
    appCard: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
    onDismiss: () -> Unit,
    onClearSearch: () -> Unit,
    zoom: @Composable () -> Unit,
    onAnchor: (Rect) -> Unit,
    optionsHint: androidx.compose.runtime.MutableState<Rect?>,
    arranging: RowArranging,
    hold: ((eu.emufii.app.ui.nav.NavDir) -> Boolean)?,
    zoomActive: Boolean,
    page: eu.emufii.app.ui.screens.library.HomePage,
    pageOpen: Boolean,
    landOn: eu.emufii.app.ui.screens.library.PileId?,
    onPage: () -> Unit,
    pageCursor: eu.emufii.app.ui.screens.library.PageCursor,
    pageEdit: eu.emufii.app.ui.screens.library.PageEdit,
    pageActions: eu.emufii.app.ui.screens.library.PageActions,
) {
    // Another console, or the apps: the cases sink into the shelf, the next row rises from it. The old row is held until it is gone.
    val swap = rememberShelfSwap(ui.tab, ui.row, index, appsRayon(appsOpen, appsShelf))
    val tone = art?.let { coverTone(it) }
    var floorY by remember { mutableFloatStateOf(0f) }
    // The floor runs past the panel's foot, as on one screen: no front edge crosses the panel above the consoles.
    val lipY = androidx.compose.ui.platform.LocalView.current.rootView.height.toFloat() + 1f
    var yHint by optionsHint
    var appsYHint by remember { mutableStateOf<Rect?>(null) }
    val gameClock = rememberOptionsClock(gameOpen)
    val appClock = rememberPopupClock(appMenuOpen)
    val density = LocalDensity.current
    val context = LocalContext.current
    // An overlay closing renews the shelf's stop, so the landing finds it; the shelf itself is never rebuilt.
    val overlay = gameOpen || appMenuOpen
    val rounds = remember { intArrayOf(0, 0) }
    // A held-up case keeps the cursor on its own buttons: the shelf under it takes no move until it is back. Nor
    // while the apps stand in the games' place, or the page over the row.
    val blocked = overlay || zoomActive || appsOpen || swap.apps || pageOpen || arranging.edit.panel != null
    if (!blocked && rounds[1] == 1) rounds[0]++
    rounds[1] = if (blocked) 1 else 0
    val veil = remember(gameClock, appClock) {
        derivedStateOf { maxOf(gameClock.value, appClock.value) * eu.emufii.app.ui.screens.library.PopupTokens.VEIL }
    }
    val veiled by remember(veil) { derivedStateOf { veil.value > 0f } }
    // Under the page the row is in the floor, its line and its keys gone: the page stands in their place.
    val paging = animateFloatAsState(if (pageOpen) 1f else 0f, eu.emufii.app.ui.beat(CONSOLE_IN_MS, androidx.compose.animation.core.LinearOutSlowInEasing), label = "page-rise")
    val rowPresence = remember(swap) { { swap.gamesPresence() * (1f - paging.value) } }
    val arranged = animateFloatAsState(if (arranging.edit.on) 1f else 0f, Motion.enter(), label = "row-arranged")
    BoxWithConstraints(Modifier.fillMaxSize().sceneInput(LocalArtScene.current.input)) {
        // The Thor's panel is 538 x 468 dp: a 159 dp cover leaves the row's line and the keys theirs.
        val fit = rowFit()
        val cover = ((maxHeight * 0.34f).coerceIn(96.dp, 180.dp) * fit.size)
            .coerceAtMost(eu.emufii.app.ui.screens.library.coverIn(maxHeight - PANEL_CAPTION - PANEL_KEYS))
        val width = maxWidth
        val band = eu.emufii.app.ui.screens.library.shelfBand(cover)
        // The apps cast their own shadows, each under its icon: the room's, as wide as a case, goes with the games.
        val stripBackdrop = eu.emufii.app.ui.rememberWalledPane(eu.emufii.app.ui.screens.library.roomWall())
        PageArt(stripBackdrop)
        val soft = homePicture(eu.emufii.app.ui.theme.SurfaceNames.PANEL)
        val covered by remember(soft) { derivedStateOf { soft != null && paging.value >= 1f } }
        val crisp = themedArt(ArtScreen.Panel)
        val area = androidx.compose.ui.unit.DpSize(maxWidth, maxHeight)
        Box(Modifier.matchParentSize().layerBackdrop(stripBackdrop)) {
            LibraryWallpaper(opacity = 0.55f, opaqueRoom = roomWallIsOpaque(), still = covered) { opacity ->
                ShelfRoom(
                    tone, floorY, lipY, caseWidth = cover * 1.15f,
                    modifier = Modifier.graphicsLayer { alpha = opacity; compositingStrategy = CompositingStrategy.Offscreen },
                    light = { 1f - veil.value * LIGHT_DIP },
                    caseShadow = rowPresence,
                )
            }
            if (soft != null && paging.value > 0f) HomePictureFace(soft) { paging.value }
            ThemeArtBackdrop(ArtScreen.Panel)
            FootVeil(FOOT_LINE, Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = paging.value })
        }
        if (soft != null && paging.value > 0f) HomePictureVeil { paging.value }
        eu.emufii.app.ui.sky.PanelStatusBox()
        // What the cards come out over is part of the glass they are cut from, and recorded only while one is out.
        val out = (overlay || veiled) && !eu.emufii.app.ui.sky.oledInk()
        val row = rememberLayerBackdrop()
        val sheet = rememberLayerBackdrop()
        Column(Modifier.fillMaxSize().then(if (out) Modifier.layerBackdrop(row) else Modifier).padding(bottom = 10.dp)) {
            Spacer(Modifier.weight(1f))
            LandOnChange(swap.apps)
            val appsLive = swap.apps && appsOpen
            Box {
                if (swap.row.isEmpty() && ui.query.isNotBlank()) {
                    NoMatch(ui.query, { if (swap.gamesLive) onClearSearch() }, Modifier.fillMaxWidth().height(band + PANEL_CAPTION).graphicsLayer { alpha = swap.gamesShown() })
                } else {
                    Shelf(
                        row = swap.row,
                        selected = swap.index,
                        onSelect = { if (swap.steady && swap.gamesLive) onSelect(it) },
                        onActivate = { if (swap.gamesLive) onActivate(it) },
                        onPress = { if (swap.gamesLive) onPress(it) },
                        onLongPress = { if (swap.gamesLive) onPress(it) },
                        cover = cover,
                        gap = cover * fit.gap,
                        gutter = 20.dp,
                        enabled = !blocked,
                        centredIn = width,
                        onAnchor = onAnchor,
                        onFloor = { floorY = it },
                        navEpoch = rounds[0],
                        presence = rowPresence,
                        listKey = swap.showing,
                        hold = { dir ->
                            hold?.invoke(dir) == true || !blocked && swap.gamesLive && swap.steady &&
                                if (arranging.edit.on) arranging.step(dir, index) else leaveRow(dir, onPage, onApps)
                        },
                        stand = swap.gamesStand,
                        onOwner = { swap.gamesOwner = it },
                        arranging = arranging,
                        caption = { Spacer(Modifier.height(PANEL_CAPTION)) }
                    )
                }
                // Under the games while they show: on top, its hidden icons took the taps meant for the cases.
                eu.emufii.app.ui.screens.library.AppsRow(
                    shelf = appsShelf,
                    favoritesOnly = swap.rayon == AppsRayon.Favorites,
                    icon = (cover * APPS_SHARE_PANEL).coerceIn(84.dp, 124.dp),
                    feet = PANEL_CAPTION + eu.emufii.app.ui.screens.library.shelfHeadroom(cover),
                    width = width,
                    presence = swap.appsPresence,
                    enabled = !overlay,
                    inert = !appsLive,
                    caps = false,
                    navEpoch = rememberRounds(appsLive && !overlay),
                    lettersDown = false,
                    stand = swap.appsStand,
                    onOwner = { swap.appsOwner = it },
                    onOpen = onOpenApp,
                    onMenu = onAppMenu,
                    modifier = Modifier.matchParentSize().zIndex(if (swap.apps) 0f else -1f),
                )
            }
            Spacer(Modifier.weight(0.3f))
            val beside = arranging.edit.panel != null
            Row(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(end = if (beside) eu.emufii.app.ui.screens.library.PANEL_WIDTH + PANEL_GUTTER else 0.dp)
                    .graphicsLayer { alpha = 1f - paging.value },
                horizontalArrangement = Arrangement.spacedBy(13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (arranging.edit.on) {
                    if (!beside) FootChip(stringResource(R.string.row_editing))
                    RowEditKeys(arranging.edit, pad = true)
                } else {
                    RowWays(ui, rowName(ui, index), onPage, onApps, appsOpen, appTabs, pad = true, words = true)
                    if (!appsOpen && ui.games.isNotEmpty()) RowEditKey(arranging.edit, pad = true, word = true)
                }
            }
            Spacer(Modifier.height(10.dp))
            ShelfHints(
                Modifier.fillMaxWidth(), onYHint = { yHint = it }, onAppsYHint = { appsYHint = it },
                games = { swap.gamesShown() * (1f - paging.value) * (1f - arranged.value) }, apps = swap.appsShown,
                onApp = swap.row.getOrNull(swap.index)?.app != null,
            )
        }
        eu.emufii.app.ui.screens.library.PageSheet(
            open = pageOpen,
            page = page,
            ui = ui,
            landOn = landOn,
            cursor = pageCursor,
            edit = pageEdit,
            actions = pageActions,
            area = area,
            padding = PaddingValues(top = eu.emufii.app.ui.sky.PANEL_STATUS_CLEAR, bottom = 6.dp),
            gutter = 12.dp,
            soft = soft != null && !crisp,
            panel = true,
            epoch = rememberRounds(pageOpen && !overlay),
            modifier = if (out) Modifier.layerBackdrop(sheet) else Modifier,
        )
        RowSide(arranging.edit, ui, PaddingValues(top = eu.emufii.app.ui.sky.PANEL_STATUS_CLEAR, bottom = 6.dp), gutter = PANEL_GUTTER, panel = true)

        ThemeArtBackdrop(ArtScreen.Panel, ArtSurface.Foreground, Modifier.matchParentSize())
        if (overlay || veiled || launchShade) Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (launchShade) maxOf(veil.value, eu.emufii.app.ui.components.PHYSICAL_LAUNCH_DIM) else veil.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .background(if (launchShade) Color.Black else eu.emufii.app.ui.screens.library.PopupTokens.veilInk)
                .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = overlay, onClick = onDismiss)
        )
        // The hint a card grows from stays clear of the veil while the card is there: not over the page, which hides it.
        if (!pageOpen) HintAboveVeil(yHint, gameClock, "Y", stringResource(R.string.library_hint_multi))
        val appHint = if (swap.apps) appsYHint else yHint
        HintAboveVeil(appHint, appClock, "Y", stringResource(R.string.library_hint_multi))

        eu.emufii.app.ui.GlassPane(rememberCombinedBackdrop(stripBackdrop, row, sheet)) {
            CarouselOptionsCard(
                open = gameOpen,
                anchor = yHint,
                width = eu.emufii.app.ui.screens.library.GAME_CARD_WIDTH,
                edge = tone ?: Color.Transparent,
                clock = gameClock,
                prepared = gamePrepared,
                modifier = Modifier.zIndex(if (gameOpen) 2f else 1f),
                content = gameCard
            )
            eu.emufii.app.ui.screens.library.GrowCard(
                open = appMenuOpen,
                anchor = appHint,
                edge = Color.Transparent,
                clock = appClock,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(if (appMenuOpen) 2f else 1f)
                    .padding(top = eu.emufii.app.ui.sky.PANEL_STATUS_CLEAR, bottom = 36.dp)
                    .width(eu.emufii.app.ui.screens.library.APP_CARD_WIDTH)
                    .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
                content = appCard
            )
        }
        if (zoomActive) Box(Modifier.matchParentSize().zIndex(5f)) { zoom() }
    }
}

/** Whether the theme stands art of its own on [screen]: sharp, it wants the blur a soft picture does without. */
@Composable
private fun themedArt(screen: ArtScreen): Boolean {
    val context = LocalContext.current
    val project by ThemeArtStore.get(context).project.collectAsStateWithLifecycle()
    val mix by ThemeStore.mix.collectAsStateWithLifecycle()
    return project.layers.any { it.screen == screen && it.surface == ArtSurface.Background && it.theme == ThemeArtStore.backdrop(mix) }
}

/** The cover the image studio is trying on, large over the stage: the top screen has no tile of its own to show it in. */
@Composable
private fun CoverTryOn(rom: Rom?) {
    val tried = eu.emufii.app.artwork.ArtPreview.cover?.takeIf { rom != null && eu.emufii.app.artwork.ArtPreview.key == eu.emufii.app.artwork.GameArt.keyOf(rom) }
    val held = remember { arrayOfNulls<String>(1) }
    if (tried != null) held[0] = tried
    androidx.compose.animation.AnimatedVisibility(
        visible = tried != null,
        enter = androidx.compose.animation.fadeIn(tween(OVERLAY_IN_MS)),
        exit = androidx.compose.animation.fadeOut(tween(OVERLAY_OUT_MS)),
        modifier = Modifier.fillMaxSize()
    ) {
        eu.emufii.app.ui.screens.library.StageVeil(0.55f) {
            androidx.compose.animation.Crossfade(targetState = held[0], animationSpec = tween(OVERLAY_IN_MS), label = "cover-try") { url ->
                coil3.compose.AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier.size(COVER_TRY).clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                )
            }
        }
    }
}

/** Two screens: the name being typed, large on the top screen, while its keyboard is on the panel. */
@Composable
private fun NameStage(entry: eu.emufii.app.ui.screens.library.NameEntry, shown: Boolean) {
    androidx.compose.animation.AnimatedVisibility(
        visible = shown,
        enter = androidx.compose.animation.fadeIn(tween(OVERLAY_IN_MS)),
        exit = androidx.compose.animation.fadeOut(tween(OVERLAY_OUT_MS)),
        modifier = Modifier.fillMaxSize().zIndex(9f)
    ) {
        eu.emufii.app.ui.screens.library.StageVeil(0.72f, Modifier.padding(horizontal = 48.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.edit_name).uppercase(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp,
                    color = eu.emufii.app.ui.theme.accentUi()
                )
                eu.emufii.app.ui.screens.library.NameLine(entry.text, 36.sp)
                Text(stringResource(R.string.card_name_hint), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun HintAboveVeil(at: Rect?, clock: PopupClock, key: String, label: String) {
    if (at == null) return
    val visible by remember(clock) { derivedStateOf { clock.value > 0f } }
    if (!visible) return
    val origin = remember { floatArrayOf(0f, 0f) }
    Box(
        Modifier
            .onGloballyPositioned {
                origin[0] = it.positionInRoot().x - it.positionInParent().x
                origin[1] = it.positionInRoot().y - it.positionInParent().y
            }
            .offset { androidx.compose.ui.unit.IntOffset((at.left - origin[0]).toInt(), (at.top - origin[1]).toInt()) }
            .graphicsLayer { alpha = (clock.value * 2f).coerceAtMost(1f) }
    ) {
        // The veil is dark in both themes.
        if (LocalEmufiiDarkTheme.current) eu.emufii.app.ui.screens.library.PanelHint(key, label)
        else eu.emufii.app.ui.screens.library.PanelHint(key, label, ink = Color.White, floor = eu.emufii.app.ui.screens.library.PopupTokens.veilInk)
    }
}

private const val OVERLAY_IN_MS = 150
private const val LIGHT_DIP = 0.6f
private val LOGO_CLEAR = 40.dp
private val COVER_TRY = 300.dp
private const val CONSOLE_IN_MS = 280
private const val OVERLAY_OUT_MS = 110

private fun onMenuAction(
    closeMenu: (Rom?) -> Unit,
    pickIcon: (Rom?) -> Unit,
    rename: (Rom?) -> Unit,
    hide: (Rom?) -> Unit,
    edit: (Rom?) -> Unit,
    rom: Rom,
    action: TileAction,
) {
    closeMenu(null)
    when (action) {
        TileAction.ICON -> pickIcon(rom)
        TileAction.RENAME -> rename(rom)
        TileAction.HIDE -> hide(rom)
        TileAction.EDIT -> edit(rom)
    }
}

/** Grid and list: tabs (or the search field) on the left, the tool bank on the right. */
@Composable
private fun TopRow(
    ui: LibraryUiState,
    onTab: (eu.emufii.app.ui.screens.library.LibraryTab) -> Unit,
    onOpenSearch: () -> Unit,
    onQuery: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onPickLayout: (LibraryLayout) -> Unit,
    onPickSort: (LibrarySort) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m)
    ) {
        Box(Modifier.weight(1f)) {
            if (ui.searchOpen) {
                SearchField(value = ui.typed, onValueChange = onQuery, onClose = onCloseSearch, modifier = Modifier.fillMaxWidth())
            } else {
                ConsoleStripTabs(consoles = ui.consoles, total = ui.total, favorites = ui.favorites, order = ui.tabOrder, selected = ui.tab, onSelect = onTab, fontSize = 15.sp)
            }
        }
        ToolBank {
            if (!ui.searchOpen) {
                SearchChip(onClick = onOpenSearch)
                BankSeam()
            }
            ViewChip(layout = ui.layout, onPickLayout = onPickLayout, sort = ui.sort, onPickSort = onPickSort)
            BankSeam()
            AddGamesChip(onAdd)
        }
    }
}

@Composable
private fun NoMatch(query: String, onClear: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            Modifier.glass(RoundedCornerShape(18.dp), lift = Lift.card).padding(horizontal = 26.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (query.isBlank()) stringResource(R.string.library_tab_empty) else stringResource(R.string.library_search_none, query.trim()),
                fontSize = 17.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            if (query.isNotBlank()) OnGlass { SkyGhostButton(label = stringResource(R.string.library_clear_search), onClick = onClear) }
        }
    }
}

@Composable
private fun EmptyLibrary(title: String, body: String, onAdd: () -> Unit, onPickFolder: () -> Unit, onRescan: (() -> Unit)?) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(LocalShellPadding.current)
            .fadingScroll()
            .padding(horizontal = Spacing.xxl, vertical = Spacing.xl),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).glass(RoundedCornerShape(24.dp)).padding(horizontal = 32.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.m),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            OnGlass {
                Box(Modifier.size(64.dp).riseIn(0).background(wellInk(), CircleShape), contentAlignment = Alignment.Center) {
                    FolderMark(size = 30.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(title, fontSize = 24.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, modifier = Modifier.riseIn(1))
                Text(
                    body,
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.riseIn(2)
                )
                FlowRow(
                    Modifier.padding(top = 6.dp).riseIn(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SkyPrimaryButton(label = stringResource(R.string.library_add_games), onClick = onAdd)
                    SkyGhostButton(label = stringResource(R.string.lib_choose_folder), onClick = onPickFolder)
                    if (onRescan != null) SkyGhostButton(label = stringResource(R.string.library_rescan), onClick = onRescan)
                }
            }
        }
    }
}

private const val ART_SETTLE_MS = 260L

/** The consoles whose case model is parsed, from the splash's pass on: null until the library first shows. */
private object ShelfConsoles {
    var warmed: Set<eu.emufii.app.library.Console>? = null
}
private const val PHYSICAL_PRELOAD_MS = 900L
private const val NEIGHBOR_JINGLE_IDLE_MS = 600L

private object StageShown {
    fun hero() = eu.emufii.app.artwork.ArtworkPreload.stageShown()
    fun logo() = eu.emufii.app.artwork.ArtworkPreload.mark("stage-logo")
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal suspend fun Lifecycle.awaitShelfIdle(idleMs: Long = STAGE_IDLE_MS) {
    currentStateFlow.mapLatest { state ->
        if (state != Lifecycle.State.RESUMED) return@mapLatest false
        snapshotFlow { eu.emufii.app.ui.SplashGate.pending }.first { !it }
        var quietSince = android.os.SystemClock.uptimeMillis()
        while (true) {
            val now = android.os.SystemClock.uptimeMillis()
            val moving = ShelfFinger.down || CaseZoom.row?.scrolling?.invoke() == true
            if (moving) quietSince = now
            val remaining = idleMs - (now - maxOf(quietSince, Nav.lastInputAt))
            if (remaining <= 0L) break
            delay(if (moving) STAGE_POLL_MS else remaining)
        }
        true
    }.first { it }
}

private const val LAUNCH_WARM_MS = 3_500L
private const val LAYOUT_SETTLE_FRAMES = 30
private const val STAGE_IDLE_MS = 1_500L
private const val STAGE_POLL_MS = 50L
private const val PREPARE_IDLE_MS = 700L
private const val INSPECT_IDLE_MS = 5_000L
private val STRIP = 40.dp
private val CAPTION = 46.dp
private val PANEL_CAPTION = 62.dp
private val PANEL_GUTTER = 12.dp
/** The row's ways and the pad's keys, at the panel's foot. */
private val PANEL_KEYS = 92.dp

