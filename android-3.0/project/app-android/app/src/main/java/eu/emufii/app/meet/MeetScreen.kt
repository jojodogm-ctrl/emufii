package eu.emufii.app.meet

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.notify.Notifications
import eu.emufii.app.profile.Profile
import eu.emufii.app.ui.components.GamePoster
import eu.emufii.app.ui.components.Leaving
import eu.emufii.app.ui.components.PrimaryButton
import eu.emufii.app.ui.TrailerSpinner
import eu.emufii.app.ui.components.SkyDialogFrame
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.CardBody
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.CardMark
import eu.emufii.app.ui.screens.library.CardRow
import eu.emufii.app.ui.screens.library.CoverArt
import eu.emufii.app.ui.screens.library.GAME_CARD_WIDTH
import eu.emufii.app.ui.screens.library.MiniToggle
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.screens.library.PopupHint
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph
import eu.emufii.app.ui.sky.SkyButton
import eu.emufii.app.ui.sky.SkyButtonKind
import eu.emufii.app.ui.sky.friends.Glyphs
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal enum class Tab(@StringRes val title: Int) {
    Games(R.string.meet_games), Slots(R.string.meet_slots), Community(R.string.meet_community)
}

internal class Board {
    var data by mutableStateOf(JSONObject())
    var selected by mutableStateOf<JSONObject?>(null)
    var loading by mutableStateOf(false)
    var error by mutableIntStateOf(0)
    var tab by mutableStateOf(Tab.Games)
    var form by mutableStateOf("")
    var picker by mutableStateOf(false)
    var entry by mutableStateOf<MeetTarget?>(null)
    var parent by mutableStateOf<Pair<MeetTarget?, JSONObject?>?>(null)
    var query by mutableStateOf("")
    val lock = Mutex()
    lateinit var send: (String, JSONObject, () -> Unit) -> Unit

    fun show(game: JSONObject?, page: String = "") {
        selected = game
        form = page
        query = ""
        picker = false
        error = 0
    }

    fun select(game: JSONObject) {
        show(game)
        send("sync", JSONObject()) {}
    }

    fun openEvent(id: String) {
        parent = entry to selected
        entry = MeetTarget(type = "ticket", ref = id)
        show(null)
    }
}

@Composable
internal fun MeetHost(
    client: CoordinatorClient, profile: Profile, repository: RomsRepository,
    online: Boolean, active: Boolean, visible: Boolean, finder: Boolean, busy: Boolean,
    waiting: String?, onJoin: (String) -> Unit, onHost: (Rom) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val board = remember(profile.id, online) { Board() }
    val scope = rememberCoroutineScope()
    val target by Meet.target.collectAsStateWithLifecycle()
    val offered by Meet.offered.collectAsStateWithLifecycle()
    var open by remember(profile.id) { mutableStateOf(false) }
    var waitRoom by remember(waiting) { mutableStateOf<JSONObject?>(null) }
    var library by remember { mutableStateOf(emptyList<Rom>()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        MeetWatchJob.schedule(app, board.data)
    }
    DisposableEffect(board) {
        onDispose {
            Meet.schedule.value = null
            Meet.unavailable.value = false
        }
    }
    fun close() {
        open = false
    }
    suspend fun refresh(action: String = "sync", payload: JSONObject = JSONObject(), done: () -> Unit = {}) {
        board.lock.withLock {
            if (action != "sync") board.loading = true
            val selected = board.selected
            if (selected != null && !payload.has("game")) payload.put("game", selected)
            try {
                client.meet(profile.id, profile.name, action, payload).onSuccess { data ->
                    currentCoroutineContext().ensureActive()
                    Meet.offer(app, true)
                    board.data = data
                    board.error = 0
                    Meet.schedule.value = scheduledEvents(data)
                    Meet.unavailable.value = false
                    if (selected != null && board.selected === selected && data.has("selected") && !data.isNull("selected")) {
                        board.selected = data.getJSONObject("selected")
                    }
                    if (action in setOf("follow", "schedule", "respond", "available", "pair") &&
                        Build.VERSION.SDK_INT >= 33 && !Notifications.allowed(context) &&
                        !app.getSharedPreferences("emufii_meet", 0).getBoolean("asked", false)) {
                        app.getSharedPreferences("emufii_meet", 0).edit().putBoolean("asked", true).apply()
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    done()
                    withContext(Dispatchers.IO) {
                        MeetWatchJob.schedule(app, data)
                        MeetWatchJob.post(app, profile.id, data)
                    }
                }.onFailure { failure ->
                    if (action == "sync") {
                        if (failure is CoordinatorError.NotFound) {
                            Meet.offer(app, false)
                            Meet.target.value = null
                            Meet.schedule.value = null
                            Meet.unavailable.value = false
                            close()
                            board.error = 0
                            withContext(Dispatchers.IO) { MeetWatchJob.schedule(app) }
                            return@onFailure
                        }
                        Meet.unavailable.value = true
                    }
                    val reason = (failure as? CoordinatorError.Http)?.detail ?: (failure as? CoordinatorError.NotFound)?.detail
                    board.error = when (reason) {
                        "full" -> R.string.meet_full
                        "spark_required" -> R.string.meet_plus
                        "slow_down" -> R.string.meet_slow
                        "already_hosting" -> R.string.meet_busy
                        "no_overlap", "language" -> R.string.meet_incompatible
                        "expired", "not_ready", "stale_match" -> R.string.meet_expired
                        "invalid_meet_request", "invalid_language" -> R.string.meet_invalid
                        else -> R.string.meet_unavailable
                    }
                }
            } finally { board.loading = false }
        }
    }
    board.send = { action, body, done ->
        if (!board.loading && online && active) scope.launch { refresh(action, body, done) }
    }
    LaunchedEffect(online, active, visible, board) {
        if (!online || !active) {
            Meet.schedule.value = null
            Meet.unavailable.value = true
            waitRoom = null
        }
        if (!online || visible) withContext(Dispatchers.IO) { MeetWatchJob.schedule(app) }
    }
    LaunchedEffect(target, visible, busy, board, offered) {
        val link = target ?: return@LaunchedEffect
        if (busy || !visible || !offered) return@LaunchedEffect
        waitRoom = null
        board.parent = null
        board.show(link.rom?.meetGame())
        board.entry = link
        board.picker = link.type == "create" || link.type == "plan"
        if (link.type == "slots") board.tab = Tab.Slots
        open = true
        Meet.target.value = null
    }
    LaunchedEffect(open, board) {
        if (open) library = withContext(Dispatchers.IO) {
            runCatching { repository.cachedOrScan().flatMap { listOf(it) + it.versions }.distinctBy { it.libraryKey } }
                .getOrDefault(emptyList())
        }
    }
    val refreshes by Meet.refresh.collectAsStateWithLifecycle()
    LaunchedEffect(visible, online, active, open, finder, board, refreshes) {
        if (!online || !active || !visible) return@LaunchedEffect
        do {
            refresh()
            delay(if (open || finder) 15_000L else 60_000L)
        } while (Meet.offered.value || board.error != 0)
    }
    LaunchedEffect(waiting, active, online, visible, board) {
        if (waiting == null || !active || !online || !visible) return@LaunchedEffect
        val prefs = app.getSharedPreferences("emufii_meet", 0)
        while (!open) {
            val r = board.data.rows("rooms").firstOrNull { it.text("code") == waiting && it.optBoolean("mine") }
            if (r != null && r.optBoolean("ready") && r.optInt("players") <= 1 &&
                board.data.optLong("now") - r.getLong("created") >= 180_000L) {
                if (prefs.getString("lastWait", null) != r.text("id")) {
                    prefs.edit().putString("lastWait", r.text("id")).apply()
                    board.entry = null
                    board.show(r.getJSONObject("game"))
                    waitRoom = r
                    open = true
                }
                break
            }
            delay(10_000)
        }
    }
    Leaving(Unit.takeIf { open && visible }) {
        // Emptied once out of sight: the sheet leaves as it stood.
        DisposableEffect(board) {
            onDispose {
                if (!open) {
                    waitRoom = null
                    board.entry = null
                    board.parent = null
                    board.show(null)
                }
            }
        }
        val selected = board.selected
        val parent = board.parent
        val step: (() -> Unit)? = when {
            board.picker && board.entry?.type in setOf("plan", "create") -> null
            board.picker -> ({ board.picker = false })
            board.form.isNotEmpty() && board.entry?.type == "plan" -> ({
                board.show(null)
                board.picker = true
            })
            board.form.isNotEmpty() -> ({ board.form = "" })
            parent != null -> ({
                board.parent = null
                board.entry = parent.first
                board.show(parent.second)
            })
            selected != null && waitRoom == null && board.entry?.type != "game" -> ({ board.show(null) })
            else -> null
        }
        fun back() = step?.invoke() ?: close()
        val plan = selected != null && board.form.isNotBlank()
        val link = board.entry?.takeIf { selected == null && it.type in setOf("ticket", "room") }
        val live = link?.takeIf { it.type == "room" }?.let { l -> board.data.rows("rooms").firstOrNull { it.text("id") == l.ref } }
        val eventId = if (link?.type == "ticket") link.ref else live?.text("event")
        val event = eventId?.takeIf { it.isNotEmpty() }?.let { id -> board.data.rows("events").firstOrNull { it.text("id") == id } }
        val cover = if (plan) selected else (event ?: live)?.optJSONObject("game")
        val rom = remember(library, cover) { cover?.let { game -> library.firstOrNull { it.matches(game) } } }
        val creating = board.picker && board.entry?.type == "create"
        fun host(game: JSONObject) {
            val copy = library.firstOrNull { it.matches(game) }
            if (copy != null) { close(); onHost(copy) }
            else board.error = R.string.meet_missing
        }
        fun join(code: String) { close(); onJoin(code) }
        // A hidden game never comes back: the first press only asks.
        var hiding by remember(eventId) { mutableStateOf(false) }
        LaunchedEffect(hiding) {
            if (hiding) {
                delay(4_000)
                hiding = false
            }
        }
        val hide: (() -> Unit)? = event?.takeIf {
            !it.optBoolean("mine") && it.text("answer").isBlank() && it.isNull("bracket") && !board.picker
        }?.let { e ->
            {
                if (!hiding) hiding = true
                else board.send("respond", JSONObject().put("event", e.text("id")).put("answer", "hide")) {
                    Notices.success(context.getString(R.string.meet_hidden))
                    close()
                }
            }
        }

        val page = listOf(board.picker, board.picker && library.isEmpty(), board.form, selected?.text("title"), eventId, waitRoom != null)
        LaunchedEffect(page) { Nav.landOnPage() }

        SkyDialogFrame(onDismiss = ::back, modifier = Modifier.imePadding(), maxWidth = GAME_CARD_WIDTH,
            contentPadding = PaddingValues(0.dp), spacing = 0.dp) {
            NavBack(onBack = ::back)
            NavShortcut(NavKey.X, enabled = hide != null && !board.loading) { hide?.invoke() }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val poster = rom?.takeIf { maxHeight >= 460.dp }
                val thumbnail = if (poster == null) rom else null
                Column {
                    if (poster != null) GamePoster(poster)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!creating && (!online || !active || board.error != 0)) {
                            Line(stringResource(when {
                                !online -> R.string.meet_offline
                                !active -> R.string.meet_inactive
                                else -> board.error
                            }), ink = MaterialTheme.colorScheme.error)
                            if (online && active && board.error == R.string.meet_unavailable) Action(R.string.meet_retry) { board.send("sync", JSONObject()) {} }
                        }
                        val room = waitRoom
                        when {
                            creating -> GamePicker(library, R.string.meet_create_room) {
                                if (!busy) { close(); onHost(it) }
                            }
                            !online || !active -> Unit
                            board.data.length() == 0 -> if (board.error == 0) TrailerSpinner(accentUi(), Modifier.align(Alignment.CenterHorizontally), size = 28.dp, stroke = 3.dp)
                            board.picker -> GamePicker(library,
                                if (board.entry?.type == "plan") R.string.meet_plan else R.string.meet_choose) {
                                if (board.entry?.type == "plan") board.show(it.meetGame(), "event")
                                else board.select(it.meetGame())
                            }
                            selected != null && plan -> Planner(board, selected, thumbnail, ::close)
                            room != null -> WaitCard(board, room, ::close)
                            event != null -> CardBody(enabled = true, contain = null, spacing = 6.dp) {
                                EventDetails(board, event, thumbnail, busy, ::join, ::host, ::close)
                            }
                            live != null -> CardBody(enabled = true, contain = null, spacing = 6.dp) {
                                RoomDetails(board, live, thumbnail, busy, ::join)
                            }
                            link != null -> Caption(stringResource(R.string.meet_expired))
                            else -> BoardContent(board, library, busy, ::join, ::host)
                        }
                        val leave = stringResource(if (step != null) R.string.meet_back else R.string.meet_close)
                        if (hide == null) PopupFooter("B" to leave)
                        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.focusProperties { canFocus = false }
                                .clickable(remember { MutableInteractionSource() }, indication = null, enabled = !board.loading,
                                    onClick = hide)) {
                                PopupHint("X", stringResource(if (hiding) R.string.meet_hide_confirm else R.string.meet_hide))
                            }
                            PopupHint("B", leave)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Actions(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun Action(@StringRes label: Int, primary: Boolean = false, enabled: Boolean = true, run: () -> Unit) {
    SkyButton(stringResource(label), run, enabled = enabled,
        kind = if (primary) SkyButtonKind.Primary else SkyButtonKind.Ghost)
}

@Composable
private fun Tile(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(wellInk(), RoundedCornerShape(PopupTokens.itemCorner)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp), content = content)
}

@Composable
private fun followers(count: Int) = if (count == 0) stringResource(R.string.meet_no_followers)
    else pluralStringResource(R.plurals.meet_followers, count, count)

@Composable
private fun FollowLine(board: Board, game: JSONObject) {
    val key = game.text("key")
    val followed = game.optBoolean("followed") || key.isNotEmpty() && board.data.rows("games").any { it.text("key") == key }
    CardLine(stringResource(R.string.meet_follow), { drawSettingGlyph(SettingGlyph.Bell, it) }, {
        board.send("follow", JSONObject().put("game", game).put("enabled", !followed)) {}
    }, enabled = !board.loading, role = Role.Switch, trailing = { MiniToggle(followed) },
        modifier = Modifier.semantics { toggleableState = ToggleableState(followed) })
}

@Composable
private fun GameActions(board: Board, game: JSONObject, rom: Rom?, host: (JSONObject) -> Unit, busy: Boolean) {
    var expanded by remember(game.text("key")) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MeetHeading(game, game.text("titleId"), rom)
        val week = game.optInt("week")
        val playing = game.optInt("playing")
        Caption(listOfNotNull(
            followers(game.optInt("followers")),
            if (week > 0) pluralStringResource(R.plurals.meet_week, week, week) else null,
            if (playing > 0) pluralStringResource(R.plurals.meet_open_now, playing, playing) else null
        ).joinToString("  ·  "))
        CardLine(stringResource(R.string.meet_create_room), Glyphs.play, { host(game) }, !busy, preferred = !busy)
        CardLine(stringResource(R.string.meet_plan), { drawSettingGlyph(SettingGlyph.Clock, it) },
            { board.show(game, "event") }, enabled = true)
        FollowLine(board, game)
        MeetGroup(R.string.meet_community, Glyphs.people, expanded, { expanded = !expanded },
            stringResource(R.string.meet_community_sub).takeIf { !expanded }) {
            CardLine(stringResource(R.string.meet_available), { drawSettingGlyph(SettingGlyph.Clock, it) },
                { board.show(game, "slot") }, enabled = true)
            CardLine(stringResource(R.string.meet_vote), Glyphs.check, {
                board.send("vote", JSONObject().put("game", game)) { board.show(null); board.tab = Tab.Community }
            }, enabled = !board.loading)
            if (board.data.optBoolean("plus")) CardLine(stringResource(R.string.meet_tourney),
                { drawSettingGlyph(SettingGlyph.Flag, it) }, { board.show(game, "tournament") }, enabled = true)
            CardLine(stringResource(R.string.meet_games), { drawSettingGlyph(SettingGlyph.Bell, it) }, {
                board.show(null)
                board.tab = Tab.Games
            }, enabled = true, plain = true, value = "")
        }
    }
}

@Composable
private fun ColumnScope.BoardContent(
    board: Board, library: List<Rom>, busy: Boolean, join: (String) -> Unit, host: (JSONObject) -> Unit
) {
    val data = board.data
    val game = board.selected
    val tab = board.tab
    val context = LocalContext.current
    fun copy(g: JSONObject) = library.firstOrNull { it.matches(g) }
    fun entries(type: String) = data.rows(type).filter {
        val item = it.getJSONObject("game")
        (game == null || item.text("key") == game.text("key")) &&
            (board.query.isBlank() || item.text("title").contains(board.query.trim(), true))
    }
    if (game == null) {
        val cycle = CardCycle(stringResource(tab.title), tab.ordinal, Tab.entries.size) {
            board.tab = Tab.entries[(tab.ordinal + it).mod(Tab.entries.size)]
            board.query = ""
        }
        CardLine(stringResource(R.string.meet_view), Glyphs.people, { cycle.turn(1) }, enabled = true, cycle = cycle)
    }
    key(game?.text("key"), tab) {
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (game != null) item { GameActions(board, game, copy(game), host, busy) }
            else if (tab != Tab.Community) item {
                MeetField(board.query, R.string.meet_search) { board.query = it }
                CardLine(stringResource(R.string.meet_choose), Glyphs.pad,
                    { board.picker = true }, true, modifier = Modifier.padding(top = 8.dp))
            }
            if (game != null) {
                items(entries("rooms"), { "room:" + it.text("id") }) { r ->
                    Tile {
                        MeetHeading(r.getJSONObject("game"), stringResource(R.string.meet_playing, r.optInt("players")))
                        Line(r.text("host"))
                        Action(if (r.optBoolean("ready")) R.string.meet_join else R.string.meet_opening,
                            true, !busy && r.optBoolean("ready") && !r.optBoolean("mine")) { join(r.text("code")) }
                    }
                }
            }
            if (game != null || tab == Tab.Community) {
                val events = entries("events")
                val list = if (game == null) events.filter {
                    it.text("kind") == "community" || it.text("kind") == "tournament"
                } else events
                if (game == null) item { Community(board) }
                if (list.isEmpty() && game == null) item { Caption(stringResource(R.string.meet_no_events), Modifier.padding(12.dp)) }
                items(list, { "event:" + it.text("id") }) { e ->
                    val g = e.getJSONObject("game")
                    val whenText = context.meetTime(e.getLong("start"), data.getLong("now"))
                    val hostName = e.text("host").ifBlank { stringResource(R.string.meet_volunteer) }
                    val art = if (game == null) copy(g) else null
                    CardRow(if (game == null) g.text("title") else whenText,
                        Modifier.skyTap(RoundedCornerShape(PopupTokens.itemCorner)) { board.openEvent(e.text("id")) },
                        sub = if (game == null) "$whenText  ·  $hostName" else hostName, leading = {
                            if (art != null) CoverArt(art, Modifier.size(40.dp), RoundedCornerShape(8.dp), 14.sp)
                            else CardMark({ drawSettingGlyph(SettingGlyph.Clock, it) })
                        }, trailing = { Caption("${e.names("going").size}/${e.optInt("size")}") })
                }
            }
            if (game != null || tab == Tab.Slots) {
                val slots = entries("slots")
                if (slots.isEmpty() && game == null) item { Caption(stringResource(R.string.meet_no_slots), Modifier.padding(12.dp)) }
                items(slots, { "slot:" + it.text("id") }) { s ->
                    val mine = s.optBoolean("mine")
                    val g = s.getJSONObject("game")
                    Tile {
                        MeetHeading(g, s.text("language").ifBlank { stringResource(R.string.meet_any) }, copy(g))
                        Line("${s.text("name")} · 2–${s.optInt("size")}")
                        Line(context.meetTime(s.getLong("start"), data.getLong("now")) + " — " + context.meetClock(s.getLong("end")))
                        Actions {
                            Action(if (mine) R.string.meet_remove else R.string.meet_pair, !mine) {
                                board.send(if (mine) "withdraw" else "pair", JSONObject().put("slot", s.text("id"))) {
                                    if (!mine) Notices.success(context.getString(R.string.meet_posted))
                                }
                            }
                            if (game == null) Action(R.string.meet_details) { board.select(g) }
                        }
                    }
                }
            }
            if (game == null && tab == Tab.Games) {
                val games = data.rows("games").filter { it.text("title").contains(board.query.trim(), true) }
                if (games.isEmpty()) item { Caption(stringResource(R.string.meet_no_follows), Modifier.padding(12.dp)) }
                items(games, { it.text("key") }) { g ->
                    CardLine(g.text("title"), { drawSettingGlyph(SettingGlyph.Bell, it) }, { board.select(g) },
                        enabled = true, sub = g.text("platform").uppercase(), value = "")
                }
                item {
                    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                        MeetWatchJob.schedule(context, data)
                    }
                    if (!Notifications.allowed(context)) Action(R.string.meet_alerts) {
                        if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }
                }
            }
        }
    }
}

@Composable
private fun Status(text: String, done: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val ink = accentUi()
        if (done) Canvas(Modifier.size(13.dp)) { Glyphs.check(this, ink) }
        Line(text)
    }
}

@Composable
private fun RowScope.Hint(text: String) {
    Text(text, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.5.sp, lineHeight = 14.sp,
        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
}

@Composable
private fun EventDetails(
    board: Board, event: JSONObject, thumbnail: Rom?, busy: Boolean,
    join: (String) -> Unit, host: (JSONObject) -> Unit, close: () -> Unit
) {
    val context = LocalContext.current
    val game = event.getJSONObject("game")
    val time = event.getLong("start")
    val now = board.data.getLong("now")
    val mine = event.optBoolean("mine")
    val going = event.names("going")
    val interested = event.names("interested")
    val answer = event.text("answer")
    val id = event.text("id")
    var confirm by remember(id) { mutableStateOf("") }
    fun act(action: String, data: JSONObject = JSONObject(), done: () -> Unit = {}) {
        board.send(action, data.put("event", id)) { confirm = ""; done() }
    }
    fun respond(value: String) = act("respond", JSONObject().put("answer", if (answer == value) "clear" else value))
    val tournament = event.text("kind") == "tournament"
    val opening = event.optBoolean("opening")
    val canOpen = mine && !opening && time <= now + OPEN_EARLY_MS
    val canJoin = !mine && event.text("code").isNotEmpty()
    val claim = event.optBoolean("claim")
    MeetHeading(game, when {
        mine -> stringResource(R.string.meet_host_me)
        event.text("host").isNotBlank() -> stringResource(R.string.meet_host, event.text("host"))
        else -> stringResource(R.string.meet_volunteer)
    }, thumbnail)
    val label = event.text("label").ifBlank { if (tournament) stringResource(R.string.meet_tourney) else "" }
    if (label.isNotBlank()) Caption(label)
    Text(context.meetTime(time, now), color = accentUi(), fontSize = 17.sp, fontWeight = FontWeight.Black)
    val reminder = (REMINDER_MS / 60_000L).toInt()
    when {
        canJoin || mine && opening -> Status(stringResource(R.string.meet_status_open), true)
        canOpen -> Status(stringResource(R.string.meet_status_host_now), false)
        mine -> Status(stringResource(R.string.meet_status_host, context.meetClock(time - OPEN_EARLY_MS)), false)
        answer == "going" -> Status(stringResource(R.string.meet_status_going, reminder), true)
        answer == "interested" -> Status(stringResource(R.string.meet_status_interested, reminder), true)
    }
    Tile {
        People(pluralStringResource(R.plurals.meet_attending, going.size, going.size, event.getInt("size")), going)
        if (interested.isNotEmpty()) {
            People(pluralStringResource(R.plurals.meet_interested_count, interested.size, interested.size), interested)
        }
    }
    when {
        canJoin -> PrimaryButton(stringResource(R.string.meet_join), { join(event.text("code")) },
            Modifier.fillMaxWidth(), enabled = !busy)
        canOpen -> PrimaryButton(stringResource(R.string.meet_open), { host(game) }, Modifier.fillMaxWidth(), enabled = !busy)
        claim -> PrimaryButton(stringResource(R.string.meet_claim), { act("claim") }, Modifier.fillMaxWidth(),
            enabled = !board.loading)
    }
    if (!mine && event.isNull("bracket") && !canJoin) {
        val full = going.size >= event.optInt("size") && answer != "going"
        val marked = answer == "interested"
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val remove = stringResource(R.string.meet_uninterested)
            SkyButton(stringResource(R.string.meet_interested), { respond("interested") },
                Modifier.weight(1f).semantics { if (marked) contentDescription = remove },
                kind = SkyButtonKind.Ghost, enabled = !board.loading, contentColor = if (marked) accentUi() else null,
                icon = if (!marked) null else { color -> Canvas(Modifier.size(14.dp)) { Glyphs.check(this, color) } })
            SkyButton(stringResource(when {
                answer == "going" -> R.string.meet_withdraw
                full -> R.string.meet_full
                else -> R.string.meet_attend
            }), { respond("going") }, Modifier.weight(1f),
                kind = if (answer == "going" || claim) SkyButtonKind.Ghost else SkyButtonKind.Primary,
                enabled = !board.loading && !full, preferred = answer.isEmpty() && !full && !claim)
        }
        // Once in, the line above already says it, and the calendar row needs the room on a handheld.
        if (answer != "going") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Hint(stringResource(R.string.meet_interested_sub))
            Hint(if (full) "" else stringResource(R.string.meet_attend_sub))
        }
    }
    if (tournament) {
        val bracket = event.optJSONObject("bracket")
        if (bracket == null) {
            if (mine) Action(R.string.meet_start_bracket, enabled = going.size > 1 && time <= now + OPEN_EARLY_MS) { act("bracket") }
        } else if (bracket.text("champion").isNotEmpty()) {
            Line(stringResource(R.string.meet_champion, bracket.text("champion")))
        } else {
            val players = bracket.names("next")
            Line(stringResource(R.string.meet_round, bracket.optInt("round")) + "   " + players.joinToString("  vs  "))
            if (mine) Actions {
                players.forEachIndexed { index, player ->
                    SkyButton(stringResource(R.string.meet_won, player), {
                        act("bracket", JSONObject().put("round", bracket.optInt("round"))
                            .put("remaining", bracket.optInt("remaining")).put("winner", index))
                    }, kind = SkyButtonKind.Ghost)
                }
            }
        }
    }
    if (mine || answer == "going") {
        CardLine(stringResource(R.string.meet_calendar), { drawSettingGlyph(SettingGlyph.Grid, it) }, {
            runCatching { context.startActivity(calendarIntent(event)) }.onFailure {
                board.error = R.string.meet_no_calendar
            }
        }, enabled = true)
    }
    if (!mine) FollowLine(board, game)
    else if (confirm.isNotBlank()) {
        Actions {
            SkyButton(stringResource(R.string.meet_confirm), { act(confirm, done = close) },
                kind = SkyButtonKind.Danger, enabled = !board.loading)
            Action(R.string.meet_back) { confirm = "" }
        }
    } else {
        CardLine(stringResource(R.string.meet_cancel), Glyphs.bin, { confirm = "cancel" },
            enabled = true, danger = true)
        if (event.optBoolean("series")) CardLine(stringResource(R.string.meet_cancel_series),
            Glyphs.bin, { confirm = "seriesCancel" }, enabled = true, danger = true)
    }
}

@Composable
private fun RoomDetails(board: Board, room: JSONObject, thumbnail: Rom?, busy: Boolean, join: (String) -> Unit) {
    val game = room.getJSONObject("game")
    val ready = room.optBoolean("ready")
    MeetHeading(game, room.text("host").takeIf { it.isNotBlank() }?.let { stringResource(R.string.meet_host, it) }.orEmpty(),
        thumbnail)
    Status(stringResource(R.string.meet_status_open), true)
    Tile { Caption(stringResource(R.string.meet_playing, room.optInt("players"))) }
    PrimaryButton(stringResource(if (ready) R.string.meet_join else R.string.meet_opening), { join(room.text("code")) },
        Modifier.fillMaxWidth(), enabled = !busy && ready && !room.optBoolean("mine"))
    FollowLine(board, game)
}

@Composable
private fun People(label: String, players: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Caption(label)
        Line(players.joinToString("  ·  "), Modifier.weight(1f))
    }
}

@Composable
private fun Community(board: Board) {
    val data = board.data
    val context = LocalContext.current
    val poll = data.getJSONObject("poll")
    Tile {
        Text(stringResource(R.string.meet_sunday), fontSize = 19.sp, fontWeight = FontWeight.Black)
        Caption(stringResource(R.string.meet_poll))
        if (poll.has("ends")) Line(context.meetTime(poll.getLong("ends") + 172_800_000L, data.getLong("now")))
        poll.rows("choices").take(8).forEach { choice ->
            val g = choice.getJSONObject("game")
            val picked = g.text("key") == poll.text("mine")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Line("${choice.getInt("count")}  ·  ${g.text("title")}", Modifier.weight(1f).padding(end = 8.dp))
                Action(if (picked) R.string.meet_voted else R.string.meet_vote, enabled = !picked) {
                    board.send("vote", JSONObject().put("game", g)) {}
                }
            }
        }
        Action(R.string.meet_nominate) { board.picker = true }
    }
    if (data.optBoolean("linked")) {
        val mention = data.optBoolean("mention")
        CardLine(stringResource(R.string.meet_discord), Glyphs.discord,
            { board.send("mention", JSONObject().put("enabled", !mention)) {} }, enabled = !board.loading,
            sub = stringResource(R.string.meet_discord_sub), role = Role.Switch, trailing = { MiniToggle(mention) })
    } else Tile { Caption(stringResource(R.string.meet_link)) }
    val totals = data.getJSONObject("totals")
    Tile {
        Line(stringResource(R.string.meet_metric, totals.optInt("matched"), totals.optInt("hosted")))
        val stats = data.optJSONObject("stats")
        if (stats != null) Line(stringResource(R.string.meet_stats, stats.optInt("hosted"), stats.optInt("matched"), stats.optInt("peak")))
        else Caption(stringResource(R.string.meet_plus))
    }
}

@Composable
private fun WaitCard(board: Board, room: JSONObject, close: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Tile {
            MeetHeading(room.getJSONObject("game"), stringResource(R.string.meet_waiting))
            Caption(stringResource(R.string.meet_wait_info, followers(board.selected?.optInt("followers") ?: 0)))
            Action(R.string.meet_plan, true) { board.form = "event" }
            Action(R.string.meet_ping, enabled = board.data.optLong("pingAfter") <= board.data.optLong("now")) {
                board.send("ping", JSONObject().put("room", room.text("id")), close)
            }
            Action(R.string.meet_keep, run = close)
        }
    }
}
