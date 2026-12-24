package eu.emufii.app.ui.sky

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.profile.FrameEntry
import eu.emufii.app.profile.Profile
import eu.emufii.app.profile.ProfileFrames
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.profile.ProfileSync
import eu.emufii.app.profile.ServerProfile
import eu.emufii.app.profile.refusesGifs
import eu.emufii.app.ui.components.FramedAvatar
import eu.emufii.app.ui.components.PictureFlow
import eu.emufii.app.ui.components.SparkReason
import eu.emufii.app.ui.components.avatarTones
import eu.emufii.app.ui.components.avatarFrame
import eu.emufii.app.ui.components.drawStatus
import eu.emufii.app.ui.components.fadingScroll
import eu.emufii.app.ui.components.openKofi
import eu.emufii.app.ui.components.rememberPictureFlow
import eu.emufii.app.ui.components.shape
import eu.emufii.app.ui.DrawnCheck
import eu.emufii.app.ui.MotionHold
import eu.emufii.app.ui.TrailerSpinner
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.nav.RING_ROOM
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.PopupHint
import eu.emufii.app.ui.PopupMotion
import eu.emufii.app.ui.rememberPopupClock
import eu.emufii.app.ui.LocalOnGlass
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.sky.friends.PLATE_WIDTH
import eu.emufii.app.ui.theme.TouchTarget
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class ProfileFace { Main, Frames }

internal class ProfileMenu(
    val store: ProfileStore,
    val pictures: PictureFlow,
    private val lastError: MutableState<String?>,
    private val onSettings: () -> Unit,
    private val onRelink: () -> Unit,
) {
    val client = CoordinatorClient()
    var open by mutableStateOf(false)
        private set
    var face by mutableStateOf(ProfileFace.Main)
        private set
    var previewFrame by mutableStateOf<FrameEntry?>(null)
    var returnToFrame by mutableStateOf(false)
        private set
    var returningToRail by mutableStateOf(false)
        private set
    var anchor by mutableStateOf<Rect?>(null)
    val error: String? get() = lastError.value

    fun show() {
        QuickPanel.close()
        eu.emufii.app.ui.FriendsPopup.close()
        face = ProfileFace.Main
        returnToFrame = false
        returningToRail = false
        lastError.value = null
        open = true
    }

    fun frames(current: FrameEntry?) {
        previewFrame = current
        face = ProfileFace.Frames
    }

    fun back() {
        if (face == ProfileFace.Frames) {
            returnToFrame = true
            face = ProfileFace.Main
        } else {
            returningToRail = true
            open = false
        }
    }

    fun close() {
        returningToRail = false
        open = false
    }

    fun railRestored() {
        returningToRail = false
    }

    fun settings() {
        close()
        onSettings()
    }

    fun relink() {
        close()
        onRelink()
    }
}

@Composable
internal fun rememberProfileMenu(store: ProfileStore, onSettings: () -> Unit, onRelink: () -> Unit): ProfileMenu {
    val error = remember(store) { mutableStateOf<String?>(null) }
    val pictures = rememberPictureFlow(store, onPhoto = { error.value = it }, onBanner = { error.value = it })
    val settings by rememberUpdatedState(onSettings)
    val relink by rememberUpdatedState(onRelink)
    val menu = remember(store, pictures) { ProfileMenu(store, pictures, error, { settings() }, { relink() }) }
    val context = LocalContext.current
    val profile by store.profile.collectAsStateWithLifecycle()
    val online by eu.emufii.app.settings.EmufiiOnline.enabled.collectAsStateWithLifecycle()
    LaunchedEffect(menu.open, profile.id, online) {
        if (menu.open && online) ProfileSync.get(context).refresh(menu.client, profile, force = true)
    }
    return menu
}

@Composable
internal fun ProfilePopupHost(menu: ProfileMenu) {
    val open = menu.open
    val k = rememberPopupClock(open)
    val shown by remember { derivedStateOf { !k.gone } }
    // The library's Ken Burns and slow clocks hold still under the card: stepping at 30 Hz behind a moving card and a
    // fading scrim, they had the whole screen redrawn on the RenderThread in 16 to 35 ms a frame.
    val visible = open || shown
    if (visible) HoldProfileBackdrop()
    // Composed and measured unplaced once the home has settled: the banner, the picture and its frame are decoded
    // before the first opening, which then only places and draws them.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(WARM_MS)
        warm = true
    }
    // Drawn faint for a few frames under the splash, as the friends popup is: its shaders compiled on the first
    // opening after an install, 96 ms over three frames on the Thor.
    var ghost by remember { mutableStateOf(false) }
    LaunchedEffect(warm) {
        if (!warm || menu.open || !eu.emufii.app.ui.nav.Nav.veiled) return@LaunchedEffect
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        PopupGhosts.drawing++
        try {
            ghost = true
            repeat(GHOST_FRAMES) { androidx.compose.runtime.withFrameNanos { } }
            PopupGhosts.fading = true
            repeat(GHOST_FRAMES) { androidx.compose.runtime.withFrameNanos { } }
        } finally {
            PopupGhosts.fading = false
            ghost = false
            PopupGhosts.drawing--
        }
    }
    if (!visible && !warm) return
    val outer = LocalNavHold.current
    val hold = remember(outer, menu) { derivedStateOf { outer?.value == true || !menu.open || !k.settled } }
    val insets = railPopupInsets(railShown = true)
    NavLayer(
        onBack = menu::close,
        modifier = Modifier.fillMaxSize().unplacedUnless { shown || menu.open || ghost },
        active = open,
    ) {
        Box(Modifier.fillMaxSize()) {
            RailPopupScrim({ k.value }) { if (menu.open) menu.back() }
            BoxWithConstraints(Modifier.fillMaxSize().padding(insets)) {
                val scroll = rememberScrollState()
                val width = minOf(maxWidth, PLATE_WIDTH)
                val height = minOf(width / 3, BANNER_HEIGHT)
                val top = with(LocalDensity.current) { -scroll.value.toDp() }
                val context = LocalContext.current
                val profile by menu.store.profile.collectAsStateWithLifecycle()
                val server by remember(context) { ProfileSync.get(context) }.server.collectAsStateWithLifecycle()
                val progress = frameProgress(menu)
                val target = DpSize(width, if (maxWidth >= FRAME_WIDE) maxHeight * FRAME_ART_HEIGHT else 160.dp)
                val banner = rememberBanner(profile.bannerFile, target, visible && !server.refusesGifs && progress == 0f)
                val header = ProfileHeader(width, height, AVATAR, AVATAR_START + AVATAR / 2, height / 2, top, banner)
                val frames = FrameTransition(progress, header, minOf(maxWidth, FRAME_PICKER_WIDTH))
                RailPlate(k, { menu.anchor }, { ghost }, intoRound = true, contentInset = 0.dp, width = frames.width) {
                    CompositionLocalProvider(LocalNavHold provides hold) {
                        ProfileMenuFaces(menu, frames, scroll, modifier = Modifier.clip(RailPlateShape))
                    }
                }
            }
        }
    }
}

/** Measured while hidden, so its images are decoded before the first opening, but never placed: nothing drawn, nothing touched. */
private fun Modifier.unplacedUnless(placed: () -> Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { if (placed()) placeable.place(0, 0) }
}

@Composable
private fun HoldProfileBackdrop() {
    DisposableEffect(Unit) {
        val before = MotionHold.held
        MotionHold.held = true
        onDispose { MotionHold.held = before }
    }
}

@Composable
internal fun RailProfileBody(
    menu: ProfileMenu,
    frames: FrameTransition,
    headerSpace: Dp,
    modifier: Modifier,
    settled: () -> Boolean,
    exitCursorAlpha: () -> Float,
) {
    val outer = LocalNavHold.current
    val ready by rememberUpdatedState(settled)
    val hold = remember(menu, outer) { derivedStateOf { outer?.value == true || !menu.open || !ready() } }
    HoldProfileBackdrop()
    NavLayer(
        onBack = menu::back,
        active = menu.open,
        modifier = modifier,
        exitCursorAlpha = exitCursorAlpha,
    ) {
        CompositionLocalProvider(LocalNavHold provides hold) {
            NavShortcut(NavKey.Start) { menu.back() }
            ProfileMenuFaces(menu, frames, rememberScrollState(), headerSpace)
        }
    }
}

@Composable
private fun ProfileMenuFaces(
    menu: ProfileMenu,
    frames: FrameTransition,
    scroll: ScrollState,
    headerSpace: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val layer = LocalNavLayer.current
    val picking = menu.face == ProfileFace.Frames
    val rail = headerSpace > 0.dp
    val ready = menu.open && if (picking) frames.progress >= PopupMotion.RING_AT else frames.profileAlpha == 1f
    val density = LocalDensity.current
    var footerHeight by remember { mutableStateOf(22.dp) }
    LaunchedEffect(ready, picking, layer) {
        if (ready && layer != null && layer === Nav.topLayer) Nav.landOnPage()
    }
    BackHandler(enabled = menu.open && layer != null && layer === Nav.topLayer, onBack = menu::back)
    NavBack(enabled = menu.open && picking, onBack = menu::back)
    Box(modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        if (!picking || frames.profileAlpha > 0f) {
            Box(
                Modifier.width(frames.header.width).fillMaxHeight()
                    .padding(top = headerSpace + if (rail) 4.dp else 0.dp, bottom = footerHeight + if (rail) 17.dp else 12.dp)
                    .graphicsLayer {
                        alpha = frames.profileAlpha
                        translationY = 12.dp.toPx() * (1f - alpha)
                    },
            ) {
                MainFace(menu, ready && !picking, rail, scroll, frames)
            }
        }
        val showPicker = picking || frames.progress > 0f
        if (showPicker || menu.open && LocalNavHold.current?.value != true) {
            Box(Modifier.unplacedUnless { showPicker }.wrapContentWidth(Alignment.Start, unbounded = true)
                .width(frames.pickerWidth).fillMaxHeight()) {
                FramesFace(menu, ready && picking, frames, footerHeight)
            }
        }
        ProfileFooter(
            frames, rail,
            Modifier.align(Alignment.BottomStart).onSizeChanged { footerHeight = with(density) { it.height.toDp() } },
        )
    }
}

@Composable
private fun ProfileFooter(frames: FrameTransition, rail: Boolean, modifier: Modifier) {
    val online by eu.emufii.app.settings.EmufiiOnline.enabled.collectAsStateWithLifecycle()
    val start = if (frames.wide) frames.width - PLATE_WIDTH else 0.dp
    val bottom = if (rail) 10.dp else 10.dp * frames.travel
    val back = if (rail || frames.progress >= 0.5f) R.string.fp_hint_back else R.string.panel_hint_close
    Row(
        Modifier.padding(start = start, bottom = bottom).then(modifier)
            .fillMaxWidth().padding(horizontal = RAIL_PLATE_INSET),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PopupHint("A", stringResource(R.string.panel_hint_choose))
        Spacer(Modifier.width(8.dp))
        if (online && frames.profileAlpha > 0f) {
            Box(Modifier.layout { measurable, constraints ->
                val hint = measurable.measure(constraints)
                val width = (hint.width * frames.profileAlpha).toInt()
                layout(width, hint.height) {
                    hint.placeRelativeWithLayer((width - hint.width) / 2, 0) {
                        alpha = frames.profileAlpha
                        scaleX = frames.profileAlpha
                        scaleY = frames.profileAlpha
                    }
                }
            }.padding(horizontal = 8.dp)) {
                PopupHint("◀ ▶", stringResource(R.string.profile_popup_status))
            }
        }
        Spacer(Modifier.width(8.dp))
        PopupHint("B", stringResource(back))
    }
}

@Composable
private fun SparkCheck(menu: ProfileMenu, live: Boolean, checkAfter: Long) {
    val context = LocalContext.current
    val sync = remember(context) { ProfileSync.get(context) }
    val profile by menu.store.profile.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pending by remember(profile.id) { mutableStateOf(false) }
    var feedback by remember(profile.id) { mutableStateOf<Int?>(null) }
    var remaining by remember(checkAfter) { mutableStateOf(sparkWaitSeconds(checkAfter)) }
    LaunchedEffect(checkAfter) {
        while (remaining > 0) {
            delay(1000)
            remaining = sparkWaitSeconds(checkAfter)
        }
        feedback = null
    }
    val ready = !pending && remaining == 0
    val hint = when {
        pending -> R.string.spark_check_pending
        feedback != null -> feedback
        remaining > 0 -> R.string.spark_check_wait
        else -> R.string.spark_check_hint
    }
    CardLine(
        stringResource(R.string.spark_check), glyph(SettingGlyph.Refresh), {
            if (live && !pending && sparkWaitSeconds(checkAfter) == 0) {
                pending = true
                scope.launch {
                    try {
                        feedback = sync.checkSpark(menu.client, profile).fold(
                            onSuccess = { if (it.spark) R.string.spark_check_active else R.string.spark_check_inactive },
                            onFailure = {
                                when {
                                    it is CoordinatorError.NotFound -> R.string.spark_check_unsupported
                                    it is CoordinatorError.Http && it.status == 429 -> R.string.spark_check_wait
                                    else -> R.string.spark_check_failed
                                }
                            },
                        )
                    } finally {
                        pending = false
                    }
                }
            }
        }, enabled = live && ready, blocked = !ready,
        sub = hint?.let { stringResource(it) }, maxSubLines = 2,
        value = if (remaining > 0) "%d:%02d".format(remaining / 60, remaining % 60) else "",
    )
}

internal fun sparkWaitSeconds(checkAfter: Long, now: Long = System.currentTimeMillis()): Int =
    ((checkAfter - now).coerceIn(0L, 3_600_000L) + 999L).div(1000L).toInt()

@Composable
private fun MainFace(
    menu: ProfileMenu,
    live: Boolean,
    rail: Boolean,
    scroll: ScrollState,
    transition: FrameTransition,
) {
    val profileStore = menu.store
    val pictures = menu.pictures
    val context = LocalContext.current
    val server by remember { ProfileSync.get(context) }.server.collectAsStateWithLifecycle()
    val frames = remember { ProfileFrames.catalogue(context) }
    val language = LocalConfiguration.current.locales[0].language
    val banner = profileStore.profile.collectAsStateWithLifecycle().value.bannerFile
    val heavyBanner = remember(banner?.path, banner?.lastModified()) { ProfileSync.tooHeavyForOthers(banner) } && !server.refusesGifs
    val online by eu.emufii.app.settings.EmufiiOnline.enabled.collectAsStateWithLifecycle()
    // Offline the server's picture of the player is stale: no status, code, Spark+ or frame from it.
    val known = (server as? ServerProfile.Known)?.me
    val me = known?.takeIf { online }
    Column(Modifier.fillMaxSize().fadingScroll(scroll), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!rail) Box(Modifier.graphicsLayer { alpha = transition.headerAlpha }) {
            Head(profileStore, server, transition.header, online)
        }
        Column(Modifier.padding(horizontal = RAIL_PLATE_INSET), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (online) DeviceStatus(live)
            if (online) StatusLine(live, preferred = rail && !menu.returnToFrame)
            else CardLine(stringResource(R.string.online_profile_off), glyph(SettingGlyph.Online), {
                eu.emufii.app.ui.screens.settings.SettingsDeepLink.openOnline()
                menu.settings()
            }, live, value = "")
            when {
                me?.spark == true -> CardLine(stringResource(R.string.spark_active), sparkGlyph, { openKofi(context) }, live, plain = true, sub = stringResource(R.string.spark_active_sub), maxSubLines = 2)
                me?.relink == true -> CardLine(stringResource(R.string.spark_relink), sparkGlyph, menu::relink, live, sub = stringResource(R.string.spark_relink_sub), value = "", maxSubLines = 2)
                known?.spark != true -> CardLine(stringResource(R.string.spark_inactive), sparkGlyph, { openKofi(context) }, live, sub = stringResource(R.string.spark_inactive_sub), value = "", maxSubLines = 2)
            }
            if (me?.account == true && !me.relink) SparkCheck(menu, live, me.checkAfter)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.weight(1f)) {
                    CardLine(stringResource(R.string.profile_popup_photo), glyph(SettingGlyph.Photo), pictures::pickPhoto, live, preferred = (!rail || !online) && !menu.returnToFrame)
                }
                Box(Modifier.weight(1f)) {
                    CardLine(stringResource(R.string.profile_popup_banner), glyph(SettingGlyph.Image), pictures::pickBanner, live)
                }
            }
            if (heavyBanner) Text(stringResource(R.string.banner_gif_heavy), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.End).padding(horizontal = 6.dp))
            if (me != null && frames.isNotEmpty()) {
                val current = frames.firstOrNull { it.id == me.frame }
                CardLine(
                    stringResource(R.string.profile_popup_frame),
                    frameGlyph,
                    { menu.frames(current) },
                    live,
                    preferred = menu.returnToFrame,
                    value = when {
                        !me.spark -> stringResource(R.string.spark_badge)
                        current != null -> current.name(language)
                        else -> stringResource(R.string.profile_popup_no_frame)
                    },
                )
            }
            CardLine(stringResource(R.string.profile_popup_settings), glyph(SettingGlyph.User), {
                eu.emufii.app.ui.screens.settings.SettingsDeepLink.openProfile()
                menu.settings()
            }, live, plain = true, value = "")
            val error = menu.error
            if (error != null) Text(error, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
}

@Composable
private fun DeviceStatus(live: Boolean) {
    val device by eu.emufii.app.profile.DeviceSession.state.collectAsStateWithLifecycle()
    if (device.active) return
    CardLine(stringResource(R.string.device_use_here), glyph(SettingGlyph.User),
        { eu.emufii.app.profile.DeviceSession.activate() }, live,
        sub = device.deviceName?.takeIf { device.reachable && it.isNotBlank() }?.let { stringResource(R.string.device_active_elsewhere, it) }
            ?: stringResource(R.string.device_offline_here), value = "", maxSubLines = 2)
}

/** Left and Right turn it, A too; the heartbeat sends it at once. */
@Composable
private fun StatusLine(live: Boolean, preferred: Boolean) {
    val context = LocalContext.current
    val status = eu.emufii.app.ui.components.ownStatus()
    val labels = listOf(
        stringResource(R.string.status_online),
        stringResource(R.string.status_away),
        stringResource(R.string.status_invisible),
    )
    val ink = eu.emufii.app.ui.components.statusInk(status)
    val turn: (Int) -> Unit = { step ->
        val all = eu.emufii.app.profile.OnlineStatus.entries
        eu.emufii.app.profile.StatusChoice.set(context, all[(status.ordinal + step).mod(all.size)])
    }
    CardLine(
        stringResource(R.string.profile_popup_status),
        { _ -> drawStatus(ink, status.shape) },
        { turn(1) },
        live,
        preferred = preferred,
        maxSubLines = 2,
        sub = stringResource(
            when (status) {
                eu.emufii.app.profile.OnlineStatus.ONLINE -> R.string.status_online_sub
                eu.emufii.app.profile.OnlineStatus.AWAY -> R.string.status_away_sub
                eu.emufii.app.profile.OnlineStatus.INVISIBLE -> R.string.status_invisible_sub
            }
        ),
        cycle = eu.emufii.app.ui.screens.library.CardCycle(labels[status.ordinal], status.ordinal, labels.size, labels) { turn(it) },
    )
}

/** The banner across the card, the framed picture, name and code over it; the plain plate tinted with the avatar's tones when there is none. */
@Composable
private fun Head(profileStore: ProfileStore, server: ServerProfile, header: ProfileHeader, online: Boolean) {
    val profile by profileStore.profile.collectAsStateWithLifecycle()
    val me = (server as? ServerProfile.Known)?.me?.takeIf { online }
    val animate = !server.refusesGifs
    val bannerBase = avatarTones(profile.name).first.copy(alpha = 0.18f).compositeOver(labelInk())
    Box(Modifier.fillMaxWidth().padding(bottom = 3.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(header.height)
                .clip(RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
                .background(bannerBase)
        ) {
            header.banner?.invoke(Modifier.matchParentSize(), header.width)
            Row(
                Modifier.align(Alignment.CenterStart).padding(start = AVATAR_START, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box {
                    FramedAvatar(profile.name, profile.avatarFile, AVATAR, me?.frame, animate = animate)
                    if (online) Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(19.dp)
                            .clip(RoundedCornerShape(50))
                            .background(labelInk())
                            .padding(3.dp)
                    ) { eu.emufii.app.ui.components.StatusMark(eu.emufii.app.ui.components.ownStatus(), Modifier.matchParentSize()) }
                }
                ProfileIdentity(profile.name, profile.friendCode.takeIf { online })
            }
            if (me?.spark == true) SparkBadge(Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
    }
}

/** Over the banner, which shows through it. */
private const val NAME_FACE = 0.66f

@Composable
internal fun ProfileIdentity(
    name: String,
    detail: String?,
    modifier: Modifier = Modifier,
    detailAlpha: () -> Float = { 1f },
) {
    val shape = RoundedCornerShape(10.dp)
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .background(labelInk().copy(alpha = NAME_FACE), shape)
            .border(1.dp, colors.onSurface.copy(alpha = 0.12f), shape)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            name, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Black,
            color = colors.onSurface, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
        if (detail != null) Text(
            detail, Modifier.graphicsLayer { alpha = detailAlpha() },
            fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
            color = colors.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SparkBadge(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    val title = stringResource(R.string.spark_title)
    val plus = remember { SpanStyle(brush = Brush.verticalGradient(listOf(Color(0xFFFFB64F), Color(0xFFEB796F)))) }
    Row(
        modifier.shadow(2.dp, shape).background(Color(0xFFF9F7FC), shape)
            .border(0.75.dp, Color(0xFF352C43).copy(alpha = 0.24f), shape)
            .padding(start = 3.dp, end = 7.dp, top = 2.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.ic_spark_membership), contentDescription = null, modifier = Modifier.size(21.dp))
        Text(
            remember(title, plus) { buildAnnotatedString {
                append(title.removeSuffix("+"))
                if (title.endsWith("+")) withStyle(plus) { append('+') }
            } },
            fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Black,
            letterSpacing = (-0.3).sp, color = Color(0xFF211B2C), maxLines = 1, softWrap = false,
        )
    }
}

@Composable
private fun FramesFace(menu: ProfileMenu, live: Boolean, frames: FrameTransition, footerHeight: Dp) {
    val context = LocalContext.current
    val sync = remember { ProfileSync.get(context) }
    val server by sync.server.collectAsStateWithLifecycle()
    val profile by menu.store.profile.collectAsStateWithLifecycle()
    val me = (server as? ServerProfile.Known)?.me
    val preparing = menu.face == ProfileFace.Main && frames.progress == 0f
    if (preparing && me == null) return
    val spark = me?.spark == true
    val choices = remember { ProfileFrames.catalogue(context) }
    val current = choices.firstOrNull { it.id == me?.frame }
    val scope = rememberCoroutineScope()
    var failed by remember(menu.face) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    // A local function reference compares equal even when it still captures live = false from precomposition.
    val choose: (FrameEntry?) -> Unit = choose@{ entry ->
        if (!live || saving || me == null) return@choose
        menu.previewFrame = entry
        failed = false
        if (!spark && entry != null) {
            menu.pictures.explain(SparkReason.FRAME)
        } else if (entry?.id != me.frame) {
            saving = true
            scope.launch {
                sync.setFrame(menu.client, profile, entry?.id).onFailure { error ->
                    if ((error as? CoordinatorError.Http)?.status == 403) menu.pictures.explain(SparkReason.FRAME)
                    else failed = true
                }
                saving = false
            }
        }
    }

    FramePicker(
        profile, choices, current, if (preparing) current else menu.previewFrame, spark, live, saving, failed, frames, footerHeight,
        onPreview = { menu.previewFrame = it },
        onChoose = choose,
    )
}

@Composable
private fun FramePicker(
    profile: Profile,
    choices: List<FrameEntry>,
    current: FrameEntry?,
    preview: FrameEntry?,
    spark: Boolean,
    live: Boolean,
    saving: Boolean,
    failed: Boolean,
    frames: FrameTransition,
    footerHeight: Dp,
    onPreview: (FrameEntry?) -> Unit,
    onChoose: (FrameEntry?) -> Unit,
) {
    val context = LocalContext.current
    val language = LocalConfiguration.current.locales[0].language
    val noFrame = stringResource(R.string.profile_popup_no_frame)
    val colors = MaterialTheme.colorScheme

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = frames.wide
        val stageWidth = if (wide) maxWidth - PLATE_WIDTH else 0.dp
        val stageHeight = if (wide) 0.dp else (maxHeight - FRAME_GRID_HEIGHT).coerceIn(80.dp, 160.dp)
        FrameStage(
            profile, preview, preview?.name(language) ?: noFrame, current, saving, spark, wide, frames,
            if (wide) Modifier.width(stageWidth).fillMaxHeight() else Modifier.fillMaxWidth().height(stageHeight),
        )
        Column(
            Modifier.fillMaxSize().padding(start = stageWidth, top = stageHeight, bottom = footerHeight + FRAME_GAP)
                .graphicsLayer {
                    alpha = frames.controlsAlpha
                    if (wide) {
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        val fit = (frames.width - stageWidth) / PLATE_WIDTH
                        scaleX = fit
                        scaleY = fit
                    } else translationY = 18.dp.toPx() * (1f - alpha)
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(FRAME_GAP),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.profile_popup_frames_title),
                    modifier = Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Black,
                    color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                NoFrameChoice(
                    noFrame, current == null, live,
                    onPreview = { onPreview(null) }, onChoose = { onChoose(null) },
                )
            }
            if (failed) Text(
                stringResource(R.string.profile_popup_frame_failed),
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val columns = when {
                    maxWidth >= 272.dp -> 4
                    maxWidth >= 200.dp -> 3
                    else -> 2
                }
                val rows = remember(choices, columns) { choices.chunked(columns) }
                val width = (maxWidth - FRAME_GAP * (columns - 1)) / columns
                val gaps = FRAME_GAP * (rows.size - 1) + RING_ROOM * 2
                val height = (maxHeight - gaps) / rows.size.coerceAtLeast(1)
                val cell = minOf(width, height).coerceAtLeast(TouchTarget)
                Column(
                    Modifier.fillMaxSize().fadingScroll(),
                    verticalArrangement = Arrangement.spacedBy(FRAME_GAP, Alignment.CenterVertically),
                ) {
                    rows.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FRAME_GAP)) {
                            row.forEach { entry ->
                                FrameTile(
                                    entry, entry.name(language), cell, current == entry, !spark, live,
                                    modifier = Modifier.weight(1f).onFocusChanged {
                                        if (it.hasFocus && live) onPreview(entry)
                                    },
                                ) { onChoose(entry) }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (!spark) CardLine(
                        stringResource(R.string.spark_inactive), sparkGlyph, { openKofi(context) }, live,
                        sub = stringResource(R.string.spark_inactive_sub), value = "",
                    )
                }
            }
        }
    }
}

/** On glass the banner goes out into it, where an opaque plate washes it in its own ink. */
private fun Modifier.melting(wide: Boolean, by: Float): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val left = listOf(0.12f, 0.48f, 1f).map { Color.Black.copy(alpha = 1f - it * by) }
    drawRect(if (wide) Brush.verticalGradient(left) else Brush.horizontalGradient(left), blendMode = BlendMode.DstIn)
}

@Composable
private fun FrameStage(
    profile: Profile,
    frame: FrameEntry?,
    name: String,
    current: FrameEntry?,
    saving: Boolean,
    spark: Boolean,
    wide: Boolean,
    frames: FrameTransition,
    modifier: Modifier,
) {
    val equipped = frame == current
    val header = frames.header
    val travel = frames.travel
    val tint = avatarTones(profile.name).first
    val glass = LocalOnGlass.current && frost() != null
    val surface = wellInk()
    BoxWithConstraints(modifier.graphicsLayer {
        alpha = frames.stageAlpha
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }) {
        val art = if (wide) DpSize(maxWidth, maxHeight * FRAME_ART_HEIGHT) else DpSize(maxWidth * 0.6f, maxHeight)
        val crop = lerp(header.width, art.width, frames.crop)
        val wash = listOf(tint.copy(alpha = 0.12f), surface.copy(alpha = 0.48f), surface)
        Spacer(Modifier.matchParentSize().background(surface.copy(alpha = surface.alpha * travel)))
        Box(
            Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                .offset(y = header.top * (1f - travel))
                .requiredSize(crop, lerp(header.height, art.height, travel))
                .then(if (glass) Modifier.melting(wide, frames.crop) else Modifier)
                .background(tint.copy(alpha = 0.22f * travel)),
        ) {
            header.banner?.invoke(Modifier.matchParentSize(), crop)
            if (!glass) Spacer(Modifier.matchParentSize().graphicsLayer { alpha = frames.crop }
                .background(if (wide) Brush.verticalGradient(wash) else Brush.horizontalGradient(wash)))
        }
        val side = if (wide) minOf(maxWidth - 32.dp, maxHeight - 124.dp).coerceAtLeast(60.dp)
            else minOf(maxHeight - 16.dp, maxWidth * 0.4f)
        val photo = side * minOf(FRAME_ROOM, frame?.avatarFraction ?: FRAME_ROOM)
        val showBadge = wide && maxHeight >= 340.dp
        Layout(modifier = Modifier.fillMaxSize(), content = {
            Box(Modifier.size(photo).shadow(8.dp * travel, CircleShape, clip = false)) {
                FramedAvatar(profile.name, profile.avatarFile, photo, if (equipped) frame?.id else null)
                if (!equipped) {
                    if (current != null && frames.previewAlpha < 1f) {
                        Spacer(Modifier.matchParentSize().graphicsLayer {
                            alpha = 1f - frames.previewAlpha
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }.avatarFrame(current.id, photo))
                    }
                    if (frame != null) {
                        Spacer(Modifier.matchParentSize().graphicsLayer {
                            alpha = frames.previewAlpha
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }.avatarFrame(frame.id, photo))
                    }
                }
            }
            FrameCaption(name, equipped, saving, spark, wide)
            if (spark && (showBadge || frames.controlsAlpha < 1f)) SparkBadge()
        }) { children, constraints ->
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val margin = 12.dp.roundToPx()
            val gap = if (wide) 20.dp.roundToPx() else 16.dp.roundToPx()
            val free = constraints.copy(minWidth = 0, minHeight = 0)
            val avatar = children[0].measure(free)
            val text = children[1].measure(free.copy(
                maxWidth = (w - margin * 2 - if (wide) 0 else side.roundToPx() + gap).coerceAtLeast(0),
                maxHeight = if (wide) (h - side.roundToPx() - gap).coerceAtLeast(0) else h,
            ))
            val badge = children.getOrNull(2)?.measure(free)
            val x = if (wide) w / 2 else margin + side.roundToPx() / 2
            val y = if (wide) (h - text.height - gap) / 2 else h / 2
            layout(w, h) {
                val cx = lerp(header.centerX, x.toDp(), travel)
                val cy = lerp(header.top + header.centerY, y.toDp(), travel)
                avatar.placeRelativeWithLayer(cx.roundToPx() - avatar.width / 2, cy.roundToPx() - avatar.height / 2) {
                    val scale = lerp(header.portrait, photo, travel) / photo
                    scaleX = scale
                    scaleY = scale
                }
                val tx = if (wide) (w - text.width) / 2 else margin + side.roundToPx() + gap
                val ty = if (wide) y + side.roundToPx() / 2 + gap else (h - text.height) / 2
                text.placeRelativeWithLayer(tx, ty) {
                    alpha = frames.controlsAlpha
                    translationY = 10.dp.toPx() * (1f - alpha)
                }
                if (badge != null) {
                    val start = header.width - 8.dp - badge.width.toDp()
                    badge.placeRelativeWithLayer(
                        lerp(start, 12.dp, travel).roundToPx(),
                        lerp(header.top + 8.dp, 12.dp, travel).roundToPx(),
                    ) { alpha = if (showBadge) 1f else 1f - frames.controlsAlpha }
                }
            }
        }
    }
}

@Composable
private fun FrameCaption(name: String, equipped: Boolean, saving: Boolean, spark: Boolean, wide: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = if (wide) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            name, fontSize = 21.sp, lineHeight = 24.sp, fontWeight = FontWeight.Black,
            color = colors.onSurface, textAlign = if (wide) TextAlign.Center else TextAlign.Start,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val status = when {
                saving -> R.string.profile_frame_saving
                equipped -> R.string.profile_frame_equipped
                !spark -> R.string.spark_title
                else -> R.string.profile_frame_preview
            }
            val ink = if (equipped) accentUi() else colors.onSurfaceVariant
            when {
                saving -> TrailerSpinner(accentUi(), size = 16.dp, stroke = 2.dp)
                equipped -> DrawnCheck(true, ink, onAccentUi(), size = 16.dp, sound = false)
                !spark -> Canvas(Modifier.size(16.dp)) { lock(this, ink) }
                else -> Canvas(Modifier.size(16.dp)) { glyph(SettingGlyph.Eye)(this, ink) }
            }
            Text(
                stringResource(status), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NoFrameChoice(name: String, selected: Boolean, live: Boolean, onPreview: () -> Unit, onChoose: () -> Unit) {
    val ink = if (selected) accentUi() else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.onFocusChanged { if (live && it.hasFocus) onPreview() }
            .semantics { this.selected = selected }
            .skyTap(RoundedCornerShape(14.dp), enabled = live, role = Role.RadioButton, preferred = selected,
                ringWidth = 3.dp, ringMax = 6.dp, onClick = onChoose)
            .background(ink.copy(alpha = if (selected) 0.12f else 0.06f))
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) DrawnCheck(true, ink, onAccentUi(), size = 16.dp, sound = false)
        else Canvas(Modifier.size(16.dp)) {
            drawCircle(ink, radius = size.width * 0.43f, style = Stroke(1.6.dp.toPx()))
            drawLine(ink, Offset(size.width * 0.2f, size.height * 0.8f), Offset(size.width * 0.8f, size.height * 0.2f), 1.6.dp.toPx())
        }
        Text(name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FrameTile(
    frame: FrameEntry,
    name: String,
    cell: Dp,
    selected: Boolean,
    locked: Boolean,
    live: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val accent = accentUi()
    val colors = MaterialTheme.colorScheme
    val lockLabel = stringResource(R.string.spark_title)
    val fill = if (selected) accent.copy(alpha = 0.16f).compositeOver(wellInk()) else wellInk()
    Box(
        modifier.height(cell)
            .semantics {
                contentDescription = name
                this.selected = selected
                if (locked) stateDescription = lockLabel
            }
            .skyTap(RoundedCornerShape(16.dp), enabled = live, role = Role.RadioButton, preferred = selected,
                ringWidth = 3.dp, ringMax = 6.dp, onClick = onClick)
            .background(fill),
        contentAlignment = Alignment.Center,
    ) {
        val opening = (cell - 8.dp) * frame.avatarFraction
        Spacer(Modifier.size(opening).avatarFrame(frame.id, opening).background(colors.onSurface.copy(alpha = 0.08f), CircleShape))
        val badge = Modifier.align(Alignment.BottomEnd).padding(2.dp)
        if (selected) DrawnCheck(true, accent, onAccentUi(), badge, size = 18.dp, sound = false)
        else if (locked) Box(
            badge.size(18.dp).background(colors.surface, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Canvas(Modifier.size(12.dp)) { lock(this, colors.onSurfaceVariant) } }
    }
}

private fun glyph(g: SettingGlyph): DrawScope.(Color) -> Unit = { c ->
    val unit = size.minDimension / 24f
    scale(unit, unit, pivot = Offset.Zero) {
        if (g.filled) drawPath(g.path, color = c)
        else drawPath(g.path, color = c, style = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private val sparkGlyph: DrawScope.(Color) -> Unit = glyph(SettingGlyph.Heart)

private val frameGlyph: DrawScope.(Color) -> Unit = { c ->
    val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
    drawCircle(c, radius = size.minDimension * 0.46f, style = stroke)
    drawCircle(c, radius = size.minDimension * 0.27f, style = stroke)
}

private val lock: DrawScope.(Color) -> Unit = { c ->
    val w = size.width
    val h = size.height
    val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
    drawArc(c, 180f, 180f, false, topLeft = Offset(w * 0.25f, h * 0.08f), size = androidx.compose.ui.geometry.Size(w * 0.5f, h * 0.6f), style = stroke)
    drawRoundRect(c, topLeft = Offset(w * 0.14f, h * 0.42f), size = androidx.compose.ui.geometry.Size(w * 0.72f, h * 0.52f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
}

private const val WARM_MS = 600L
private const val GHOST_FRAMES = 3
private val BANNER_HEIGHT = 120.dp
private val AVATAR = 60.dp
private val AVATAR_START = 18.dp
internal val FRAME_PICKER_WIDTH = 584.dp
private val FRAME_GAP = 8.dp
private val FRAME_GRID_HEIGHT = 284.dp
private const val FRAME_ROOM = 0.75f
