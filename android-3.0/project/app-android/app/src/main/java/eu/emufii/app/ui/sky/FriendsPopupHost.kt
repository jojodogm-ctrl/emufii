package eu.emufii.app.ui.sky

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.party.PartyController
import eu.emufii.app.party.PartyService
import eu.emufii.app.profile.FriendCode
import eu.emufii.app.social.FriendsUi
import eu.emufii.app.social.Group
import eu.emufii.app.social.Person
import eu.emufii.app.social.PersonAction
import eu.emufii.app.ui.FriendsPopup
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.LocalFriendsData
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.PopupClock
import eu.emufii.app.ui.copyToClipboard
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.fadeInPlace
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.LocalNavCursorOpacity
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavBumpers
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.sky.friends.TypingArgs
import eu.emufii.app.ui.sky.friends.TypingFace
import eu.emufii.app.ui.sky.friends.TypingFooter
import eu.emufii.app.ui.sky.friends.DIM
import eu.emufii.app.ui.sky.friends.FriendsCard
import eu.emufii.app.ui.sky.friends.FriendsScene
import eu.emufii.app.ui.sky.friends.ListRow
import eu.emufii.app.ui.sky.friends.PLATE_GAP
import eu.emufii.app.ui.sky.friends.PLATE_WIDTH
import eu.emufii.app.ui.sky.friends.PartyTablePlate
import eu.emufii.app.ui.sky.friends.PeopleOwner
import eu.emufii.app.ui.sky.friends.PersonFace
import eu.emufii.app.ui.sky.friends.PersonPlate
import eu.emufii.app.ui.sky.friends.RING_AT
import eu.emufii.app.ui.sky.friends.SECOND_WIDTH
import eu.emufii.app.ui.sky.friends.Second
import eu.emufii.app.ui.sky.friends.Spot
import eu.emufii.app.ui.sky.friends.TableCalls
import eu.emufii.app.ui.sky.friends.aliasOf
import eu.emufii.app.ui.sky.friends.arrange
import eu.emufii.app.ui.sky.friends.codeError
import eu.emufii.app.ui.sky.friends.isKeyboard
import eu.emufii.app.ui.sky.friends.matches
import eu.emufii.app.ui.rememberPopupClock
import eu.emufii.app.ui.sky.friends.rememberRowMargin
import eu.emufii.app.ui.sky.friends.rememberTalkPulse
import eu.emufii.app.ui.sky.friends.touchOnly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun FriendsPopupHost(
    railShown: Boolean,
    scene: FriendsScene = remember { FriendsScene() },
    railPhase: State<Float>? = null,
    popupClock: PopupClock? = if (railPhase == null) rememberPopupClock(FriendsPopup.open) else null,
    detailClock: PopupClock = rememberPopupClock(scene.second != null),
    headerHeight: Dp = 0.dp,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = FriendsPopup::close,
) {
    val data = LocalFriendsData.current ?: return
    val open = FriendsPopup.open
    val k = popupClock
    val gone by remember(k, railPhase) { derivedStateOf { k?.gone ?: (railPhase!!.value <= 0f) } }
    // Composed off screen once the home has settled: opening then only places it, the list and its avatars already there.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(WARM_MS)
        warm = true
    }
    val visible = open || !gone
    // Drawn once, all but transparent, while hidden: the glyphs, avatars and shadows reach the GPU before the first opening.
    val ghost = remember { mutableStateOf(false) }
    val ghostFace = remember { mutableStateOf<Second?>(null) }
    var navReady by remember(open) { mutableStateOf(!open) }
    LaunchedEffect(open, railPhase) {
        if (open && railPhase == null) {
            withFrameNanos { }
            navReady = true
        }
    }
    val navOn = if (railPhase == null) visible && navReady else open
    if (!visible && !warm) return

    val context = LocalContext.current
    val hub = data.hub
    val live by hub.state.collectAsStateWithLifecycle()
    // A leaving popup shows what it showed.
    val held = remember { arrayOf(live) }
    if (open || gone) held[0] = live
    val ui = held[0]
    val loading = ui === FriendsUi.EMPTY
    val library by produceState(emptyList<Rom>(), data.romsRepo) {
        value = withContext(Dispatchers.IO) { runCatching { data.romsRepo.cachedOrScan() }.getOrDefault(emptyList()) }
    }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val owner = remember(listState) { PeopleOwner(listState, scope) }

    val fresh = remember(ui, scene.query) {
        ui.groups.flatMap { g -> g.people.filter { matches(it, scene.query) }.map { ListRow(it, g.group) } }
    }
    val rows = remember(fresh, owner.focused) { arrange(fresh, scene.frozen, owner.focused) }
    SideEffect { scene.frozen = rows.map { it.person.key to it.group } }
    LaunchedEffect(warm, loading) {
        // Under the splash only: drawn faint enough to be painted at all, it would show over the home.
        if (railPhase != null || !warm || FriendsPopup.open || !Nav.veiled) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        PopupGhosts.drawing++
        try {
            ghost.value = true
            ghostFace.value = rows.firstOrNull()?.person?.let { Second.Of(it) }
            repeat(GHOST_FRAMES) { withFrameNanos { } }
            ghostFace.value = Second.Add
            repeat(GHOST_FRAMES) { withFrameNanos { } }
        } finally {
            ghostFace.value = null
            ghost.value = false
            PopupGhosts.drawing--
        }
    }
    val seen: () -> Boolean = { ghost.value }

    remember(open) {
        if (open) {
            val first = fresh.firstOrNull { it.group == Group.FOR_YOU }
                ?: fresh.firstOrNull { it.group == Group.PLAYING }
                ?: fresh.firstOrNull { it.group == Group.ONLINE }
            val spot = when {
                first != null -> Spot.List
                loading -> Spot.Search
                else -> Spot.Party
            }
            scene.reset(spot, first?.person?.key)
            scope.launch { listState.scrollToItem(0) }
        }
        open
    }

    var index = rows.indexOfFirst { it.person.key == scene.selectedKey }
    if (index < 0) scene.selectedKey?.let(::aliasOf)?.let { alias -> index = rows.indexOfFirst { it.person.key == alias } }
    if (index < 0) index = scene.lastIndex.coerceAtMost(rows.lastIndex).coerceAtLeast(0)
    owner.count = rows.size
    owner.selected = index
    owner.marginPx = rememberRowMargin()
    SideEffect {
        rows.getOrNull(index)?.let {
            scene.selectedKey = it.person.key
            scene.lastIndex = index
        }
    }

    val profile = data.profile
    val copied = context.getString(R.string.fp_code_copied)
    val copyCode = {
        val code = ui.myFriendCode.ifBlank { profile.id }
        copyToClipboard(context, "Emufii", FriendCode.format(code))
        scene.say(copied, key = "copied")
    }
    val share = {
        val text = context.getString(R.string.friends_share_text, FriendCode.format(ui.myFriendCode.ifBlank { profile.id }))
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }, null))
    }
    val openPerson: (Person, Rect?) -> Unit = { p, at ->
        scene.selectedKey = p.key
        scene.open(Second.Of(p), at, Spot.List)
    }
    owner.onSelect = { i ->
        rows.getOrNull(i)?.let {
            scene.selectedKey = it.person.key
            scene.lastIndex = i
        }
    }
    owner.onActivate = { rows.getOrNull(owner.selected)?.let { openPerson(it.person, owner.itemRect(owner.selected)) } }
    val openTable: (Rect?) -> Unit = { at ->
        val back = if (owner.focused && rows.isNotEmpty()) Spot.List else Spot.Party
        scene.open(Second.Table, at, back)
    }
    val openAdd: (Rect?) -> Unit = { at ->
        val back = when {
            at != null && (rows.isNotEmpty() || scene.query.isNotBlank()) -> Spot.Add
            owner.focused && rows.isNotEmpty() -> Spot.List
            rows.isEmpty() -> Spot.Empty
            else -> Spot.Party
        }
        scene.open(Second.Add, at, back)
    }

    val voice = ui.party?.voice
    val micAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            PartyController.refreshVoice(context)
            if (PartyController.active) PartyService.show(context)
            hub.setMicMuted(false)
        }
    }
    val toggleMic = {
        val v = ui.party?.voice
        if (v != null && v.inPartyCall) {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) micAsk.launch(Manifest.permission.RECORD_AUDIO)
            else hub.setMicMuted(!v.micMuted)
        }
    }
    val toggleSound = { ui.party?.voice?.takeIf { it.inPartyCall }?.let { hub.setSoundMuted(!it.soundMuted) } }
    val createParty: () -> Unit = { hub.createParty() }
    val calls = TableCalls(
        create = createParty,
        mic = toggleMic,
        sound = { toggleSound() },
        respond = { game, accept, ready -> hub.respond(game, accept, ready) },
        control = { game, action -> PartyController.control(game.id, action) },
        leave = {
            hub.leaveParty()
            if (scene.second == Second.Table) scene.close(Spot.Party)
        },
        volume = { steps -> hub.stepVoiceVolume(steps) },
        voice = { mode -> hub.setVoice(mode) },
    )

    val invalid = context.getString(R.string.friends_error_invalid)
    val self = context.getString(R.string.friends_error_self)
    val duplicate = context.getString(R.string.friends_error_duplicate)
    val failed = context.getString(R.string.friend_request_failed)
    var addError by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    LaunchedEffect(scene.typing.text) { addError = null }
    val sendRequest = sendRequest@{
        if (sending) return@sendRequest
        val known = ui.people.mapNotNull { it.friendCode }.toSet() + data.friendStore.friends.value.map { it.code }
        addError = codeError(scene.typing.text, profile.id, known, invalid, self, duplicate)
        if (addError != null) return@sendRequest
        val code = FriendCode.normalize(scene.typing.text) ?: return@sendRequest
        sending = true
        scope.launch {
            val shown = FriendCode.format(code)
            data.client.sendFriendRequest(profile.id, code, profile.name).fold(
                onSuccess = { status ->
                    if (status == "mutual") {
                        data.friendStore.addAgreed(code, null, profile.id)
                        scene.selectedKey = "f:$code"
                        scene.say(context.getString(R.string.friend_request_mutual, shown))
                    } else {
                        scene.say(context.getString(R.string.friend_request_sent, shown))
                    }
                    scene.close()
                },
                onFailure = { addError = failed }
            )
            sending = false
        }
    }
    val endSearch = scene::finishSearch
    // A finger outside the plate in front goes back one level, as B does, without B's erasing of a typed character.
    val stepBack: () -> Unit = {
        if (FriendsPopup.open) scene.back(onDismiss)
    }
    val myCode = ui.myFriendCode.ifBlank { profile.id }
    val typingCalls = rememberUpdatedState(copyCode to { if (scene.second == Second.Search) endSearch() else sendRequest() })
    // Not kept composed while hidden: the caret's blink would draw a frame on every vsync.
    val typingFace = @Composable { search: Boolean, live: Boolean ->
        val args = TypingArgs(search, myCode, addError.takeIf { !search }, sending && !search,
            matchCount = rows.size.takeIf { search && scene.query.isNotBlank() })
        val last = remember { arrayOf(args) }
        if (live) last[0] = args
        TypingFace(last[0], scene.typing, live, { typingCalls.value.first() }, { typingCalls.value.second() })
    }
    LaunchedEffect(scene.openTick) { if (scene.typingFace) Nav.landOnPage() }

    LaunchedEffect(scene) {
        snapshotFlow { scene.second to scene.typing.text }.collect { (face, text) -> if (face == Second.Search) scene.query = text }
    }
    LaunchedEffect(ui.partyError) { ui.partyError?.takeIf { FriendsPopup.open }?.let { scene.say(it, eu.emufii.app.ui.notify.NoticeKind.ERROR, key = "party-error") } }
    val talk = rememberTalkPulse(visible && ui.party?.members?.any { it.speaking } == true)

    val secondShown by remember(detailClock) { derivedStateOf { !detailClock.gone } }
    val live1 = open && scene.second == null
    val live2 = open && scene.second != null
    val listOpacity = remember(detailClock) { derivedStateOf { detailClock.friendsListOpacity } }
    val detailOpacity = remember(detailClock, railPhase) { derivedStateOf {
        if (railPhase != null) detailClock.friendsDetailOpacity else detailClock.rowsLight
    } }
    val hold1 = remember(k, railPhase) { derivedStateOf {
        !FriendsPopup.open || if (railPhase != null) railPhase.value < 0.80f else !k!!.settled
    } }
    val hold2 = remember(scene, detailClock, railPhase) { derivedStateOf {
        !FriendsPopup.open || (!scene.typingFace && !detailClock.settled) || (railPhase != null && railPhase.value < 0.80f)
    } }

    NavLayer(
        onBack = onDismiss, active = navOn,
        modifier = (if (railPhase == null) Modifier.fillMaxSize() else modifier).placedWhen { visible || seen() },
        exitCursorAlpha = railPhase?.let { { railExitCursorAlpha(it.value) } },
    ) {
        val layer = LocalNavLayer.current
        val typing = scene.typingFace
        BackHandler(enabled = open && layer != null && layer === Nav.topLayer, onBack = stepBack)
        // The stops stay where they are; only which one is preferred changes, so the landing looks at all of them.
        LaunchedEffect(scene.landTick) { if (FriendsPopup.open) Nav.landOnPage() }
        NavBack(enabled = open && scene.second != null) {
            if (!typing || !scene.typing.erase()) stepBack()
        }
        NavShortcut(NavKey.Y, enabled = open) {
            when {
                typing -> scene.typing.shift = !scene.typing.shift
                scene.second == null && owner.focused -> rows.getOrNull(owner.selected)?.person
                    ?.takeIf { PersonAction.INVITE_TO_PARTY in it.actions && !it.invited }
                    ?.let(hub::inviteToParty)
            }
        }
        NavShortcut(NavKey.X, enabled = open && (typing || scene.second == null)) {
            when (scene.second) {
                Second.Search -> {
                    scene.query = ""
                    scene.close(Spot.Search)
                }
                Second.Add -> scene.close()
                else -> openAdd(null)
            }
        }
        NavShortcut(NavKey.Start, enabled = open && (typing || railPhase != null)) {
            when (scene.second) {
                Second.Add -> sendRequest()
                Second.Search -> endSearch()
                else -> stepBack()
            }
        }
        NavShortcut(NavKey.Select, enabled = open && scene.second == null) {
            openTable(scene.headRect)
        }
        NavShortcut(NavKey.L3, enabled = open && voice?.inPartyCall == true) { toggleMic() }
        NavShortcut(NavKey.R3, enabled = open && voice?.inPartyCall == true) { toggleSound() }
        NavBumpers(enabled = open && scene.second == null && owner.focused && rows.size > 1) { step ->
            val starts = rows.indices.filter { it == 0 || rows[it].group != rows[it - 1].group }
            val at = owner.selected
            val mine = starts.lastOrNull { it <= at } ?: 0
            val to = if (step > 0) starts.getOrNull(starts.indexOf(mine) + 1)
            else if (at != mine) mine else starts.getOrNull(starts.indexOf(mine) - 1)
            to?.let(owner::jump)
        }

        val list = @Composable { maxHeader: Dp? ->
            CompositionLocalProvider(LocalNavHold provides hold1, LocalNavCursorOpacity provides listOpacity.takeIf { railPhase != null }) {
                Column(Modifier.fillMaxSize()) {
                    FriendsCard(
                        scene = scene,
                        ui = ui,
                        rows = rows,
                        owner = owner,
                        listState = listState,
                        library = library,
                        live = live1,
                        loading = loading,
                        talk = talk,
                        headIn = { 1f },
                        listIn = { 1f },
                        onHead = openTable,
                        onCreate = createParty,
                        onLinkDiscord = { hub.linkDiscord() },
                        onCopyCode = copyCode,
                        onShare = share,
                        onSearch = { at -> scene.open(Second.Search, at, Spot.Search) },
                        onAdd = openAdd,
                        onMic = toggleMic,
                        onSound = { toggleSound() },
                        onOpen = openPerson,
                        onAccept = { hub.accept(it) },
                        onDecline = { hub.decline(it) },
                        behind = scene.second != null || (secondShown && (railPhase == null || !scene.shown.isKeyboard)),
                        backLabel = stringResource(if (railPhase != null) R.string.fp_hint_back else R.string.panel_hint_close),
                        maxHeader = maxHeader,
                    )
                }
            }
        }
        val details = @Composable { shown: Second, contentModifier: Modifier ->
            val keepKeyboard = railPhase != null && shown.isKeyboard
            CompositionLocalProvider(LocalNavHold provides hold2, LocalNavCursorOpacity provides detailOpacity, LocalNavLayer provides layer.takeIf { live2 || keepKeyboard }) {
                Column(
                    contentModifier,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val body = Modifier.weight(1f, fill = false).fillMaxWidth()
                        .then(if (shown == Second.Table) Modifier else Modifier.fadingScroll())
                    Box(body) {
                        androidx.compose.runtime.key(scene.openTick) {
                            when (shown) {
                                is Second.Of -> PersonFaces(scene, shown, ui, library, live2, hold2, hub)
                                Second.Table -> TableFaces(ui, library, live2, hold2, talk, calls)
                                Second.Add, Second.Search -> typingFace(shown == Second.Search, live2)
                            }
                        }
                    }
                    if (shown.isKeyboard) TypingFooter()
                    else {
                        Spacer(Modifier.height(2.dp))
                        PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.fp_hint_back),
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (railPhase != null) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val viewport = maxHeight
                val topInset = headerHeight + 8.dp
                Box(
                    Modifier.matchParentSize().wrapContentHeight(Alignment.Top, unbounded = true).height(viewport)
                        .padding(start = RAIL_PLATE_INSET, end = RAIL_PLATE_INSET, top = topInset, bottom = 10.dp)
                        .placedWhen { live1 || listOpacity.value > 0f }
                        .graphicsLayer { alpha = listOpacity.value }
                        .then(if (live1) touchOnly {} else Modifier)
                ) { list((viewport - topInset - 10.dp).coerceAtLeast(0.dp) * 0.55f) }
                val shown = scene.shown
                if (shown != null && (live2 || secondShown)) {
                    details(shown,
                        Modifier.fillMaxWidth().graphicsLayer { alpha = detailOpacity.value }
                            .then(if (live2) touchOnly {} else Modifier)
                            .padding(horizontal = RAIL_PLATE_INSET, vertical = 10.dp)
                    )
                }
            }
        } else if (k != null) {
            Box(Modifier.fillMaxSize()) {
                RailPopupScrim({ k.value }, stepBack)
                BoxWithConstraints(Modifier.fillMaxSize().padding(railPopupInsets(railShown))) {
                    val sideBySide = maxWidth >= PLATE_WIDTH + PLATE_GAP + SECOND_WIDTH
                    Box(Modifier.graphicsLayer { alpha = if (sideBySide) 1f else listOpacity.value }) {
                        RailPlate(k, { FriendsPopup.anchor }, seen, satin = true) { list(null) }
                        Box(Modifier.matchParentSize()
                            .graphicsLayer { alpha = DIM * detailClock.value }
                            .background(Color.Black, RailPlateShape)
                            .then(if (live2) touchOnly(stepBack) else Modifier))
                    }
                    val ghosted = ghostFace.value.takeIf { !visible }
                    val shown = ghosted ?: scene.shown
                    if (shown != null && (scene.second != null || secondShown || ghosted != null)) {
                        Box(
                            Modifier
                                .align(if (sideBySide) Alignment.CenterStart else Alignment.Center)
                                .offset(x = if (sideBySide) PLATE_WIDTH + PLATE_GAP else 0.dp)
                                .width(SECOND_WIDTH)
                                .heightIn(max = maxHeight)
                                .graphicsLayer {
                                    if (ghosted == null) return@graphicsLayer
                                    alpha = railGhost()
                                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                                }
                                .grownRailPlate(detailClock, { scene.anchor }, { ghosted != null }, satin = true)
                                .then(if (live2) touchOnly {} else Modifier)
                                .padding(start = RAIL_PLATE_INSET, end = RAIL_PLATE_INSET, top = RAIL_PLATE_INSET, bottom = 10.dp)
                        ) {
                            // Folding away, its stops leave at once: the ring grows in on the row instead of flying back from here.
                            OnGlass { details(shown, Modifier.fillMaxWidth()) }
                        }
                    }
                }
            }
        }
    }
}

/** A person's faces cross in place on the same plate, resized from the top; the ring waits for the new one to settle. */
@Composable
private fun PersonFaces(
    scene: FriendsScene,
    shown: Second.Of,
    ui: FriendsUi,
    library: List<Rom>,
    live: Boolean,
    hold: androidx.compose.runtime.State<Boolean>,
    hub: eu.emufii.app.social.FriendsHub,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kept = remember(shown) { arrayOf(shown.person) }
    if (live) ui.person(shown.person.key)?.let { kept[0] = it }
    val person = kept[0]
    AnimatedContent(
        targetState = scene.personFace,
        transitionSpec = {
            (EnterTransition.None togetherWith ExitTransition.None)
                .using(SizeTransform(clip = false) { _, _ -> tween(FACE_SIZE_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)) })
        },
        contentAlignment = Alignment.TopCenter,
        label = "person-face"
    ) { face ->
        val swap = transition
        val faceHold = remember { derivedStateOf { hold.value || swap.isRunning } }
        CompositionLocalProvider(LocalNavHold provides faceHold) {
            Column(
                Modifier.fillMaxWidth().fadeInPlace(swap, tween(FACE_IN_MS, delayMillis = FACE_OVERLAP_MS), tween(FACE_OUT_MS)),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                PersonPlate(
                    person = person,
                    face = face,
                    library = library,
                    live = live && face == scene.personFace,
                    onJoin = { hub.join(person) },
                    onRequestJoin = {
                        scope.launch {
                            val sent = hub.requestToJoin(person)?.await() == true
                            if (sent) scene.say(context.getString(R.string.fp_join_asked, person.name))
                            else scene.say(context.getString(R.string.friend_request_failed), eu.emufii.app.ui.notify.NoticeKind.ERROR)
                            if (sent) scene.close()
                        }
                    },
                    onInvite = { hub.inviteToParty(person) },
                    onHostPick = { scene.personFace = PersonFace.Games },
                    onHost = { rom -> hub.hostAndInvite(person, rom) },
                    onRemoveAsk = { scene.personFace = PersonFace.Remove },
                    onRemove = {
                        hub.removeFriend(person)
                        scene.close()
                    },
                    onBackToMain = { scene.personFace = PersonFace.Main },
                    onAccept = {
                        hub.accept(person)
                        scene.close()
                    },
                    onDecline = {
                        hub.decline(person)
                        scene.close()
                    },
                )
            }
        }
    }
}

/** The table without a party and with one cross in place, resized from the top, as a person's faces do. */
@Composable
private fun TableFaces(
    ui: FriendsUi,
    library: List<Rom>,
    live: Boolean,
    hold: androidx.compose.runtime.State<Boolean>,
    talk: androidx.compose.runtime.State<Float>,
    calls: TableCalls,
) {
    // Leaving the party, the table that goes keeps the party it showed.
    val last = remember { arrayOf(ui.party) }
    ui.party?.let { last[0] = it }
    AnimatedContent(
        targetState = ui.party != null,
        transitionSpec = {
            (EnterTransition.None togetherWith ExitTransition.None)
                .using(SizeTransform(clip = false) { _, _ -> tween(FACE_SIZE_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)) })
        },
        contentAlignment = Alignment.TopCenter,
        label = "table-face"
    ) { inParty ->
        val swap = transition
        val faceHold = remember { derivedStateOf { hold.value || swap.isRunning } }
        CompositionLocalProvider(LocalNavHold provides faceHold) {
            Column(
                Modifier.fillMaxWidth().fadeInPlace(swap, tween(FACE_IN_MS, delayMillis = FACE_OVERLAP_MS), tween(FACE_OUT_MS)),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                PartyTablePlate(ui.copy(party = if (inParty) ui.party ?: last[0] else null), library, live && inParty == (ui.party != null), talk, calls)
            }
        }
    }
}

private const val WARM_MS = 600L
private val PopupClock.friendsProgress: Float get() = (value + rows.value) * 0.5f
internal val PopupClock.friendsListOpacity: Float get() = 1f - Ease.Dissolve.transform((friendsProgress / 0.74f).coerceIn(0f, 1f))
private val PopupClock.friendsDetailOpacity: Float get() = Ease.Dissolve.transform(((friendsProgress - 0.12f) / 0.88f).coerceIn(0f, 1f))
private const val GHOST_FRAMES = 3

private const val FACE_SIZE_MS = 220
private const val FACE_OUT_MS = 90
// The new face starts before the old one is gone: waiting for it left the plate empty for three or four frames.
private const val FACE_OVERLAP_MS = 45
private const val FACE_IN_MS = 160
