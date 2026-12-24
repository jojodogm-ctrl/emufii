package eu.emufii.app.ui.screens.music

import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.audio.BedTrack
import eu.emufii.app.audio.JukeboxController.Mode
import eu.emufii.app.audio.Mixer
import eu.emufii.app.audio.MixerChannel
import eu.emufii.app.library.Rom
import eu.emufii.app.music.AlbumIndex
import eu.emufii.app.music.GameAlbum
import eu.emufii.app.music.GameAlbums
import eu.emufii.app.music.JukeboxCatalog
import eu.emufii.app.music.JukeboxLibrary
import eu.emufii.app.music.MusicFavorites
import eu.emufii.app.music.TrackTitles
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.Soundtrack
import eu.emufii.app.ui.SplashGate
import eu.emufii.app.ui.components.SCROLL_FADE
import eu.emufii.app.ui.components.scrollFade
import eu.emufii.app.ui.dual.DualOverlay
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavGroup
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavPanelOf
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.nav.RING_ROOM
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.rememberListNavOwner
import eu.emufii.app.ui.nav.ringWindow
import eu.emufii.app.ui.notify.Notice
import eu.emufii.app.ui.notify.NoticeLead
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.ConsoleCount
import eu.emufii.app.ui.screens.library.PopupHint
import eu.emufii.app.ui.screens.library.RingFollowsScroll
import eu.emufii.app.ui.screens.library.mediaStreamAudible
import eu.emufii.app.ui.screens.library.soundtrackTracks
import eu.emufii.app.ui.screens.library.tabOrder
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.friends.touchOnly
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.InsetShape
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberAlbumIndex(games: List<Rom>?): State<AlbumIndex> {
    val context = LocalContext.current.applicationContext
    val keys by GameAlbums.keysRevision.collectAsStateWithLifecycle()
    val index = remember(context, games, keys) { mutableStateOf(AlbumIndex(pending = games?.size?.coerceAtLeast(1) ?: 1)) }
    LaunchedEffect(index) {
        if (games != null) GameAlbums.index(context, games).collect { index.value = it }
    }
    return index
}

@Composable
internal fun rememberJukebox(library: State<AlbumIndex>): State<JukeboxLibrary> {
    val context = LocalContext.current.applicationContext
    val catalog = remember(context) { JukeboxCatalog.get(context) }
    val settings = catalog.state.collectAsStateWithLifecycle()
    val keys = remember(context) { MusicFavorites.get(context).keys }.collectAsStateWithLifecycle()
    val titles = TrackTitles.revision.collectAsStateWithLifecycle()
    val initial = remember { JukeboxLibrary(AlbumIndex(pending = 1)) }
    val result = remember { mutableStateOf(initial) }
    val foreground by AppForeground.launcherVisible.collectAsStateWithLifecycle()
    LaunchedEffect(catalog, foreground) {
        if (foreground) catalog.refresh()
    }
    LaunchedEffect(library, catalog) {
        snapshotFlow { Triple(library.value, settings.value, titles.value) }.collectLatest { (index, options) ->
            result.value = catalog.library(index, options)
        }
    }
    LaunchedEffect(catalog) {
        snapshotFlow { result.value to keys.value }.collect { (snapshot, favorites) ->
            if (snapshot === initial) return@collect
            Soundtrack.update(snapshot.all, favorites, snapshot.personal.mapTo(mutableSetOf()) { it.key })
        }
    }
    return result
}

@Composable
internal fun SoundtrackHost(games: List<Rom>, library: State<AlbumIndex>, inLibrary: Boolean, inPlayer: Boolean) {
    val context = LocalContext.current
    val atmosphere = remember(context) { Atmosphere.get(context) }
    val musicOn by atmosphere.music.collectAsStateWithLifecycle()
    val soundtrackOn by atmosphere.soundtrack.collectAsStateWithLifecycle()
    val volume by atmosphere.musicVolume.collectAsStateWithLifecycle()
    val mixer by remember(context) { Mixer.get(context).state }.collectAsStateWithLifecycle()
    val launcherVisible by AppForeground.launcherVisible.collectAsStateWithLifecycle()
    val audible = mediaStreamAudible(context)
    // The mixer's level, not its gain: a voice-chat duck lowers the music, it must not restart it.
    val level = mixer.level(MixerChannel.MUSIC)
    val plays = (inPlayer || inLibrary && audible) && musicOn && soundtrackOn && volume > 0 && !level.muted && level.percent > 0 &&
        launcherVisible && !SplashGate.pending
    val latest by rememberUpdatedState(games)
    val playerOpen by rememberUpdatedState(inPlayer)
    LaunchedEffect(plays) {
        if (plays) Soundtrack.play(context, { playerOpen }) { withContext(Dispatchers.IO) { soundtrackTracks(context, latest) } }
    }
    val titlesOn by atmosphere.trackTitles.collectAsStateWithLifecycle()
    LaunchedEffect(library, titlesOn) {
        if (!titlesOn) return@LaunchedEffect
        snapshotFlow { library.value.albums }.collectLatest { albums ->
            while (true) {
                for (album in albums) {
                    currentCoroutineContext().ensureActive()
                    runCatching { TrackTitles.fetch(context, album) }
                }
                delay(TITLES_RETRY_MS)
            }
        }
    }
}

internal fun musicGameFaces(games: List<Rom>, entries: List<Rom>): Map<String, Rom> = buildMap {
    games.forEach { put(it.libraryKey, it) }
    entries.forEach { entry ->
        put(entry.libraryKey, entry)
        entry.versions.forEach { put(it.libraryKey, entry) }
    }
}

private enum class MusicView { Browse, Manage, Hidden, Queue }

private data class Shelf(
    val tab: MusicTab,
    val albums: List<GameAlbum>,
    val selected: Int,
    val tracks: List<BedTrack>,
    val pending: Int,
    val view: MusicView,
) {
    val album get() = albums.getOrNull(selected)
    val editing get() = view == MusicView.Manage
    val page get() = when {
        view == MusicView.Queue || view == MusicView.Hidden -> view.name
        tab.personal || tab.favorites -> tab.token
        album == null -> "empty"
        else -> "albums"
    }
}

@Composable
internal fun MusicIndex(library: JukeboxLibrary, faces: Map<String, Rom>, active: Boolean, onBack: () -> Unit, opacity: () -> Float) {
    val context = LocalContext.current
    val catalog = remember(context) { JukeboxCatalog.get(context) }
    val settings by catalog.state.collectAsStateWithLifecycle()
    val store = remember(context) { MusicFavorites.get(context) }
    val favoriteKeys by store.keys.collectAsStateWithLifecycle()
    val favorites = remember(library, favoriteKeys) { library.favorites(favoriteKeys) }
    val state by Soundtrack.queue.collectAsStateWithLifecycle()
    val moving = rememberAnimationsEnabled()
    var openingFrame by remember(moving) { mutableIntStateOf(if (moving) 0 else OPEN_FRAMES) }
    LaunchedEffect(moving) {
        if (moving) for (frame in 1..OPEN_FRAMES) withFrameNanos { openingFrame = frame }
    }
    val albums = remember(library, faces) {
        library.albums.sortedBy { (faces[it.rom.libraryKey] ?: it.rom).sortName }
    }
    val order by remember(context) { SettingsStore.get(context).tabOrder }.collectAsStateWithLifecycle()
    val tabs = remember(albums, order) {
        val counts = albums.groupingBy { it.rom.console }.eachCount().map { ConsoleCount(it.key, it.value) }
        tabOrder(counts, 0, order).map { MusicTab(it.console) }.toMutableList().apply {
            val afterAll = indexOfFirst { it.console == null } + 1
            add(afterAll, MusicTab(favorites = true))
            add(afterAll + 1, MusicTab(personal = true))
        }
    }
    val updates = remember(active) { if (active) Soundtrack.nowPlaying else emptyFlow() }
    val playback = updates.collectAsStateWithLifecycle(initialValue = Soundtrack.nowPlaying.value)
    val playing by remember(playback) { derivedStateOf { playback.value?.track } }
    val entryTrack = remember(active) {
        Soundtrack.nowPlaying.value?.takeIf { active && !it.paused }?.track?.takeIf { it.file != null }
    }
    var reveal by remember(active) { mutableStateOf(entryTrack != null) }
    var tabToken by rememberSaveable { mutableStateOf<String?>(null) }
    var albumKey by rememberSaveable { mutableStateOf<String?>(null) }
    var view by rememberSaveable { mutableStateOf(MusicView.Browse) }
    var direction by remember { mutableIntStateOf(1) }
    var albumDirection by remember { mutableIntStateOf(1) }
    val tab = tabs.find { it.token == tabToken } ?: if (tabToken == null && library.personal.isNotEmpty() &&
        (albums.isEmpty() && library.pending == 0 || library.personal.any { it.key == playing?.key })) {
        MusicTab(personal = true)
    } else MusicTab()
    LaunchedEffect(tab, library.pending) {
        if (tabToken == null && (library.pending == 0 || tab.personal)) tabToken = tab.token
    }
    val opening = entryTrack?.takeIf { reveal && !tab.personal && !tab.favorites &&
        library.tracksByAlbum[it.game]?.any { song -> song.key == it.key } == true &&
        (tab.console == null || tab.console.name == it.console) }
    val shown = remember(tab, albums) {
        if (tab.console == null) albums else albums.filter { it.rom.console == tab.console }
    }
    val target = opening?.game ?: albumKey
    val selected = remember(shown, target) { shown.indexOfFirst { it.rom.libraryKey == target }.coerceAtLeast(0) }
    val album = shown.getOrNull(selected)
    val queue = when {
        tab.favorites -> favorites
        tab.personal -> library.personal
        else -> library.tracksByAlbum[album?.rom?.libraryKey].orEmpty()
    }
    fun finishEntry() {
        if (opening != null) albumKey = opening.game
        reveal = false
    }
    fun selectShelf(next: MusicTab, step: Int = tabs.indexOf(next) - tabs.indexOf(tab)) {
        if (next == tab) return
        finishEntry()
        direction = if (step > 0) 1 else -1
        tabToken = next.token
        if (next.console != null && album?.rom?.console != next.console) {
            albumKey = albums.firstOrNull { it.rom.console == next.console }?.rom?.libraryKey
        }
    }
    fun stepShelf(step: Int) = selectShelf(tabs[(tabs.indexOf(tab) + step).mod(tabs.size)], step)
    fun changeView(next: MusicView) {
        finishEntry()
        view = next
    }
    fun back() {
        when (view) {
            MusicView.Hidden -> changeView(MusicView.Manage)
            MusicView.Queue, MusicView.Manage -> changeView(MusicView.Browse)
            MusicView.Browse -> onBack()
        }
    }
    LaunchedEffect(tab.token, view, active) {
        if (active && Nav.keyboard) {
            withFrameNanos { }
            Nav.landOnPage()
        }
    }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val added = catalog.importFiles(uris)
            if (added > 0) {
                selectShelf(MusicTab(personal = true))
                changeView(MusicView.Browse)
            }
            if (added < uris.size) Toast.makeText(context,
                if (added == 0) R.string.music_import_failed else R.string.music_import_partial, Toast.LENGTH_SHORT).show()
        }
    }
    val choose: () -> Unit = { picker.launch(arrayOf("audio/*")) }
    val requested = when {
        tab.favorites -> Mode.Favorites
        tab.personal -> Mode.Personal
        else -> Mode.All
    }
    val toggle: () -> Unit = {
        when {
            playing != null -> Soundtrack.toggle()
            queue.isEmpty() -> Unit
            tab.favorites -> Soundtrack.playFavorites(queue.first().key)
            else -> Soundtrack.playQueue(queue, 0)
        }
    }
    val mix: () -> Unit = {
        Soundtrack.shuffle(if (state.mode == Mode.Manual) requested else state.mode)
    }
    val openQueue = { changeView(if (view == MusicView.Queue) MusicView.Browse else MusicView.Queue) }
    val canShuffle = state.mode != Mode.Manual || if (requested == Mode.All) library.all.isNotEmpty() else queue.isNotEmpty()
    val controls = PlayerControls(state, view == MusicView.Queue, canShuffle, mix, openQueue)
    val layer = LocalNavLayer.current
    val browsing = view == MusicView.Browse || view == MusicView.Manage
    BackHandler(enabled = active && layer != null && layer === Nav.topLayer, onBack = ::back)
    NavBack(enabled = active && view != MusicView.Browse, onBack = ::back)
    NavShortcut(NavKey.Start, enabled = active) { onBack() }
    NavShortcut(NavKey.L1, NavKey.R1, enabled = active && browsing) { stepShelf(if (it == NavKey.L1) -1 else 1) }
    NavShortcut(NavKey.L2, NavKey.R2, enabled = active && playing != null) { Soundtrack.skip(if (it == NavKey.L2) -1 else 1) }
    NavShortcut(NavKey.Y, enabled = active) { toggle() }
    NavShortcut(NavKey.X, enabled = active && canShuffle) {
        if (view == MusicView.Browse && requested != Mode.All && queue.isNotEmpty()) Soundtrack.shuffle(requested)
        else mix()
    }
    val dual = dualScreen()
    val playerGame = if (playing == null) album?.let { faces[it.rom.libraryKey] ?: it.rom } else faces[playing?.game]
    val shelf = Shelf(tab, shown, selected, queue, library.pending, view)
    val cancelOnTouch = if (reveal && opening == null) Modifier.pointerInput(Unit) {
        awaitPointerEventScope { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial) }
        reveal = false
    } else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().then(cancelOnTouch).then(touchOnly {})) {
        val wide = !dual && maxWidth >= 700.dp
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(if (wide) .59f else 1f).fillMaxHeight().padding(horizontal = 10.dp, vertical = 6.dp)) {
                MusicSwap(view, view, Modifier.fillMaxWidth(), direction = if (view == MusicView.Browse) -1 else 1) { page, live ->
                    MusicHeader(page, active && live, ::back, ::changeView, choose)
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = browsing,
                    enter = expandVertically(tween(if (moving) 210 else 0)) + fadeIn(tween(if (moving) 180 else 0)),
                    exit = shrinkVertically(tween(if (moving) 160 else 0)) + fadeOut(tween(if (moving) 100 else 0)),
                ) {
                    MusicConsoleSelector(tabs, tab, active && browsing, { selectShelf(it) }, ::stepShelf)
                }
                MusicSwap(shelf, shelf.page, Modifier.weight(1f).fillMaxWidth(), direction, browsing) { page, current ->
                    val enabled = active && current
                    when {
                        page.view == MusicView.Queue -> QueueShelf(state, faces, playback, enabled, openingFrame, controls)
                        page.view == MusicView.Hidden -> HiddenShelf(library, catalog, enabled, openingFrame)
                        page.tab.personal || page.tab.favorites -> TrackShelf(page.tracks, page.tab.personal, faces,
                            playback, enabled, openingFrame, page.pending, favoriteKeys, store::toggle, page.editing, state.mode,
                            settings.unavailable, choose, onBrowse = { selectShelf(MusicTab()) })
                        page.album == null -> Empty(page.pending)
                        openingFrame >= 1 -> AlbumShelf(page, faces, enabled, openingFrame, playback, favoriteKeys, store::toggle,
                            direction, albumDirection, opening, ::finishEntry) { index ->
                            finishEntry()
                            albumDirection = if (index >= selected) 1 else -1
                            albumKey = shown[index].rom.libraryKey
                        }
                    }
                }
                if (!wide && !dual) CompactMusicPlayer(playing, playback, playerGame, active, queue.isNotEmpty(), toggle, controls)
            }
            if (wide) {
                Box(Modifier.weight(.41f).fillMaxHeight()) {
                    BannerPlayer(playing, playback, playerGame, active, queue.isNotEmpty(), toggle, controls) { 1f }
                }
            }
        }
    }
    if (dual) {
        val hold = LocalNavHold.current
        val open = rememberUpdatedState(active)
        val phase = rememberUpdatedState(opacity)
        val opaque = remember { derivedStateOf { open.value && phase.value() >= 1f } }
        DualOverlay(opaque) {
            NavPanelOf(layer) {
                CompositionLocalProvider(LocalNavHold provides hold) {
                    BannerPlayer(playing, playback, playerGame, active, queue.isNotEmpty(), toggle, controls, opacity)
                }
            }
        }
    }
}

@Composable
private fun MusicHeader(view: MusicView, active: Boolean, back: () -> Unit, show: (MusicView) -> Unit, choose: () -> Unit) {
    val title = when (view) {
        MusicView.Browse -> R.string.music_title
        MusicView.Manage -> R.string.music_manage
        MusicView.Hidden -> R.string.music_hidden
        MusicView.Queue -> R.string.music_up_next
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MusicButton(MusicGlyph.Back, stringResource(R.string.panel_hint_back), active, back)
        Text(stringResource(title), Modifier.weight(1f), fontSize = 20.sp, lineHeight = 23.sp, fontWeight = FontWeight.Black,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        when (view) {
            MusicView.Browse -> {
                MusicAction(R.string.music_manage, SettingGlyph.Sliders, active) { show(MusicView.Manage) }
                MusicAction(R.string.fp_hint_add, null, active, primary = true, onClick = choose)
            }
            MusicView.Manage -> {
                MusicAction(R.string.music_hidden, SettingGlyph.Eye, active) { show(MusicView.Hidden) }
                MusicAction(R.string.common_done, SettingGlyph.Check, active, primary = true, onClick = back)
            }
            MusicView.Queue -> MusicAction(R.string.pad_hint_browse, SettingGlyph.Music, active, onClick = back)
            MusicView.Hidden -> Unit
        }
    }
}

@Composable
private fun AlbumShelf(
    page: Shelf,
    faces: Map<String, Rom>,
    active: Boolean,
    openingFrame: Int,
    playback: State<Soundtrack.NowPlaying?>,
    favoriteKeys: Set<String>,
    onToggle: (String) -> Unit,
    direction: Int,
    albumDirection: Int,
    opening: BedTrack?,
    finishEntry: () -> Unit,
    select: (Int) -> Unit,
) {
    val album = page.album ?: return
    val context = LocalContext.current
    val catalog = remember(context) { JukeboxCatalog.get(context) }
    val titlesOn by remember(context) { Atmosphere.get(context).trackTitles }.collectAsStateWithLifecycle()
    LaunchedEffect(album.rom.libraryKey, titlesOn) {
        if (titlesOn) {
            delay(450)
            runCatching { TrackTitles.fetch(context, album) }
        }
    }
    NavGroup(entry = true) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            MusicSwap(page, page.tab.token, Modifier.weight(.37f).fillMaxHeight(), direction, horizontal = true,
                stagger = true) { shelf, current ->
                Column(Modifier.fillMaxSize()) {
                    AlbumCounts(shelf.albums, shelf.pending)
                    MusicList(
                        items = shelf.albums,
                        itemKey = { it.rom.libraryKey },
                        selected = shelf.selected,
                        onSelect = select,
                        onActivate = { finishEntry(); Nav.move(NavDir.Right) },
                        albums = true,
                        openingFrame = openingFrame,
                        preferred = opening == null,
                        entryKey = opening?.game,
                        active = active && current,
                        modifier = Modifier.fillMaxWidth(),
                    ) { _, entry ->
                        val game = faces[entry.rom.libraryKey] ?: entry.rom
                        MusicCover(game, Modifier.size(27.dp, 40.dp))
                        Text(game.displayName, Modifier.weight(1f), fontSize = 13.sp, lineHeight = 15.sp,
                            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.onSurface.copy(alpha = .14f)))
            var previousTab by remember { mutableStateOf(page.tab) }
            val changedTab = previousTab != page.tab
            SideEffect { previousTab = page.tab }
            MusicSwap(page, Triple(page.tab.token, album.rom.libraryKey, page.editing), Modifier.weight(.63f).fillMaxHeight(),
                if (changedTab) direction else albumDirection, horizontal = changedTab, album = !changedTab,
                stagger = true) { shelf, current ->
                val game = shelf.album ?: return@MusicSwap
                val enabled = active && current
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = LIST_ROOM),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
                        Text((faces[game.rom.libraryKey] ?: game.rom).displayName, Modifier.musicStep(0),
                            fontSize = 17.sp, lineHeight = 19.sp, fontWeight = FontWeight.Black,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        AlbumInfo(game)
                    }
                    if (shelf.editing) {
                        Box(Modifier.padding(horizontal = LIST_ROOM).musicStep(22)) {
                            MusicAction(R.string.music_hide_album, SettingGlyph.Hide, enabled) {
                                catalog.setAlbumHidden(game.rom.libraryKey, true)
                            }
                        }
                    }
                    if (openingFrame >= 2 && shelf.tracks.isNotEmpty()) {
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            MusicTracks(shelf.tracks, playback, enabled, openingFrame, preferred = opening != null,
                                favoriteKeys = favoriteKeys, onToggle = onToggle, editing = shelf.editing,
                                entryKey = if (current) opening?.key else null, finishEntry = finishEntry,
                                width = maxWidth, onPlay = { Soundtrack.playQueue(shelf.tracks, it) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumCounts(albums: List<GameAlbum>, pending: Int) {
    val colors = MaterialTheme.colorScheme
    val label = if (pending > 0) {
        AnnotatedString(stringResource(R.string.music_scanning, pending))
    } else {
        val total = remember(albums) { albums.sumOf { it.tracks.size } }
        val albumCount = pluralStringResource(R.plurals.music_album_count, albums.size, albums.size)
        val trackCount = pluralStringResource(R.plurals.music_track_count, total, total)
        buildAnnotatedString {
            withStyle(SpanStyle(color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)) {
                append(albumCount)
            }
            append("\n")
            append(trackCount)
        }
    }
    Text(label, Modifier.musicStep().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
        color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Empty(pending: Int) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            if (pending > 0) stringResource(R.string.music_scanning, pending) else stringResource(R.string.music_empty),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 16.sp,
        )
    }
}

@Composable
private fun AlbumInfo(album: GameAlbum) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val count = pluralStringResource(R.plurals.music_track_count, album.tracks.size, album.tracks.size)
    val seconds = remember(album) { album.tracks.sumOf { it.seconds } }
    Row(Modifier.fillMaxWidth().musicStep(14).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${album.rom.console.label} · $count", Modifier.weight(1f, fill = false),
            color = ink, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            SettingGlyphIcon(SettingGlyph.Clock, ink, size = 12.dp)
            Text(duration(seconds), color = ink, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
        }
    }
}

@Composable
internal fun <T> MusicList(
    items: List<T>,
    itemKey: (T) -> String,
    selected: Int,
    onSelect: (Int) -> Unit,
    onActivate: (Int) -> Unit,
    albums: Boolean,
    openingFrame: Int,
    preferred: Boolean,
    entryKey: String?,
    active: Boolean,
    modifier: Modifier,
    onEntryVisible: (() -> Unit)? = null,
    onFavorite: (() -> Unit)? = null,
    onAdd: (() -> Unit)? = null,
    favoriteLabel: String? = null,
    backToAlbums: Boolean = !albums,
    rowKey: ((Int) -> String)? = null,
    animatePlacement: Boolean = false,
    content: @Composable RowScope.(Int, T) -> Unit,
) {
    if (items.isEmpty()) return
    val moveItems = animatePlacement && rememberAnimationsEnabled()
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    val margin = SCROLL_FADE + LIST_ROOM
    val marginPx = with(LocalDensity.current) { margin.roundToPx() }
    val focus = remember { FocusRequester() }
    val owner = rememberListNavOwner(state, items.size, selected, onSelect, onActivate = { onActivate(selected) }, margin = margin)
    val index by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    RingFollowsScroll(owner) { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    NavShortcut(NavKey.R3, enabled = active && owner.focused && onAdd != null) { onAdd?.invoke() }
    NavBack(enabled = active && backToAlbums && owner.focused) { Nav.move(NavDir.Left) }
    NavShortcut(NavKey.Y, enabled = active && owner.focused && onFavorite != null, priority = 1) { onFavorite?.invoke() }

    LaunchedEffect(state, items, marginPx, entryKey, active) {
        if (!active || items.isEmpty()) return@LaunchedEffect
        val layout = snapshotFlow { state.layoutInfo }.first { it.totalItemsCount == items.size && it.visibleItemsInfo.isNotEmpty() }
        if (index !in state.wholeRows(marginPx)) state.scrollToItem(index, layout.beforeContentPadding - marginPx)
        if (entryKey != null && onEntryVisible != null) {
            if (Nav.keyboard) Nav.landOnPage() else focus.requestFocus()
            onEntryVisible()
        }
    }
    if (active && entryKey == null && owner.ringed && !Nav.keyboard) {
        LaunchedEffect(state, items.size, marginPx) {
            snapshotFlow {
                val whole = state.wholeRows(marginPx)
                if (state.isScrollInProgress && !whole.isEmpty()) index.coerceIn(whole) else null
            }.collect { next -> if (next != null && next in items.indices && next != index) select(next) }
        }
    }

    val listFrame = if (albums) openingFrame else openingFrame - 1
    val rowRadius = if (openingFrame == OPEN_FRAMES) items.size else listFrame * 2
    Column(modifier.fillMaxHeight()) {
        LazyColumn(
            state = state,
            userScrollEnabled = active,
            contentPadding = PaddingValues(LIST_ROOM),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth().weight(1f).ringWindow(0.dp).scrollFade(state).focusRequester(focus)
                .navTarget(owner = owner, preferred = preferred, landing = !albums || preferred,
                    enabled = active, shape = InsetShape, ringWidth = MUSIC_RING, ringMax = MUSIC_RING),
        ) {
            items(items.size, key = { rowKey?.invoke(it) ?: itemKey(items[it]) }) { i ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (moveItems) Modifier.animateItem() else Modifier)
                        .navItem(owner, i)
                        .musicStep(40 + (i - state.firstVisibleItemIndex).coerceIn(0, 3) * 18)
                        .focusProperties { canFocus = false }
                        .tap(enabled = active) {
                            focus.requestFocus()
                            onSelect(i)
                            if (i !in state.wholeRows(marginPx)) state.requestScrollToItem(i, state.layoutInfo.beforeContentPadding - marginPx)
                            if (!albums) onActivate(i)
                        }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = if (albums || animatePlacement) 7.dp else 6.dp, vertical = if (albums) 4.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (albums) 7.dp else 3.dp),
                ) {
                    if (abs(i - selected) < rowRadius) content(i, items[i])
                }
            }
        }
        if (favoriteLabel != null && owner.ringed && active) {
            Box(Modifier.fillMaxWidth().padding(horizontal = LIST_ROOM, vertical = 2.dp), contentAlignment = Alignment.CenterEnd) {
                PopupHint("Y", favoriteLabel)
            }
        }
    }
}

private const val OPEN_FRAMES = 5

private fun LazyListState.wholeRows(margin: Int): IntRange {
    val info = layoutInfo
    val start = info.viewportStartOffset + if (canScrollBackward) margin else info.beforeContentPadding
    val end = info.viewportEndOffset - if (canScrollForward) margin else info.afterContentPadding
    val first = info.visibleItemsInfo.firstOrNull { it.offset >= start } ?: return IntRange.EMPTY
    val last = info.visibleItemsInfo.lastOrNull { it.offset + it.size <= end } ?: return IntRange.EMPTY
    return first.index..last.index
}

private val MUSIC_RING = 4.dp
private val LIST_ROOM = RING_ROOM + MUSIC_RING

internal fun duration(seconds: Double): String {
    val total = seconds.toLong()
    return if (total >= 3600) "%d:%02d:%02d".format(total / 3600, total / 60 % 60, total % 60) else "%d:%02d".format(total / 60, total % 60)
}

@Composable
internal fun NowPlayingNotice(faces: Map<String, Rom>, visible: Boolean) {
    val tracks = remember { Soundtrack.nowPlaying.map { it?.let { now -> now.track to now.source } }.distinctUntilChanged() }
    val playback by tracks.collectAsStateWithLifecycle(initialValue = null)
    val track = playback?.first
    val rom = faces[track?.game]
    val source = stringResource(when (playback?.second) {
        Soundtrack.Source.Shuffle -> R.string.music_shuffle
        Soundtrack.Source.FavoriteShuffle -> R.string.music_favorites_playing
        else -> R.string.music_now_playing
    })
    val started = remember(track?.game, track?.key) { SystemClock.elapsedRealtime() }

    DisposableEffect(Unit) {
        onDispose { Notices.dismiss(NOW_PLAYING_KEY) }
    }
    LaunchedEffect(visible, track, rom, source) {
        if (!visible || track == null) {
            Notices.dismiss(NOW_PLAYING_KEY)
            return@LaunchedEffect
        }
        val game = rom?.displayName ?: track.gameTitle
        val title = track.title.ifBlank { game }
        val remaining = TRACK_NOTICE_MS - (SystemClock.elapsedRealtime() - started)
        if (title.isBlank() || remaining <= 0L) {
            Notices.dismiss(NOW_PLAYING_KEY)
            return@LaunchedEffect
        }
        Notices.post(Notice(
            key = NOW_PLAYING_KEY,
            kicker = source,
            title = title,
            text = if (title == game) "" else game,
            lead = game.takeIf { it.isNotBlank() }?.let { NoticeLead.Game(it, rom?.sessionId, rom = rom) },
            holdMs = remaining,
        ))
    }
}

private const val NOW_PLAYING_KEY = "soundtrack.nowPlaying"
private const val TRACK_NOTICE_MS = 6_000L
private const val TITLES_RETRY_MS = 15 * 60_000L
