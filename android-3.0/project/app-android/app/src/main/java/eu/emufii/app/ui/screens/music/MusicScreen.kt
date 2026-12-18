package eu.emufii.app.ui.screens.music

import android.os.SystemClock
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import eu.emufii.app.audio.Mixer
import eu.emufii.app.audio.MixerChannel
import eu.emufii.app.library.Rom
import eu.emufii.app.music.AlbumIndex
import eu.emufii.app.music.GameAlbum
import eu.emufii.app.music.GameAlbums
import eu.emufii.app.music.MusicFavorites
import eu.emufii.app.music.TrackTitles
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.Soundtrack
import eu.emufii.app.ui.rememberAnimationsEnabled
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
import eu.emufii.app.ui.screens.library.ConsoleCount
import eu.emufii.app.ui.screens.library.FadeToLatest
import eu.emufii.app.ui.screens.library.LibraryTab
import eu.emufii.app.ui.screens.library.PopupHint
import eu.emufii.app.ui.screens.library.RingFollowsScroll
import eu.emufii.app.ui.screens.library.favoriteTracks
import eu.emufii.app.ui.screens.library.mediaStreamAudible
import eu.emufii.app.ui.screens.library.queue
import eu.emufii.app.ui.screens.library.soundtrackTracks
import eu.emufii.app.ui.screens.library.tabOrder
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.friends.touchOnly
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.InsetShape
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
internal fun rememberAlbumIndex(games: List<Rom>): State<AlbumIndex> {
    val context = LocalContext.current.applicationContext
    val keys by GameAlbums.keysRevision.collectAsStateWithLifecycle()
    val index = remember(context, games, keys) { mutableStateOf(AlbumIndex()) }
    LaunchedEffect(index) {
        GameAlbums.index(context, games).collect { index.value = it }
    }
    return index
}

@Composable
internal fun rememberFavoriteTracks(library: State<AlbumIndex>): State<List<BedTrack>> {
    val context = LocalContext.current.applicationContext
    val keys by remember(context) { MusicFavorites.get(context).keys }.collectAsStateWithLifecycle()
    val titles by TrackTitles.revision.collectAsStateWithLifecycle()
    val tracks = remember { mutableStateOf(emptyList<BedTrack>()) }
    LaunchedEffect(library, keys, titles) {
        if (keys.isEmpty()) {
            tracks.value = emptyList()
        } else {
            snapshotFlow { library.value.albums }.collectLatest { albums ->
                tracks.value = withContext(Dispatchers.IO) { favoriteTracks(context, albums, keys) }
            }
        }
    }
    return tracks
}

@Composable
internal fun SoundtrackHost(games: List<Rom>, library: State<AlbumIndex>, favorites: State<List<BedTrack>>, inLibrary: Boolean, inPlayer: Boolean) {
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
    LaunchedEffect(plays) {
        if (plays) Soundtrack.play(context, favorites = { favorites.value }) { withContext(Dispatchers.IO) { soundtrackTracks(context, latest) } }
    }
    val titlesOn by atmosphere.trackTitles.collectAsStateWithLifecycle()
    LaunchedEffect(library, titlesOn) {
        if (!titlesOn) return@LaunchedEffect
        snapshotFlow { library.value.albums }.collectLatest { albums ->
            while (true) {
                for (album in albums) runCatching { TrackTitles.fetch(context, album) }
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

@Composable
internal fun MusicIndex(library: AlbumIndex, favorites: List<BedTrack>, faces: Map<String, Rom>, active: Boolean, onBack: () -> Unit, opacity: () -> Float) {
    val context = LocalContext.current
    val store = remember(context) { MusicFavorites.get(context) }
    val favoriteKeys by store.keys.collectAsStateWithLifecycle()
    val moving = rememberAnimationsEnabled()
    var openingFrame by remember(moving) { mutableIntStateOf(if (moving) 0 else OPEN_FRAMES) }
    // Both windows share a frame budget. Fill the visible rows while the rail is unfolding.
    LaunchedEffect(moving) {
        if (moving) {
            for (frame in 1..OPEN_FRAMES) withFrameNanos { openingFrame = frame }
        }
    }
    val albums = remember(library, faces) {
        library.albums.sortedBy { (faces[it.rom.libraryKey] ?: it.rom).sortName }
    }
    val counts = remember(albums) {
        albums.groupingBy { it.rom.console }.eachCount().map { (console, n) -> ConsoleCount(console, n) }
    }
    val order by remember(context) { SettingsStore.get(context).tabOrder }.collectAsStateWithLifecycle()
    val tabs = remember(counts, order) {
        tabOrder(counts, 0, order).toMutableList().apply { add(indexOf(LibraryTab.All) + 1, LibraryTab.Favorites) }
    }
    val updates = remember(active) { if (active) Soundtrack.nowPlaying else emptyFlow() }
    val playback = updates.collectAsStateWithLifecycle(initialValue = Soundtrack.nowPlaying.value)
    val playing by remember(playback) { derivedStateOf { playback.value?.track } }
    // Keep the entry target while the index loads, even if shuffle moves on.
    val entryTrack = remember(active) {
        Soundtrack.nowPlaying.value?.takeIf { active && !it.paused }?.track?.takeIf { it.file != null }
    }
    var revealOnEntry by remember(active) { mutableStateOf(entryTrack != null) }
    val entryAlbum = remember(library, entryTrack) {
        entryTrack?.let { track ->
            library.albums.firstOrNull { album ->
                album.rom.libraryKey == track.game && album.tracks.any { it.file == track.file && it.subsong == track.subsong }
            }
        }
    }
    var tabToken by rememberSaveable { mutableStateOf(LibraryTab.All.token) }
    val tab = tabs.firstOrNull { it.token == tabToken } ?: LibraryTab.All
    val opening = entryAlbum?.takeIf { revealOnEntry && !tab.favorites }
    val shelf = if (tab.console != null && opening != null) LibraryTab(opening.rom.console) else tab
    val shown = remember(albums, shelf) {
        when {
            shelf.favorites -> emptyList()
            shelf.console != null -> albums.filter { it.rom.console == shelf.console }
            else -> albums
        }
    }
    var albumKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedKey = opening?.rom?.libraryKey ?: albumKey
    val selected = remember(shown, selectedKey) { shown.indexOfFirst { it.rom.libraryKey == selectedKey }.coerceAtLeast(0) }
    val album = shown.getOrNull(selected)
    val queue = rememberAlbumQueue(album)
    val albumFace = album?.let { faces[it.rom.libraryKey] ?: it.rom }
    val trackStates = rememberSaveableStateHolder()

    fun finishEntry() {
        if (opening != null) {
            albumKey = opening.rom.libraryKey
            tabToken = shelf.token
        }
        revealOnEntry = false
    }

    LaunchedEffect(album?.rom?.libraryKey, library.pending) {
        if (album != null && (albumKey == null || library.pending == 0)) albumKey = album.rom.libraryKey
    }
    fun selectShelf(next: LibraryTab) {
        finishEntry()
        tabToken = next.token
        if (next.console != null && album?.rom?.console != next.console) {
            albumKey = albums.firstOrNull { it.rom.console == next.console }?.rom?.libraryKey
        }
    }

    val layer = LocalNavLayer.current
    BackHandler(enabled = active && layer != null && layer === Nav.topLayer, onBack = onBack)
    NavShortcut(NavKey.Start, enabled = active) { onBack() }
    fun stepShelf(step: Int) {
        selectShelf(tabs[(tabs.indexOf(shelf) + step).mod(tabs.size)])
    }
    NavShortcut(NavKey.L1, NavKey.R1, enabled = active) { stepShelf(if (it == NavKey.L1) -1 else 1) }
    val toggle = {
        when {
            playing != null -> Soundtrack.toggle()
            shelf.favorites -> favorites.firstOrNull()?.let { Soundtrack.playFavorites(it.key) }
            queue.isNotEmpty() -> Soundtrack.playQueue(queue, 0)
        }
        Unit
    }
    NavShortcut(NavKey.Y, enabled = active) { toggle() }
    NavShortcut(NavKey.X, enabled = active) {
        if (!shelf.favorites) Soundtrack.shuffle() else if (favorites.isNotEmpty()) Soundtrack.playFavorites()
    }

    val cancelOnTouch = if (revealOnEntry && opening == null) Modifier.pointerInput(Unit) {
        awaitPointerEventScope { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial) }
        revealOnEntry = false
    } else Modifier
    val dual = dualScreen()
    val playerGame = if (playing == null) albumFace else faces[playing?.game]
    Column(Modifier.fillMaxSize().then(cancelOnTouch).then(touchOnly {}).padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = if (dual) 8.dp else 0.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MusicButton(MusicGlyph.Back, stringResource(R.string.panel_hint_back), active, onBack)
            MusicConsoleSelector(tabs, shelf, active, ::selectShelf, ::stepShelf, Modifier.weight(1f))
            MusicButton(MusicGlyph.Shuffle, stringResource(R.string.music_shuffle_all), active, Soundtrack::shuffle)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (shelf.favorites) {
                FavoriteShelf(favorites, faces, playback, active, openingFrame, library.pending, favoriteKeys,
                    onToggle = store::toggle, onBrowse = { selectShelf(LibraryTab.All) })
            } else if (album == null) {
                Empty(library.pending)
            } else if (openingFrame >= 1) {
                NavGroup(entry = true) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Column(Modifier.weight(0.39f).fillMaxHeight()) {
                            AlbumCounts(shown, library.pending)
                            MusicList(
                                items = shown,
                                itemKey = { it.rom.libraryKey },
                                selected = selected,
                                onSelect = {
                                    finishEntry()
                                    albumKey = shown[it].rom.libraryKey
                                },
                                onActivate = {
                                    finishEntry()
                                    Nav.move(NavDir.Right)
                                },
                                albums = true,
                                openingFrame = openingFrame,
                                preferred = album != entryAlbum,
                                entryKey = opening?.rom?.libraryKey,
                                active = active,
                                modifier = Modifier.fillMaxWidth(),
                            ) { _, entry ->
                                val game = faces[entry.rom.libraryKey] ?: entry.rom
                                MusicCover(game, Modifier.size(27.dp, 40.dp))
                                Text(game.displayName, Modifier.weight(1f), fontSize = 13.sp, lineHeight = 15.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.width(1.dp).fillMaxHeight()
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)))
                        AlbumDetailsPane(album, albumFace!!.displayName, queue, moving, Modifier.weight(0.61f).fillMaxHeight()) { page, current ->
                            if (openingFrame >= 2 && page.tracks.isNotEmpty()) {
                                trackStates.SaveableStateProvider(page.album.rom.libraryKey) {
                                    AlbumTracks(
                                        page.album, page.tracks, playback, active && current, openingFrame,
                                        preferred = current && album == entryAlbum,
                                        entryKey = if (current && opening != null) entryTrack?.key else null,
                                        finishEntry = ::finishEntry,
                                        favoriteKeys = favoriteKeys,
                                        onToggle = store::toggle,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!dual) CompactMusicPlayer(playing, playback, playerGame, active, if (shelf.favorites) favorites.isNotEmpty() else queue.isNotEmpty(), toggle)
    }
    if (dual) {
        val playingAlbum = remember(library, playing?.game) { library.albums.firstOrNull { it.rom.libraryKey == playing?.game } }
        val hold = LocalNavHold.current
        val open = rememberUpdatedState(active)
        val phase = rememberUpdatedState(opacity)
        val opaque = remember { derivedStateOf { open.value && phase.value() >= 1f } }
        DualOverlay(opaque) {
            NavPanelOf(layer) {
                CompositionLocalProvider(LocalNavHold provides hold) {
                    BannerPlayer(playing, playback, playerGame, playingAlbum, queue.takeIf { playingAlbum === album }, favorites, active,
                        if (shelf.favorites) favorites.isNotEmpty() else queue.isNotEmpty(), toggle, opacity)
                }
            }
        }
    }
}

private class AlbumPage(val album: GameAlbum, val title: String, val tracks: List<BedTrack>)

@Composable
private fun AlbumDetailsPane(album: GameAlbum, title: String, queue: List<BedTrack>, moving: Boolean, modifier: Modifier,
    tracks: @Composable (AlbumPage, Boolean) -> Unit) {
    val ready = remember(album, title, queue) {
        if (queue.isNotEmpty() || album.tracks.isEmpty()) AlbumPage(album, title, queue) else null
    }
    var lastReady by remember { mutableStateOf(ready) }
    if (ready != null) SideEffect { lastReady = ready }
    FadeToLatest(ready ?: lastReady, modifier, if (moving) ALBUM_FADE_MS else 0,
        contentKey = { it?.album?.rom?.libraryKey }) { page ->
        if (page == null) return@FadeToLatest
        val current = ready != null && page.album.rom.libraryKey == album.rom.libraryKey
        Column(Modifier.fillMaxSize().then(if (current) Modifier else Modifier.clearAndSetSemantics {})) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = LIST_ROOM),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                Text(page.title, fontSize = 17.sp, lineHeight = 19.sp, fontWeight = FontWeight.Black,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                AlbumInfo(page.album)
            }
            tracks(page, current)
        }
    }
}

private class PreparedQueue(val album: GameAlbum, val revision: Int, val tracks: List<BedTrack>)
private val recentQueues = LruCache<String, PreparedQueue>(2)

@Composable
internal fun rememberAlbumQueue(album: GameAlbum?): List<BedTrack> {
    if (album == null) return emptyList()
    val context = LocalContext.current.applicationContext
    val titles = TrackTitles.revision.collectAsStateWithLifecycle().value
    val cached = remember(album, titles) {
        recentQueues.get(album.rom.libraryKey)?.takeIf { it.album === album && it.revision == titles }?.tracks
    }
    val queue = remember(album, context) { mutableStateOf(cached.orEmpty()) }
    LaunchedEffect(queue, titles) {
        queue.value = cached ?: withContext(Dispatchers.IO) { album.queue(context) }.also {
            recentQueues.put(album.rom.libraryKey, PreparedQueue(album, titles, it))
        }
    }
    return queue.value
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
            append(" · ")
            append(trackCount)
        }
    }
    Text(label, Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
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
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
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
private fun AlbumTracks(
    album: GameAlbum,
    queue: List<BedTrack>,
    playback: State<Soundtrack.NowPlaying?>,
    active: Boolean,
    openingFrame: Int,
    preferred: Boolean,
    entryKey: String?,
    finishEntry: () -> Unit,
    favoriteKeys: Set<String>,
    onToggle: (String) -> Unit,
) {
    val context = LocalContext.current
    val titlesOn by remember(context) { Atmosphere.get(context).trackTitles }.collectAsStateWithLifecycle()
    LaunchedEffect(album.rom.libraryKey, titlesOn) {
        if (titlesOn) {
            delay(450)
            runCatching { TrackTitles.fetch(context, album) }
        }
    }
    MusicTracks(queue, playback, active, openingFrame, preferred, favoriteKeys, onToggle, entryKey = entryKey,
        finishEntry = finishEntry, onPlay = { Soundtrack.playQueue(queue, it) })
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
    favoriteLabel: String? = null,
    backToAlbums: Boolean = !albums,
    content: @Composable RowScope.(Int, T) -> Unit,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    val margin = SCROLL_FADE + LIST_ROOM
    val marginPx = with(LocalDensity.current) { margin.roundToPx() }
    val focus = remember { FocusRequester() }
    val owner = rememberListNavOwner(state, items.size, selected, onSelect, onActivate = { onActivate(selected) }, margin = margin)
    val index by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    RingFollowsScroll(owner) { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    NavBack(enabled = active && backToAlbums && owner.focused) { Nav.move(NavDir.Left) }
    NavShortcut(NavKey.Y, enabled = active && owner.focused && onFavorite != null, priority = 1) { onFavorite?.invoke() }

    LaunchedEffect(state, items, marginPx, entryKey) {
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
            items(items.size, key = { itemKey(items[it]) }) { i ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navItem(owner, i)
                        .focusProperties { canFocus = false }
                        .tap(enabled = active) {
                            focus.requestFocus()
                            onSelect(i)
                            if (i !in state.wholeRows(marginPx)) state.requestScrollToItem(i, state.layoutInfo.beforeContentPadding - marginPx)
                            if (!albums) onActivate(i)
                        }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 5.dp, vertical = if (albums) 3.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (abs(i - selected) < rowRadius) content(i, items[i])
                }
            }
        }
        if (favoriteLabel != null && owner.ringed) {
            Box(Modifier.fillMaxWidth().padding(horizontal = LIST_ROOM, vertical = 2.dp), contentAlignment = Alignment.CenterEnd) {
                PopupHint("Y", favoriteLabel)
            }
        }
    }
}

private const val OPEN_FRAMES = 5
private const val ALBUM_FADE_MS = 180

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
