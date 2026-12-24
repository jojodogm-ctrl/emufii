package eu.emufii.app.ui.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import eu.emufii.app.ui.sky.PANEL_STATUS_CLEAR
import eu.emufii.app.ui.sky.MenuRoom
import eu.emufii.app.ui.sky.PanelStatusBox
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.sky.labelInk
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.compat.CompatCheck
import eu.emufii.app.retro.LinkRoom
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.meet.Meet
import eu.emufii.app.ui.screens.finder.roomOrder
import eu.emufii.app.ui.screens.finder.scheduledTickets
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.OpenSession
import eu.emufii.app.network.RelayRegions
import eu.emufii.app.network.RemoteSession
import eu.emufii.app.profile.FriendStore
import eu.emufii.app.session.SessionCodes
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.PageArt
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.components.SkyDialogFrame
import eu.emufii.app.ui.dual.DualPanel
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavBumpers
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.screens.finder.CodeMatch
import eu.emufii.app.ui.screens.finder.CounterKeys
import eu.emufii.app.ui.screens.finder.CounterPanel
import eu.emufii.app.ui.screens.finder.CounterPlate
import eu.emufii.app.ui.screens.finder.FinderRoom
import eu.emufii.app.ui.screens.finder.FinderState
import eu.emufii.app.ui.screens.finder.TicketsPage
import eu.emufii.app.ui.screens.finder.counterTyping
import eu.emufii.app.ui.screens.library.NameEntry
import eu.emufii.app.ui.screens.library.NameFace
import eu.emufii.app.ui.screens.library.ShelfRoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The open rooms as tickets on the top screen, and the counter on the panel where every join is made: a code a
 * friend gave, or a ticket presented with A. One screen: the tickets, and the counter as a plate raised with X.
 */
@Composable
fun SessionFinderScreen(
    client: CoordinatorClient,
    romsRepo: RomsRepository,
    libraryRevision: Int,
    onBack: () -> Unit,
    onJoin: (OpenSession) -> Unit
) {
    val state = remember { FinderState() }
    val dual = dualScreen()
    var library by remember { mutableStateOf<List<Rom>>(emptyList()) }
    var sessions by remember { mutableStateOf<List<OpenSession>>(emptyList()) }
    var refreshes by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    val search = remember { NameEntry() }

    LaunchedEffect(romsRepo, libraryRevision) {
        library = withContext(Dispatchers.IO) { runCatching { romsRepo.cachedOrScan() }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(refreshes) {
        var userInitiated = true
        while (true) {
            state.refreshing = true
            client.listSessions(userInitiated)
                .onSuccess {
                    sessions = it
                    eu.emufii.app.ui.sky.OpenSessions.publish(it)
                    state.offline = false
                    state.listedAt = SystemClock.elapsedRealtime()
                }
                .onFailure { state.offline = true }
            state.refreshing = false
            userInitiated = false
            state.loading = false
            delay(REFRESH_MS)
        }
    }
    LaunchedEffect(Unit) {
        RelayRegions.refresh(client)
        RelayRegions.remeasure()
    }
    val relays by RelayRegions.options.collectAsStateWithLifecycle()
    LaunchedEffect(relays) { state.rtts = relays.associate { it.region.id to it.rttMs } }

    val context = LocalContext.current
    LaunchedEffect(sessions) { eu.emufii.app.profile.AvatarSync.get(context).syncHosts(client, sessions) }
    LaunchedEffect(Unit) { eu.emufii.app.notify.TeamBulletin.refresh(context, client) }
    val friends by remember(context) { FriendStore.get(context).friends }.collectAsStateWithLifecycle()
    val friendNames = remember(friends) {
        friends.mapNotNull { f -> f.name?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } }.toSet()
    }
    var reads by remember { mutableIntStateOf(0) }
    LaunchedEffect(sessions, library, friendNames, reads) {
        // The list comes back every 4 s, mostly unchanged: the same rooms must not recompose both screens.
        val next = withContext(Dispatchers.Default) {
            sessions.map { roomOf(it, library, friendNames) }.sortedWith(roomOrder)
        }
        if (next != state.all) state.all = next
        (state.match as? CodeMatch.Found)?.let { found ->
            val room = withContext(Dispatchers.Default) { roomOf(found.room.session, library, friendNames, found.detail?.romHash) }
            if (room != found.room && state.match == found) state.match = found.copy(room = room)
        }
    }
    val lookup = rememberUpdatedState(library to friendNames)
    // A room on the host's exact file reads the player's copies of that game the library has not read yet, and only
    // those: keyed on what is asked, not on the list, so the 4 s refresh does not start a long read over.
    val unread = remember(state.all, state.match) {
        val found = (state.match as? CodeMatch.Found)?.let { it.room to it.detail?.romHash }
        (state.all.map { it to null } + listOfNotNull(found))
            .filter { (room, _) -> room.fit == eu.emufii.app.library.CopyFit.UNKNOWN }
            .map { (room, crc) -> hostOf(room.session, crc) }
            .distinct()
    }
    LaunchedEffect(unread, library) {
        if (unread.isEmpty()) return@LaunchedEffect
        val any = withContext(Dispatchers.IO) {
            unread.fold(false) { read, host ->
                eu.emufii.app.library.JoinCopy.readMissing(context, eu.emufii.app.library.JoinCopy.candidates(library, null, host), host) || read
            }
        }
        if (any) reads++
    }

    val chosenCode = state.room?.session?.code
    LaunchedEffect(chosenCode) {
        if (chosenCode == null) return@LaunchedEffect
        // Stepping past a ticket asks nothing: only the one the cursor rests on is detailed.
        delay(DETAIL_SETTLE_MS)
        while (true) {
            client.getSession(chosenCode).onSuccess { state.detail = it }
            delay(DETAIL_MS)
        }
    }

    LaunchedEffect(state.code) {
        val code = state.code
        if (code.length < CODE_LENGTH) {
            state.match = CodeMatch.Typing
            return@LaunchedEffect
        }
        val wanted = SessionCodes.normalize(code)
        val listed = state.all.firstOrNull { it.session.code.equals(wanted, ignoreCase = true) }
        state.match = if (listed != null) CodeMatch.Found(listed, private = false, detail = null) else CodeMatch.Looking
        client.getSession(wanted, userInitiated = true)
            .onSuccess { r ->
                val (lib, names) = lookup.value
                state.match = CodeMatch.Found(roomOf(openOf(r), lib, names, r.romHash), private = listed == null, detail = r)
            }
            .onFailure { e ->
                if (listed == null) state.match = if (e is CoordinatorError.NotFound) CodeMatch.Nobody else CodeMatch.Offline
            }
    }

    state.onPresent = { room ->
        state.code = room.session.code.filter(Char::isLetterOrDigit)
        state.presented = room.session.code
        state.presentTick++
        if (!dual) state.counterOpen = true
    }
    state.onCodeChange = { typed ->
        state.code = typed
        if (state.presented?.filter(Char::isLetterOrDigit) != typed) state.presented = null
    }
    state.onJoin = { (state.match as? CodeMatch.Found)?.let { Sfx.confirm(); onJoin(it.room.session) } }
    val offered by Meet.offered.collectAsStateWithLifecycle()
    state.meets = offered
    state.onRefresh = {
        refreshes++
        if (state.meets) Meet.refresh.value++
    }
    state.onHost = if (state.meets) Meet::create else onBack
    if (state.meets) {
        val events by Meet.schedule.collectAsStateWithLifecycle()
        val unavailable by Meet.unavailable.collectAsStateWithLifecycle()
        state.scheduleOffline = unavailable
        state.scheduleLoading = events == null && !unavailable
        LaunchedEffect(events, library) {
            val snapshot = events.orEmpty()
            val games = library
            state.events = withContext(Dispatchers.Default) { scheduledTickets(snapshot, games) }
        }
        state.onPlan = {
            state.onSection(true)
            Meet.plan(state::showPublished)
        }
    }
    state.onSearch = {
        search.start(state.query, SEARCH_MAX)
        searching = true
    }

    LaunchedEffect(searching) {
        if (searching) snapshotFlow { search.text }.collect { state.query = it }
    }
    val closeSearch = {
        searching = false
        if (dual) Nav.toTop()
    }

    // The list is turned into rooms a frame after the load ends: landing on the end alone found the row still disabled.
    // Landed again when the rooms come or go, as the row or the empty state's pill is then the only stop.
    val hasRooms = state.tickets.isNotEmpty()
    LaunchedEffect(state.loading, state.planned, hasRooms) {
        if (state.loading || searching || state.counterOpen || Nav.onPanel) return@LaunchedEffect
        Nav.landOnPage()
    }
    Box(Modifier.fillMaxSize().then(if (dual) Modifier.counterTyping(state, dual = true) else Modifier)) {
        TicketsPage(state, dual)
        if (!dual) CounterPlate(state, onClose = { state.counterOpen = false })
    }
    FinderKeys(state, dual, searching)
    // One screen: the search dialog and the counter's plate are layers of their own and hold their keys themselves.
    if (dual) {
        if (searching) SearchKeys(search, onClose = closeSearch)
        else CounterKeys(state, dual = true, onClose = {})
    }

    DualPanel(backdrop = false) {
        if (searching) {
            Box(Modifier.fillMaxSize()) {
                val room = rememberLayerBackdrop()
                PageArt(room)
                MenuRoom(SurfaceNames.PANEL, room) { ShelfRoom(null, 0f, 0f, caseWidth = 0.dp, modifier = it) }
                PanelStatusBox()
                val shape = RoundedCornerShape(24.dp)
                val ink = if (LocalEmufiiDarkTheme.current) Night.label else labelInk()
                val frost = frost(SurfaceNames.PLATE)
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 20.dp, end = 20.dp, top = PANEL_STATUS_CLEAR, bottom = 16.dp)
                        .widthIn(max = SEARCH_PLATE_MAX)
                ) {
                    // The plate lies under the keys, which it does not clip: their ring reaches past its padding.
                    Spacer(Modifier.matchParentSize().then(if (frost == null) Modifier.background(ink, shape) else Modifier.frostFace(frost, shape)))
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NavLanding(Unit)
                        OnGlass {
                            NameFace(
                                entry = search,
                                enabled = true,
                                onDone = closeSearch,
                                title = stringResource(R.string.sessions_find_room),
                                hint = stringResource(R.string.fp_search_hint),
                            )
                        }
                    }
                }
            }
        } else CounterPanel(state)
    }

    eu.emufii.app.ui.components.Leaving(Unit.takeIf { searching && !dual }) {
        SkyDialogFrame(onDismiss = closeSearch) {
            val open = eu.emufii.app.ui.components.LocalDialogOpen.current
            if (open) SearchKeys(search, onClose = closeSearch)
            NameFace(
                entry = search,
                enabled = open,
                onDone = closeSearch,
                title = stringResource(R.string.sessions_find_room),
                hint = stringResource(R.string.fp_search_hint),
            )
        }
    }
}

/** The page's own keys, held in here so the cursor's moves recompose only this. */
@Composable
private fun FinderKeys(state: FinderState, dual: Boolean, searching: Boolean) {
    val counter = if (dual) Nav.onPanel else state.counterOpen
    val tickets = !searching && !counter
    NavShortcut(NavKey.Y, enabled = tickets) { state.onSearch() }
    NavShortcut(NavKey.Select, enabled = tickets) { state.onRefresh() }
    NavShortcut(NavKey.X, enabled = tickets) {
        if (dual) Nav.toPanel() else state.counterOpen = true
    }
    NavBumpers(enabled = tickets && state.tickets.isNotEmpty()) { step ->
        val next = (state.chosen + step * BUMP).coerceIn(0, state.tickets.lastIndex)
        if (next != state.chosen) {
            Sfx.tick()
            state.choose(next)
        }
    }
    // B on empty boxes climbs back to the tickets; with characters in them, the counter erases first.
    NavBack(enabled = dual && counter && !searching && state.code.isEmpty()) { Nav.toTop() }
}

/** The search keyboard's keys: B erases then leaves, Y shifts, X clears and leaves, Start keeps the query. */
@Composable
private fun SearchKeys(entry: NameEntry, onClose: () -> Unit) {
    NavBack { if (!entry.erase()) onClose() }
    BackHandler { if (!entry.erase()) onClose() }
    NavShortcut(NavKey.Y, priority = 3) { entry.shift = !entry.shift }
    NavShortcut(NavKey.X, priority = 3) {
        entry.clear()
        onClose()
    }
    NavShortcut(NavKey.Start, priority = 3) { onClose() }
}

/** The room's game in the library, the copy a join would take (JoinCopy): the host's own when the room needs it. */
private fun roomOf(session: OpenSession, library: List<Rom>, friendNames: Set<String>, crc32: String? = null): FinderRoom {
    val friend = session.hostName?.trim()?.lowercase() in friendNames
    val choice = eu.emufii.app.library.JoinCopy.known(library, null, hostOf(session, crc32))
    return FinderRoom(session, choice.rom, friend, choice.fit)
}

/** A Download Play room asks no cartridge of its guests; the list carries no DS netplay CRC, a room's detail does. */
internal fun hostOf(session: OpenSession, crc32: String?) = eu.emufii.app.library.HostCopy(
    LinkRoom.guestId(session.romTitleId, session.console, CompatCheck.warmed()), session.romTitle,
    sha256 = session.ds?.takeIf { it.guestBoot != "download-play" }?.romSha256,
    crc32 = crc32?.takeIf { session.ds == null },
    partner = eu.emufii.app.ds.DsJoinPolicy.partner(session.ds),
    console = session.console,
)

/** A private room found by its code: the title travels with it, without it the join would have no game to launch. */
internal fun openOf(r: RemoteSession) = OpenSession(
    code = r.code,
    romTitle = r.romTitle,
    romTitleId = r.romTitleId,
    console = r.console,
    hostName = r.hostName,
    players = r.members.size,
    ready = r.readyToJoin,
    ageSeconds = 0,
    ds = r.ds,
    dsRuntime = r.dsRuntime,
    transport = r.transport,
    dsMetadataPresent = r.dsMetadataPresent
)

private const val REFRESH_MS = 4000L
private const val DETAIL_SETTLE_MS = 300L
private const val DETAIL_MS = 10_000L
private const val SEARCH_MAX = 30
private val SEARCH_PLATE_MAX = 500.dp
private const val BUMP = 4
