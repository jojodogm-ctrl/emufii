package eu.emufii.app.ui.screens.finder

import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.PageArt
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.theme.themeColor

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import eu.emufii.app.R
import eu.emufii.app.meet.meetTime
import eu.emufii.app.notify.Closure
import eu.emufii.app.notify.TeamBulletin
import eu.emufii.app.ui.notify.closureMessage
import eu.emufii.app.ui.notify.closureSpan
import eu.emufii.app.artwork.COVER_REQUEST_PX
import eu.emufii.app.artwork.CoverTone
import eu.emufii.app.artwork.GameArt
import eu.emufii.app.artwork.rememberHeroArt
import eu.emufii.app.artwork.rememberTileArt
import eu.emufii.app.profile.playerDisplayName
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.components.FlagBadge
import eu.emufii.app.ui.components.LensMark
import eu.emufii.app.ui.components.SignalBars
import eu.emufii.app.ui.components.latencyColor
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.APP_CARD_WIDTH
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.GameCardSheet
import eu.emufii.app.ui.screens.library.KeyFace
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.screens.library.WindowBleed
import eu.emufii.app.ui.screens.session.LetterArt
import eu.emufii.app.ui.screens.session.Tnum
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph
import eu.emufii.app.ui.sky.HomePictureFace
import eu.emufii.app.ui.sky.HomePictureVeil
import eu.emufii.app.ui.sky.LocalShellPadding
import eu.emufii.app.ui.sky.LocalSky
import eu.emufii.app.ui.sky.STATUS_BOX_EDGE
import eu.emufii.app.ui.sky.STATUS_BOX_HEIGHT
import eu.emufii.app.ui.sky.STATUS_BOX_WIDTH
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.dissolve
import eu.emufii.app.ui.sky.homePicture
import eu.emufii.app.ui.sky.rememberSoftPicture
import eu.emufii.app.ui.sky.friends.Glyphs
import eu.emufii.app.ui.sky.friends.touchOnly
import eu.emufii.app.ui.sky.ink
import eu.emufii.app.ui.sky.labelInk
import eu.emufii.app.ui.sky.labelPlate
import eu.emufii.app.ui.sky.railMargin
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.Day
import eu.emufii.app.ui.theme.ErrorDark
import eu.emufii.app.ui.theme.ErrorLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.WarnDark
import eu.emufii.app.ui.theme.WarnType
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.dashedSlot
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.ui.theme.ThemeBlock
import eu.emufii.app.ui.theme.themeBlock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sign

/** The top screen (dual) or the whole page (single screen, under the counter's plate). */
@Composable
internal fun TicketsPage(state: FinderState, dual: Boolean, modifier: Modifier = Modifier) {
    val sky = LocalSky.current
    // The page draws its own room under the art: the sky beneath would be full-screen passes for nothing.
    // Only once the page has risen in: covered at once, the library fading out over it lost its own sky in one frame.
    // Held for the whole page, as the library leaving uncovers it on its way out.
    LaunchedEffect(sky) {
        if (sky == null) return@LaunchedEffect
        delay(COVER_AFTER_MS)
        snapshotFlow { sky.covered }.collect { if (!it) sky.covered = true }
    }
    DisposableEffect(sky) { onDispose { sky?.covered = false } }
    val room = state.ticket
    val offline = if (state.planned) state.scheduleOffline else state.offline
    val hero = room?.let { key(it.id) { heroOf(it) } }
    val cover = room?.let { key(it.id) { coverOf(it).first } }
    Box(modifier.fillMaxSize()) {
        // The theme's picture for this page lies on the room while no game's art is shown over it.
        val picture = eu.emufii.app.ui.theme.themeSurfacePaint(eu.emufii.app.ui.theme.SurfaceNames.PAGE_SESSIONS)
        val soft = homePicture(eu.emufii.app.ui.theme.SurfaceNames.PAGE_SESSIONS, rememberSoftPicture(hero))
        val art = rememberLayerBackdrop()
        PageArt(art)
        WindowBleed {
            Box(Modifier.fillMaxSize().layerBackdrop(art)) {
                if (soft != null) Crossfade(soft, animationSpec = tween(BACKDROP_MS), label = "tickets-picture") { HomePictureFace(it, tint = if (offline) GREY else null) }
                else {
                    Backdrop(hero, offline)
                    if (picture != null && hero == null) Spacer(Modifier.fillMaxSize().drawBehind { picture.draw(this) })
                }
            }
            if (soft != null) HomePictureVeil()
        }
        // The rail's footprint ends in its own gap; without a rail the page keeps the notch's gap to the edge.
        val edge = if (eu.emufii.app.ui.sky.LocalSkyLayout.current.hasRail) 0.dp else STATUS_BOX_EDGE
        // Upright, the folded counter and the status box do not fit side by side: the counter stands above it.
        val raise = if (eu.emufii.app.ui.sky.LocalSkyLayout.current.isCompact) STATUS_BOX_HEIGHT else 0.dp
        BoxWithConstraints(Modifier.fillMaxSize().padding(LocalShellPadding.current).padding(start = edge)) {
            // The ticket takes the band between the title row and the bottom row, clear of both with the cursor's bar
            // under it; a screen too short for it gets the whole row drawn smaller, never moved off its centre.
            val titleTop = titleTop()
            val head = titleTop + PILL_H + if (state.meets && raise > 0.dp) 24.dp else 0.dp
            val foot = if (dual) HINTS_H + HINTS_EDGE else TEASER_H + STATUS_EDGE + raise
            val side = if (dual) 144.dp else STATUS_BOX_WIDTH + 20.dp
            val bottom = if (maxWidth >= TICKET_W + side * 2) 0.dp else foot + 4.dp
            val space = if (state.meets) maxOf(foot, bottom + UPCOMING_H + PEEK_MIN) else foot
            val band = maxHeight - head - space - RING_CLEAR - BAR_CLEAR
            val scale = (band / TICKET_H).coerceIn(if (state.meets) MEET_MIN_SCALE else MIN_SCALE, 1f)
            val top = head + RING_CLEAR + (band - TICKET_H * scale).coerceAtLeast(0.dp) / 2
            val tone = when {
                offline -> OFFLINE_GLOW
                room == null -> NEUTRAL_GLOW
                else -> CoverTone.of(cover) ?: NEUTRAL_GLOW
            }
            // By day the same light reads as a grey stain on the floor: the counter's slot light is dimmed the same way.
            val day = if (LocalEmufiiDarkTheme.current) 1f else 0.6f
            Glow(tone, centreY = top + TICKET_H * scale / 2, alpha = (if (room == null) 0.5f else 1f) * day)
            if (state.meets) RoomPages(state, top, bottom, scale) else ScaledRow(state, false, scale, top)
            // Beside a rail the status box holds the top corner: the title's keys take the bottom one.
            val keysBelow = !dual && eu.emufii.app.ui.sky.LocalSkyLayout.current.hasRail
            TitleRow(
                state,
                keys = !keysBelow,
                Modifier
                    .padding(end = if (keysBelow) STATUS_BOX_WIDTH else TITLE_END, top = titleTop)
                    .fillMaxWidth()
            )
            // One screen: the folded counter starts under the title and stands level with the keys on the right.
            Hints(
                state,
                dual,
                refresh = !keysBelow,
                if (dual) Modifier.align(Alignment.BottomCenter).padding(bottom = HINTS_EDGE)
                else Modifier.align(Alignment.BottomStart).padding(bottom = STATUS_EDGE + raise)
            )
            if (keysBelow) Row(
                Modifier.align(Alignment.BottomEnd).padding(end = TITLE_END, bottom = STATUS_EDGE).height(TEASER_H),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RoomKeys(state, compact = state.meets && state.query.isBlank())
            }
        }
    }
}

@Composable
private fun ScaledRow(state: FinderState, planned: Boolean, scale: Float, top: Dp, scrolled: () -> Float = { 0f }) {
    val density = LocalDensity.current
    Box(Modifier.padding(top = top - BAND_PAD * scale).themeBlock("sessions.tickets")) {
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
            TicketRow(state, planned, scrolled)
        }
    }
}

@Composable
private fun RoomPages(state: FinderState, top: Dp, bottom: Dp, scale: Float) {
    val pager = rememberPagerState { 2 }
    val scope = rememberCoroutineScope()
    val moving = rememberAnimationsEnabled()
    val scrolled = remember(pager) { { pager.currentPage + pager.currentPageOffsetFraction } }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { state.planned = it == 1 }
    }
    DisposableEffect(state) { onDispose { state.planned = false } }
    state.onSection = { planned ->
        val page = if (planned) 1 else 0
        if (!state.counterOpen && pager.targetPage != page) scope.launch {
            Sfx.tick()
            if (moving) pager.animateScrollToPage(page, animationSpec = tween(SLIDE_MS))
            else pager.scrollToPage(page)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = top - UPCOMING_H, bottom = bottom)) {
        // The trailing inset lets the real second row show through and still snap to the first row's centre.
        val inset = (maxHeight - UPCOMING_H - TICKET_H * scale - BAR_CLEAR).coerceAtLeast(0.dp)
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().clipToBounds(),
            contentPadding = PaddingValues(bottom = inset),
            userScrollEnabled = !state.counterOpen,
            flingBehavior = PagerDefaults.flingBehavior(pager, snapPositionalThreshold = 0.12f),
        ) { page ->
            val planned = page == 1
            val preview = planned != state.planned
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                if (planned) {
                    UpcomingLabel(scrolled, Modifier.graphicsLayer {
                        alpha = (pager.getOffsetDistanceInPages(1) * 2f).coerceIn(0f, 1f)
                    })
                }
                Box(if (preview) Modifier.clearAndSetSemantics {} else Modifier) {
                    ScaledRow(state, planned, scale, UPCOMING_H, scrolled)
                }
                if (preview && !state.counterOpen) {
                    val label = stringResource(if (planned) R.string.meet_upcoming_heading else R.string.shell_tab_sessions)
                    Box(Modifier.matchParentSize().semantics { contentDescription = label }
                        .then(touchOnly { state.onSection(planned) }))
                }
            }
        }
    }
}

@Composable
private fun UpcomingLabel(scrolled: () -> Float, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier.padding(vertical = 2.dp).height(UPCOMING_H - 4.dp).labelPlate(PillShape, moved = scrolled).padding(horizontal = TITLE_PAD),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Chevron(ink)
        Text("Emufii Meet · " + stringResource(R.string.meet_upcoming_heading), color = ink, fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Chevron(ink)
    }
}

@Composable
private fun Chevron(ink: Color, up: Boolean = false) {
    Canvas(Modifier.size(11.dp, 7.dp).graphicsLayer { if (up) rotationZ = 180f }) {
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width / 2f, size.height)
            lineTo(size.width, 0f)
        }
        drawPath(path, ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The title row stands level with the rail's top end, below whatever the window keeps at its top edge. */
@Composable
private fun titleTop(): Dp = (railMargin() - LocalShellPadding.current.calculateTopPadding()).coerceAtLeast(0.dp)

/** Where the title row ends, from the page's top: the counter's plate stays under it. */
@Composable
internal fun ticketsHead(): Dp = titleTop() + PILL_H

/** Holds the chosen ticket: Left and Right step one room, A presents it; the ring rests on the centre slot. */
private class TicketRowOwner : NavOwner() {
    var count = 0
    var at = 0
    var onStep: (Int) -> Unit = {}
    var onPresent: () -> Unit = {}
    var onVertical: (NavDir) -> Boolean = { false }
    var halfWidth = 0f
    var pad = 0f
    var height = 0f

    /** [band] as drawn: a theme's scale on the row reaches it, the pixel sizes held here are the row's own. */
    fun slot(band: Rect): Rect {
        val own = coordinates?.size?.width ?: 0
        val drawn = if (own > 0) band.width / own else 1f
        return Rect(band.center.x - halfWidth * drawn, band.top + pad * drawn, band.center.x + halfWidth * drawn, band.top + (pad + height) * drawn)
    }

    override fun move(dir: NavDir): Boolean {
        if (!dir.isHorizontal) return onVertical(dir)
        val next = at + if (dir == NavDir.Left) -1 else 1
        if (next !in 0 until count) return false
        onStep(next)
        return true
    }

    override fun origin(): Rect? = containerBounds()?.let(::slot)

    override fun activate(): Boolean {
        onPresent()
        return true
    }
}

private class Ghost(val room: FinderTicket, val at: Float, val id: Long)

/**
 * What the row remembers between compositions: the slide still to play, in places (the chosen ticket is drawn at
 * [shift] from the centre and eased back to it), and the tickets that left the list, fading where they stood.
 */
private class RowMemory {
    val shift = mutableFloatStateOf(0f)
    var lastCode: String? = null
    var shown: List<FinderTicket> = emptyList()
    var shownChosen = 0
    val ghosts = mutableStateListOf<Ghost>()
    var nextGhost = 0L
}

@Composable
private fun TicketRow(state: FinderState, planned: Boolean, scrolled: () -> Float) {
    val density = LocalDensity.current
    val moving = rememberAnimationsEnabled()
    val memory = remember { RowMemory() }
    val rooms = if (planned) state.upcoming else state.rooms
    val chosen = state.index(planned)
    val code = rooms.getOrNull(chosen)?.id

    // Settled here, in the frame that draws the new choice: set from an effect, the row stood one place off for a frame.
    if (code != memory.lastCode) {
        val was = memory.lastCode?.let { c -> rooms.indexOfFirst { it.id == c } } ?: -1
        if (was >= 0 && moving) {
            val now = Snapshot.withoutReadObservation { memory.shift.floatValue }
            memory.shift.floatValue = (now + (chosen - was).coerceIn(-1, 1)).coerceIn(-MAX_SHIFT, MAX_SHIFT)
        } else {
            memory.shift.floatValue = 0f
        }
        memory.lastCode = code
    }
    if (rooms !== memory.shown) {
        val now = Snapshot.withoutReadObservation { memory.shift.floatValue }
        val kept = rooms.mapTo(HashSet()) { it.id }
        if (moving) memory.shown.forEachIndexed { i, r ->
            val at = i - memory.shownChosen + now
            if (r.id !in kept && abs(at) <= COMPOSED) memory.ghosts += Ghost(r, at, memory.nextGhost++)
        }
        memory.shown = rooms
    }
    memory.shownChosen = chosen
    LaunchedEffect(code) {
        val from = memory.shift.floatValue
        if (from == 0f) return@LaunchedEffect
        animate(from, 0f, animationSpec = tween(SLIDE_MS, easing = FastOutSlowInEasing)) { v, _ -> memory.shift.floatValue = v }
    }

    val owner = remember { TicketRowOwner() }
    owner.count = rooms.size
    owner.at = chosen
    owner.onStep = { i -> Sfx.tick(); state.choose(i) }
    owner.onVertical = { dir ->
        val change = state.meets && dir == (if (planned) NavDir.Up else NavDir.Down)
        if (change) state.onSection(!planned)
        change
    }
    owner.onPresent = {
        val ticket = state.ticket
        when {
            ticket != null -> { Sfx.confirm(); state.present(ticket) }
            planned -> state.onPlan()
            else -> state.onHost()
        }
    }
    with(density) {
        owner.halfWidth = (TICKET_W / 2).toPx()
        owner.pad = BAND_PAD.toPx()
        owner.height = TICKET_H.toPx()
    }
    val step = rememberUpdatedState { dir: Int ->
        val next = state.chosen + dir
        if (!state.counterOpen && state.planned == planned && next in state.tickets.indices) {
            Sfx.tick()
            state.choose(next)
        }
    }
    val live = state.planned == planned && (state.meets || rooms.isNotEmpty()) && !state.counterOpen

    Box(
        Modifier
            .fillMaxWidth()
            .height(TICKET_H + BAND_PAD * 2)
            .navTarget(
                owner = owner,
                preferred = true,
                enabled = live,
                bounds = { owner.slot(it) },
                shape = TicketShape,
                ringWidth = RING_W,
                ringMax = RING_W,
                bar = true,
            )
            .pointerInput(Unit) {
                var sum = 0f
                detectHorizontalDragGestures(onDragStart = { sum = 0f }) { _, dx ->
                    sum += dx
                    if (abs(sum) > SWIPE.toPx()) {
                        step.value(if (sum < 0) 1 else -1)
                        sum = 0f
                    }
                }
            },
        contentAlignment = Alignment.TopCenter
    ) {
        val slot = Modifier.padding(top = BAND_PAD).size(TICKET_W, TICKET_H)
        val closed = rememberSessionsClosure()?.takeIf { it.first.started(it.second) }
        when {
            rooms.isNotEmpty() -> Unit
            (if (planned) state.events.isNotEmpty() else state.all.isNotEmpty()) ->
                EmptySlot(slot, scrolled, glyph = Glyphs.lens, title = stringResource(R.string.sessions_no_match_body, state.query.trim()))
            planned && state.scheduleOffline -> EmptySlot(slot, scrolled, glyph = { offlineGlyph(it) }, title = stringResource(R.string.meet_unavailable))
            planned && state.scheduleLoading -> Spacer(slot.emptyPlate(scrolled))
            planned -> EmptySlot(
                slot,
                scrolled,
                glyph = { ticketGlyph(it) },
                title = stringResource(R.string.meet_no_events),
                action = { RoomAction(R.string.meet_schedule_room, live, state.onPlan, accent = true) }
            )
            state.offline -> EmptySlot(slot, scrolled, glyph = { offlineGlyph(it) }, title = stringResource(R.string.finder_unreachable))
            state.loading -> for (at in -1..1) Spacer(slot.placed(at.toFloat()).emptyPlate(scrolled))
            closed != null -> EmptySlot(
                slot,
                scrolled,
                glyph = { coneGlyph(it) },
                title = stringResource(R.string.tickets_closed_title),
                body = closureMessage(LocalContext.current, closed.first, R.string.tickets_closed_body, closed.second),
            )
            else -> EmptySlot(
                slot,
                scrolled,
                glyph = { ticketGlyph(it) },
                title = stringResource(R.string.tickets_empty_title),
                body = stringResource(R.string.tickets_empty_body),
                action = {
                    if (state.meets) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            RoomAction(R.string.meet_create_room, live, state.onHost)
                            RoomAction(R.string.meet_schedule_room, live, state.onPlan, accent = true)
                        }
                    } else HostPill(enabled = !state.counterOpen, onClick = state.onHost)
                }
            )
        }
        memory.ghosts.forEach { g ->
            key("ghost", g.id) {
                val fade = remember { Animatable(1f) }
                LaunchedEffect(Unit) {
                    fade.animateTo(0f, tween(LEAVE_MS))
                    memory.ghosts.remove(g)
                }
                Ticket(g.room, state, chosen = false, at = { g.at }, moved = scrolled, fade = { fade.value }, onTap = {}, modifier = slot)
            }
        }
        for (i in (chosen - COMPOSED)..(chosen + COMPOSED)) {
            val r = rooms.getOrNull(i) ?: continue
            key(r.id) {
                val rel = i - chosen
                Ticket(
                    r,
                    state,
                    chosen = rel == 0,
                    at = { rel + memory.shift.floatValue },
                    moved = { memory.shift.floatValue + scrolled() },
                    fade = { 1f },
                    onTap = {
                        val now = state.tickets.indexOfFirst { it.id == r.id }
                        when {
                            state.counterOpen || state.planned != planned || now < 0 -> Unit
                            now == state.chosen -> {
                                Sfx.confirm()
                                state.present(r)
                            }
                            else -> {
                                Sfx.tick()
                                state.choose(now)
                            }
                        }
                    },
                    modifier = slot
                )
            }
        }
    }
}

/** A ticket at [at] places from the centre: the row's geometry, its scale and the veil of the far ones, all read at draw time. */
@Composable
private fun Ticket(
    room: FinderTicket,
    state: FinderState,
    chosen: Boolean,
    at: () -> Float,
    moved: () -> Float,
    fade: () -> Float,
    onTap: () -> Unit,
    modifier: Modifier,
) {
    val offline = if (room is FinderEvent) state.scheduleOffline else state.offline
    Box(
        modifier
            .graphicsLayer {
                val d = at()
                val a = abs(d)
                val near = a.coerceAtMost(1f)
                translationX = sign(d) * placeOf(a).toPx()
                val s = 1f - (1f - SMALL) * near
                scaleX = s
                scaleY = s
                alpha = edgeAlpha(d) * fade()
                shape = TicketShape
                clip = true
                shadowElevation = TICKET_LIFT.toPx()
                ambientShadowColor = eu.emufii.app.ui.theme.ShadowTone.ambient
                spotShadowColor = eu.emufii.app.ui.theme.ShadowTone.spot
            }
            .focusProperties { canFocus = false }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onTap)
    ) {
        when (room) {
            is FinderRoom -> TicketFace(room, state, chosen, offline, moved)
            is FinderEvent -> EventFace(room, offline, peek = !state.planned, moved)
        }
        Spacer(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val dim = DIM * abs(at()).coerceAtMost(1f)
                    alpha = if (offline) maxOf(dim, OFFLINE_DIM) else dim
                }
                .background(veilInk())
        )
    }
}

@Composable
private fun EventFace(ticket: FinderEvent, offline: Boolean, peek: Boolean, moved: () -> Float) {
    val event = ticket.event
    val ink = MaterialTheme.colorScheme.onSurface
    val time = LocalContext.current.meetTime(event.start)
    val mark = when {
        ticket.rom == null -> stringResource(R.string.sessions_not_in_library)
        event.mine -> stringResource(R.string.meet_host_me)
        event.answer == "going" -> stringResource(R.string.meet_chip_going)
        event.answer == "interested" -> stringResource(R.string.meet_chip_interested)
        else -> null
    }
    val frost = frost()?.still()
    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer()
            .then(if (frost != null) Modifier.frostFace(frost, TicketShape, moved) else Modifier.background(labelInk()))
    ) {
        Box(Modifier.fillMaxWidth().height(ART_H).background(Color.Black.copy(alpha = 0.28f))) {
            TicketArt(ticket, offline)
            Row(Modifier.fillMaxWidth().padding(9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip { ChipText(ticket.platform) }
                // Only the art strip shows while the row waits under the open rooms: the time has to stand on it.
                if (peek) Chip { ChipText(time) }
                Spacer(Modifier.weight(1f))
                if (mark != null && !peek) Chip { ChipText(mark) }
            }
        }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(time, color = accentUi(), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(event.title, color = ink, fontWeight = FontWeight.Black, fontSize = 17.sp, lineHeight = 20.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
            Spacer(Modifier.weight(1f))
            Text(if (event.host.isBlank()) stringResource(R.string.meet_volunteer)
                else stringResource(R.string.meet_host, playerDisplayName(event.host)),
                color = ink, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.padding(vertical = 9.dp).fillMaxWidth().height(1.dp).background(ink.copy(alpha = 0.14f)))
            val seats = pluralStringResource(R.plurals.meet_attending, event.going, event.going, event.size)
            Text(if (event.interested == 0) seats
                else seats + " · " + pluralStringResource(R.plurals.meet_interested_count, event.interested, event.interested),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TicketFace(room: FinderRoom, state: FinderState, chosen: Boolean, offline: Boolean, moved: () -> Float) {
    val ink = MaterialTheme.colorScheme.onSurface
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val coral = SkyTone.Coral.ink()
    val code = room.session.code
    val host = room.session.hostName?.let { playerDisplayName(it) } ?: stringResource(R.string.finder_host)
    val pictures by eu.emufii.app.profile.AvatarSync.get(LocalContext.current).hostFiles.collectAsStateWithLifecycle()
    val moving = rememberAnimationsEnabled()
    val sent by animateFloatAsState(if (state.presented == code) 1f else 0f, tween(if (moving) SENT_MS else 0), label = "ticket-sent")
    val lift = remember { Animatable(0f) }
    val tickAtStart = remember { state.presentTick }
    val tick = state.presentTick
    LaunchedEffect(tick) {
        if (tick == tickAtStart || state.presented != code || !moving) return@LaunchedEffect
        lift.animateTo(-STUB_LIFT, tween(SENT_MS, easing = FastOutSlowInEasing))
        lift.animateTo(0f, tween(SETTLE_MS, easing = FastOutSlowInEasing))
    }
    val frost = frost()?.still()
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer()
            .then(if (frost != null) Modifier.frostFace(frost, TicketShape, moved) else Modifier.background(labelInk()))
    ) {
        Box(Modifier.fillMaxWidth().height(ART_H).background(Color.Black.copy(alpha = 0.28f))) {
            TicketArt(room, offline)
            Spacer(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.4f), 0.34f to Color.Transparent,
                        0.72f to Color.Transparent, 1f to labelInk().copy(alpha = 0.55f)
                    )
                )
            )
            room.console?.let { Chip(Modifier.align(Alignment.TopStart).padding(9.dp)) { ChipText(it.label.uppercase(), spacing = 0.08.em) } }
            if (chosen) Where(room, state, Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 9.dp))
        }
        Column(
            Modifier
                .padding(start = 14.dp, end = 14.dp, top = 156.dp)
                .fillMaxWidth()
                .height(100.dp)
        ) {
            Row(Modifier.height(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (room.friend) {
                    Canvas(Modifier.size(12.dp)) {
                        drawCircle(coral.copy(alpha = 0.18f), radius = 6.dp.toPx())
                        drawCircle(coral, radius = 3.dp.toPx())
                    }
                }
                Text(
                    when {
                        room.friend -> stringResource(R.string.tickets_kicker_friend, host)
                        room.rom == null -> stringResource(R.string.sessions_not_in_library)
                        room.fit == eu.emufii.app.library.CopyFit.DIFFERS -> stringResource(R.string.sessions_other_copy)
                        else -> stringResource(R.string.tickets_kicker_open, ageLabel(room.session.ageSeconds))
                    }.uppercase(),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.1.em,
                    color = if (room.friend) coral else tertiaryInk(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                room.session.romTitle ?: stringResource(R.string.finder_unknown_game),
                fontSize = 17.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.01).em,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 5.dp)
            )
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                eu.emufii.app.ui.components.FramedAvatar(name = host, imageFile = pictures[room.session.hostAvatar], size = 24.dp, frame = room.session.hostFrame)
                Text(host, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(stringResource(R.string.tickets_hosts), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = tertiaryInk(), maxLines = 1)
            }
        }
        val perforation = ink.copy(alpha = 0.14f)
        Canvas(
            Modifier
                .padding(start = 12.dp, end = 12.dp, top = 264.dp)
                .fillMaxWidth()
                .height(2.dp)
        ) {
            val dot = size.height
            drawLine(
                perforation,
                Offset(dot / 2, dot / 2),
                Offset(size.width - dot / 2, dot / 2),
                strokeWidth = dot,
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2f))
            )
        }
        Row(
            Modifier
                .padding(start = 14.dp, end = 14.dp, top = 276.dp)
                .fillMaxWidth()
                .height(24.dp)
                .graphicsLayer { translationY = lift.value.dp.toPx() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val players = room.session.players
            if (players > 0) Pips(players.coerceAtMost(MAX_PIPS), ink)
            // The count gives way, never the code: it is what the counter is told.
            Text(playersLabel(players), fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, style = Tnum, modifier = Modifier.weight(1f))
            Box(contentAlignment = Alignment.CenterEnd) {
                Text(
                    code.replace('-', '‑'),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.07.em,
                    color = ink,
                    maxLines = 1,
                    style = Tnum,
                    modifier = Modifier.graphicsLayer { alpha = 1f - sent }
                )
                Row(
                    Modifier.graphicsLayer { alpha = sent },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Canvas(Modifier.size(13.dp)) { downGlyph(ink2) }
                    Text(stringResource(R.string.tickets_at_counter), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = ink2, maxLines = 1)
                }
            }
        }
    }
}

/** The cover in the ticket's strip: the library's own, else one found by the title, else the title's letters. */
@Composable
private fun TicketArt(room: FinderTicket, offline: Boolean) {
    val (model, pixel) = coverOf(room)
    if (model == null) {
        LetterArt(room.title ?: room.id, Modifier.fillMaxSize(), 34.sp)
        return
    }
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(model).size(COVER_REQUEST_PX).build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alignment = COVER_ALIGN,
        filterQuality = if (pixel) FilterQuality.None else FilterQuality.High,
        colorFilter = if (offline) GREYED else null,
        placeholder = ColorPainter(Color.Transparent),
        error = ColorPainter(Color.Transparent),
        onSuccess = { CoverTone.learn(model, it.result.image) },
        modifier = Modifier.fillMaxSize()
    )
}

/** The region the room runs on and the round trip to its relay; only for the chosen ticket, once the coordinator detailed it. */
@Composable
private fun Where(room: FinderRoom, state: FinderState, modifier: Modifier) {
    val region = state.detail?.takeIf { it.code.equals(room.session.code, ignoreCase = true) }?.region
    val rtt = state.rtt(region)
    val moving = rememberAnimationsEnabled()
    val shown by animateFloatAsState(if (region != null) 1f else 0f, tween(if (moving) ARRIVE_MS else 0), label = "ticket-region")
    val timed by animateFloatAsState(if (rtt != null) 1f else 0f, tween(if (moving) ARRIVE_MS else 0), label = "ticket-rtt")
    val lastRegion = remember { mutableStateOf<String?>(null) }
    val lastRtt = remember { mutableStateOf<Double?>(null) }
    if (region != null) lastRegion.value = region
    if (rtt != null) lastRtt.value = rtt
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val id = lastRegion.value
        if (id != null) {
            Chip(Modifier.graphicsLayer { alpha = shown }) {
                FlagBadge(id, width = 16.dp, height = 11.dp)
                ChipText(regionLabel(id))
            }
        }
        val ms = lastRtt.value
        if (ms != null && id != null) {
            Chip(Modifier.graphicsLayer { alpha = minOf(shown, timed) }) {
                SignalBars(ms)
                ChipText(stringResource(R.string.relay_rtt, ms.roundToInt()), color = latencyColor(ms, dark = true)) // on the chip's dark fill, whatever the theme
            }
        }
    }
}

@Composable
private fun Chip(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier
            .height(22.dp)
            .clip(PillShape)
            .background(CHIP_FILL)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) { content() }
}

@Composable
private fun ChipText(text: String, color: Color = themeColor("finder.tickets.chip-text", 0xFFF0EAF5), spacing: androidx.compose.ui.unit.TextUnit = 0.sp) {
    Text(text, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = spacing, color = color, maxLines = 1, style = Tnum)
}

@Composable
private fun Pips(count: Int, color: Color) {
    Canvas(Modifier.size(width = (7 * count + 3 * (count - 1)).dp, height = 7.dp)) {
        val r = size.height / 2f
        val gap = 3.dp.toPx()
        repeat(count) { drawCircle(color, r, Offset(r + it * (2 * r + gap), r)) }
    }
}

@Composable
private fun TitleRow(state: FinderState, keys: Boolean, modifier: Modifier) {
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val coral = SkyTone.Coral.ink()
    val friends = state.all.count { it.friend }
    val offline = if (state.planned) state.scheduleOffline else state.offline
    val now by produceState(SystemClock.elapsedRealtime(), state.offline) {
        while (state.offline) {
            value = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    val friendsPart = stringResource(R.string.sessions_tally_friends, friends)
    val openPart = pluralStringResource(R.plurals.sessions_tally_open, state.all.size, state.all.size)
    val none = stringResource(R.string.tickets_tally_none)
    val age = state.listedAt.takeIf { !state.planned && state.offline && it > 0L }?.let { stringResource(R.string.tickets_list_age, sinceLabel(((now - it) / 1000L).toInt())) }
    val upcoming = stringResource(R.string.meet_upcoming_heading)
    val tally = buildAnnotatedString {
        when {
            state.planned -> append("$upcoming · ${state.upcoming.size}")
            state.all.isEmpty() && state.loading -> Unit
            state.all.isEmpty() -> append(none)
            else -> {
                if (friends > 0) {
                    withStyle(SpanStyle(color = coral, fontWeight = FontWeight.ExtraBold)) { append(friendsPart) }
                    append(" · ")
                }
                append(openPart)
            }
        }
        if (age != null) {
            if (length > 0) append(" · ")
            append(age)
        }
    }
    // Upright, the keys leave the title no room: what it says stands on a line of its own under it.
    val below = eu.emufii.app.ui.sky.LocalSkyLayout.current.isCompact
    val extras: @Composable RowScope.() -> Unit = {
        if (tally.isNotEmpty()) {
            if (!below) Box(Modifier.size(3.dp).clip(CircleShape).background(tertiaryInk()))
            Text(tally, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        if (offline) {
            val bad = if (LocalEmufiiDarkTheme.current) ErrorDark else ErrorLight
            Row(
                Modifier
                    .height(22.dp)
                    .clip(PillShape)
                    .background(bad.copy(alpha = 0.1f))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Canvas(Modifier.size(13.dp)) { offlineGlyph(bad) }
                Text(stringResource(R.string.relay_offline), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = bad, maxLines = 1)
            }
        }
        rememberSessionsClosure()?.let { (closure, now) ->
            val warn = if (LocalEmufiiDarkTheme.current) WarnDark else WarnType
            val context = LocalContext.current
            val label = when {
                !closure.started(now) -> stringResource(R.string.tickets_closing_in, closureSpan(context, closure.from - now))
                closure.until != null -> stringResource(R.string.maintenance_title) + " · " + closureSpan(context, closure.until - now)
                else -> stringResource(R.string.maintenance_title)
            }
            Row(
                Modifier
                    .height(22.dp)
                    .clip(PillShape)
                    .background(warn.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Canvas(Modifier.size(13.dp)) { coneGlyph(warn) }
                Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = warn, maxLines = 1)
            }
        }
    }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(PILL_H), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // The title's group takes every spare dp, so the keys sit against the right edge.
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier.themeBlock("sessions.title").height(PILL_H).labelPlate(PillShape)
                        .then(if (state.planned) touchOnly { state.onSection(false) } else Modifier)
                        .padding(horizontal = TITLE_PAD),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    if (state.planned) Chevron(MaterialTheme.colorScheme.onSurface, up = true)
                    Text(stringResource(R.string.shell_tab_sessions), fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                    if (!below) extras()
                }
            }
            if (keys) RoomKeys(state, compact = state.meets && below)
        }
        if (below && (tally.isNotEmpty() || state.offline)) Row(
            Modifier.padding(top = 6.dp).height(28.dp).labelPlate(PillShape).padding(horizontal = TITLE_PAD),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            content = extras
        )
    }
}

@Composable
private fun RoomKeys(state: FinderState, compact: Boolean) {
    if (state.meets) NewRoomKey(state)
    SearchKey(state, compact)
    RefreshKey(state)
}

@Composable
private fun NewRoomKey(state: FinderState) {
    var open by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val label = stringResource(R.string.meet_new)
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .size(PILL_H)
            .labelPlate(CircleShape)
            .skyTap(CircleShape, enabled = !state.counterOpen, name = label) { open = true }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(15.dp)) { Glyphs.plus(this, ink) }
    }
    GameCardSheet(open, anchor = { bounds }, onBack = { open = false }, onClose = { open = false }, width = APP_CARD_WIDTH) {
        CardLine(stringResource(R.string.meet_create_room), Glyphs.play, { open = false; state.onHost() }, enabled = open, preferred = true)
        CardLine(stringResource(R.string.meet_schedule_room), { drawSettingGlyph(SettingGlyph.Clock, it) }, { open = false; state.onPlan() }, enabled = open)
        PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.panel_hint_close))
    }
}

@Composable
private fun SearchKey(state: FinderState, compact: Boolean) {
    val label = stringResource(R.string.sessions_find_room)
    val query = state.query.trim()
    Row(
        Modifier
            .themeBlock("sessions.search")
            .semantics { contentDescription = query.ifEmpty { label } }
            .height(PILL_H)
            .labelPlate(PillShape)
            .skyTap(PillShape, enabled = !state.counterOpen, name = label.takeIf { compact }, onClick = state.onSearch)
            .padding(start = 12.dp, end = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        LensMark(size = 15.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!compact || query.isNotEmpty()) Text(
            query.ifEmpty { label },
            fontSize = 13.sp,
            fontWeight = if (query.isEmpty()) FontWeight.Bold else FontWeight.ExtraBold,
            color = if (query.isEmpty()) tertiaryInk() else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(if (compact) 52.dp else QUERY_W)
        )
        if (!compact || query.isEmpty()) {
            KeyFace("Y", 20.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f), MaterialTheme.colorScheme.onSurfaceVariant, 10.5.sp)
        }
    }
}

@Composable
private fun RefreshKey(state: FinderState) {
    val ink2 = MaterialTheme.colorScheme.onSurfaceVariant
    val turn = remember { Animatable(0f) }
    val moving = rememberAnimationsEnabled()
    LaunchedEffect(state.refreshing, moving) {
        if (state.refreshing && moving) {
            while (true) turn.animateTo(turn.value + 360f, tween(TURN_MS, easing = LinearEasing))
        } else {
            // A turn under way finishes rather than snapping back.
            val rest = ceil(turn.value / 360f) * 360f
            if (moving && rest != turn.value) turn.animateTo(rest, tween(((rest - turn.value) / 360f * TURN_MS).toInt(), easing = LinearOutSlowInEasing))
            turn.snapTo(0f)
        }
    }
    val label = stringResource(R.string.tickets_refresh)
    Row(
        Modifier
            .themeBlock("sessions.refresh")
            .height(PILL_H)
            .labelPlate(PillShape)
            .skyTap(PillShape, enabled = !state.counterOpen, name = label, onClick = state.onRefresh)
            .semantics { contentDescription = label }
            .padding(start = 12.dp, end = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Canvas(Modifier.size(15.dp).graphicsLayer { rotationZ = turn.value }) { refreshGlyph(ink2) }
        KeyFace("Select", 20.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f), ink2, 10.5.sp)
    }
}

@Composable
private fun Hints(state: FinderState, dual: Boolean, refresh: Boolean, modifier: Modifier) {
    val any = state.tickets.isNotEmpty()
    // The planned games show from below between the two hints, which then take a plate each.
    val split = dual && state.meets
    val plate = Modifier.height(if (dual) HINTS_H else TEASER_H).labelPlate(PillShape).padding(horizontal = TITLE_PAD)
    Row(
        when {
            split -> modifier.fillMaxWidth().padding(end = TITLE_END)
            dual -> modifier.then(plate)
            else -> modifier
        },
        horizontalArrangement = if (split) Arrangement.SpaceBetween else Arrangement.spacedBy(if (dual) 20.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dual) {
            if (split) {
                Box(plate, contentAlignment = Alignment.Center) { Hint("◀▶", stringResource(R.string.tickets_hint_rooms)) }
                Box(plate, contentAlignment = Alignment.Center) { Hint("X", stringResource(R.string.tickets_hint_type)) }
            } else if (any) {
                Hint("◀▶", stringResource(R.string.tickets_hint_rooms))
                Hint("X", stringResource(R.string.tickets_hint_type))
            } else {
                Hint("▼", stringResource(R.string.tickets_hint_counter_short))
                Hint("Select", stringResource(R.string.tickets_refresh))
            }
        } else {
            Teaser(state)
            if (!any && refresh && !state.meets) ThemeBlock("sessions.hints") {
                Box(plate, contentAlignment = Alignment.Center) { Hint("Select", stringResource(R.string.tickets_refresh)) }
            }
        }
    }
}

@Composable
private fun Hint(key: String, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        KeyFace(key, 20.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f), MaterialTheme.colorScheme.onSurfaceVariant, 10.5.sp)
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = nightInk(HINT_INK) ?: Day.inkSecondary, maxLines = 1)
    }
}

/** One screen: the counter folded into the hints, its six boxes as they stand; X or a touch raises it. */
@Composable
private fun Teaser(state: FinderState) {
    val ink = MaterialTheme.colorScheme.onSurface
    val dark = LocalEmufiiDarkTheme.current
    Row(
        Modifier
            .themeBlock("sessions.code")
            .height(TEASER_H)
            .labelPlate(PillShape)
            .clip(PillShape)
            .then(touchOnly { state.counterOpen = true })
            .padding(start = 8.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        KeyFace("X", 20.dp, ink.copy(alpha = 0.07f), MaterialTheme.colorScheme.onSurfaceVariant, 10.5.sp)
        Text(stringResource(R.string.tickets_friend_code), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until 6) {
                if (i == CODE_SPLIT) Box(Modifier.padding(horizontal = 2.dp).size(6.dp, 2.dp).clip(PillShape).background(tertiaryInk()))
                Box(
                    Modifier
                        .size(11.dp, 16.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (dark) themeColor("finder.tickets.teaser-dark", 0xFF2C2839) else ink.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    state.code.getOrNull(i)?.let {
                        Text(it.toString(), fontSize = 10.sp, fontWeight = FontWeight.Black, color = ink, maxLines = 1, style = Tnum)
                    }
                }
            }
        }
    }
}

/** A ticket's place in dashes: what the row says while it has nothing to show. */
@Composable
private fun EmptySlot(
    modifier: Modifier,
    scrolled: () -> Float,
    glyph: DrawScope.(Color) -> Unit,
    title: String,
    body: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val ink3 = tertiaryInk()
    Column(
        modifier
            .emptyPlate(scrolled)
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
    ) {
        Canvas(Modifier.padding(bottom = 4.dp).size(34.dp)) { glyph(ink3) }
        Text(title, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        if (body != null) {
            Text(body, fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (action != null) Box(Modifier.padding(top = 8.dp)) { action() }
    }
}

@Composable
private fun Modifier.emptyPlate(moved: (() -> Float)? = null): Modifier =
    then(frost()?.let { Modifier.frostFace(it.still(), TicketShape, moved, rim = false) } ?: Modifier)
        .dashedSlot(TicketShape, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), CORNER)

@Composable
private fun pillInk(): Color {
    val dark = LocalEmufiiDarkTheme.current
    return if (dark && frost() == null) themeColor("finder.tickets.host-pill-dark", 0xFF2A2638)
    else MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.16f else 0.08f)
}

@Composable
private fun RoomAction(@StringRes label: Int, enabled: Boolean, onClick: () -> Unit, accent: Boolean = false) {
    Box(
        Modifier.size(156.dp, 38.dp).skyTap(PillShape, enabled = enabled, onClick = onClick)
            .background(if (accent) accentUi() else pillInk()),
        contentAlignment = Alignment.Center
    ) {
        Text(stringResource(label), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
            color = if (accent) onAccentUi() else MaterialTheme.colorScheme.onSurface, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HostPill(enabled: Boolean, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .height(PILL_H)
            .skyTap(PillShape, enabled = enabled, preferred = true, onClick = onClick)
            .background(pillInk())
            .padding(start = 11.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Canvas(Modifier.size(15.dp)) { Glyphs.pad(this, ink) }
        Text(stringResource(R.string.sessions_host_game), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
    }
}

/** The chosen room's art over the whole window, crossfaded once the next one has decoded, under a veil the tickets read on. */
@Composable
private fun Backdrop(model: Any?, offline: Boolean) {
    val context = LocalContext.current
    var shown by remember { mutableStateOf(model) }
    LaunchedEffect(model) {
        if (model == null) {
            shown = null
            return@LaunchedEffect
        }
        // Switched before the decode, the fade went to the bare room and the art popped in after it.
        val result = SingletonImageLoader.get(context).execute(GameArt.heroRequest(context, model))
        shown = model.takeIf { result is SuccessResult }
    }
    val dark = LocalEmufiiDarkTheme.current
    val veil = veilInk()
    val room = if (dark) ROOM_NIGHT else ROOM_DAY
    Box(Modifier.fillMaxSize()) {
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                drawRect(
                    Brush.radialGradient(
                        0f to room[0], 0.6f to room[1], 1f to room[2],
                        center = Offset(size.width * 0.55f, size.height * 0.35f),
                        radius = size.maxDimension * 0.9f
                    )
                )
            }
        )
        Crossfade(shown, animationSpec = tween(BACKDROP_MS), label = "tickets-backdrop") { art ->
            if (art != null) {
                AsyncImage(
                    model = GameArt.heroRequest(context, art),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    colorFilter = if (offline) GREY else null,
                    placeholder = ColorPainter(Color.Transparent),
                    error = ColorPainter(Color.Transparent),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                drawRect(Brush.verticalGradient(0f to veil.copy(alpha = 0.7f), 0.3f to veil.copy(alpha = 0.6f), 0.72f to veil.copy(alpha = 0.82f), 1f to veil.copy(alpha = 0.94f)))
                drawRect(Brush.horizontalGradient(0f to veil.copy(alpha = 0.55f), 0.28f to Color.Transparent, 0.72f to Color.Transparent, 1f to veil.copy(alpha = 0.55f)))
            }
        )
    }
}

/** What the art and the far tickets sink into: the night's ink, or the day's floor so the page stays a light one. */
@Composable
private fun veilInk(): Color = if (LocalEmufiiDarkTheme.current) SCRIM else Day.floor

@Composable
private fun tertiaryInk(): Color = nightInk(INK3) ?: Day.inkTertiary

/** The night's quiet [ink]s were chosen on opaque plates: over a picture the lightest of them is the quietest that reads. */
@Composable
private fun nightInk(ink: Color): Color? = when {
    !LocalEmufiiDarkTheme.current -> null
    frost() == null -> ink
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** The cover's light behind the chosen ticket, dissolved from one colour to the next as the sky does. */
@Composable
private fun Glow(tone: Color, centreY: Dp, alpha: Float) {
    val fade = remember { GlowFade(tone) }
    val moving = rememberAnimationsEnabled()
    LaunchedEffect(tone) {
        if (tone == fade.to) return@LaunchedEffect
        fade.from = fade.now()
        fade.to = tone
        if (!moving) return@LaunchedEffect fade.t.snapTo(1f)
        fade.t.snapTo(0f)
        fade.t.animateTo(1f, tween(BACKDROP_MS, easing = androidx.compose.animation.core.CubicBezierEasing(0.42f, 0f, 0.58f, 1f)))
    }
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val c = fade.now()
            val centre = Offset(size.width / 2f, centreY.toPx())
            val r = GLOW_W.toPx() / 2f
            scale(1f, GLOW_H / GLOW_W.value, pivot = centre) {
                drawCircle(
                    Brush.radialGradient(
                        0f to c.copy(alpha = 0.30f * alpha), 0.55f to c.copy(alpha = 0.10f * alpha), 1f to Color.Transparent,
                        center = centre,
                        radius = r
                    ),
                    radius = r,
                    center = centre
                )
            }
        }
    )
}

private class GlowFade(start: Color) {
    var from by mutableStateOf(start)
    var to by mutableStateOf(start)
    val t = Animatable(1f)
    fun now() = dissolve(from, to, t.value)
}

@Composable
private fun heroOf(room: FinderTicket): Any? {
    val rom = room.rom
    return if (rom != null) rememberHeroArt(rom).value else rememberHeroArt(room.title, null).value
}

/** The ticket's cover and whether it is pixel art, drawn without smoothing. */
@Composable
private fun coverOf(room: FinderTicket): Pair<Any?, Boolean> {
    val rom = room.rom
    if (rom != null) {
        val art by rememberTileArt(rom)
        return art.model to art.isPixelArt
    }
    return rememberHeroArt(room.title, null).value to false
}

@Composable
private fun regionLabel(id: String): String = when (id) {
    "eu" -> stringResource(R.string.region_eu)
    "use" -> stringResource(R.string.region_use)
    "usw" -> stringResource(R.string.region_usw)
    "jp" -> stringResource(R.string.region_jp)
    else -> id
}.substringBefore(" (")

@Composable
private fun playersLabel(n: Int): String = when (n) {
    0 -> stringResource(R.string.finder_nobody_yet)
    1 -> stringResource(R.string.finder_one_player)
    else -> stringResource(R.string.finder_n_players, n)
}

@Composable
private fun ageLabel(seconds: Int): String = when {
    seconds < 60 -> stringResource(R.string.duration_seconds)
    seconds < 3600 -> stringResource(R.string.duration_minutes, seconds / 60)
    else -> stringResource(R.string.duration_hours, seconds / 3600)
}

@Composable
private fun sinceLabel(seconds: Int): String =
    if (seconds < 60) stringResource(R.string.tickets_seconds, seconds.coerceAtLeast(0)) else stringResource(R.string.duration_minutes, seconds / 60)

/** Centre distance of a ticket [a] places out: a full and a small half plus the gap, then a small one per place. */
private fun placeOf(a: Float): Dp =
    if (a <= 1f) NEAR * a else NEAR + FAR * (a - 1f)

/** One ticket shown left, two right; the far right one faded at the screen's edge, the next gone. */
private fun edgeAlpha(d: Float): Float = when {
    d < -1f -> (1f - (-d - 1f) / LEFT_FADE).coerceIn(0f, 1f)
    d <= 1.5f -> 1f
    d <= 2f -> 1f - (1f - FAR_ALPHA) * (d - 1.5f) / 0.5f
    else -> (FAR_ALPHA * (3f - d)).coerceIn(0f, FAR_ALPHA)
}

private fun Modifier.placed(at: Float): Modifier = graphicsLayer {
    val a = abs(at)
    translationX = sign(at) * placeOf(a).toPx()
    val s = 1f - (1f - SMALL) * a.coerceAtMost(1f)
    scaleX = s
    scaleY = s
}

private fun DrawScope.refreshGlyph(tint: Color) {
    val s = size.minDimension
    val stroke = Stroke(2.2f / 24f * s, cap = StrokeCap.Round)
    drawArc(tint, startAngle = -40f, sweepAngle = 300f, useCenter = false, topLeft = Offset(s * 0.125f, s * 0.125f), size = Size(s * 0.75f, s * 0.75f), style = stroke)
    drawLine(tint, Offset(s * 0.875f, s * 0.125f), Offset(s * 0.875f, s * 0.375f), stroke.width, StrokeCap.Round)
    drawLine(tint, Offset(s * 0.875f, s * 0.375f), Offset(s * 0.625f, s * 0.375f), stroke.width, StrokeCap.Round)
}

private fun DrawScope.downGlyph(tint: Color) {
    val s = size.minDimension
    val w = 0.1f * s
    drawLine(tint, Offset(s / 2, s * 0.12f), Offset(s / 2, s * 0.62f), w, StrokeCap.Round)
    val head = Path().apply { moveTo(s * 0.28f, s * 0.42f); lineTo(s / 2, s * 0.64f); lineTo(s * 0.72f, s * 0.42f) }
    drawPath(head, tint, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawLine(tint, Offset(s * 0.16f, s * 0.86f), Offset(s * 0.84f, s * 0.86f), w, StrokeCap.Round)
}

private fun DrawScope.offlineGlyph(tint: Color) {
    val s = size.minDimension
    val stroke = Stroke(0.09f * s, cap = StrokeCap.Round)
    drawArc(tint, 220f, 100f, false, Offset(s * 0.08f, s * 0.2f), Size(s * 0.84f, s * 0.84f), style = stroke)
    drawArc(tint, 225f, 90f, false, Offset(s * 0.26f, s * 0.42f), Size(s * 0.48f, s * 0.48f), style = stroke)
    drawCircle(tint, s * 0.05f, Offset(s / 2, s * 0.82f))
    drawLine(tint, Offset(s * 0.15f, s * 0.15f), Offset(s * 0.85f, s * 0.85f), stroke.width, StrokeCap.Round)
}

private fun DrawScope.coneGlyph(tint: Color) {
    val u = size.minDimension / 24f
    val body = Path().apply {
        moveTo(10 * u, 4 * u)
        lineTo(14 * u, 4 * u)
        lineTo(18.5f * u, 19 * u)
        lineTo(5.5f * u, 19 * u)
        close()
    }
    drawPath(body, tint, style = Stroke(1.6f * u, join = StrokeJoin.Round))
    drawLine(tint, Offset(8.7f * u, 9.5f * u), Offset(15.3f * u, 9.5f * u), 1.6f * u, StrokeCap.Round)
    drawLine(tint, Offset(7.3f * u, 14.2f * u), Offset(16.7f * u, 14.2f * u), 1.6f * u, StrokeCap.Round)
    drawLine(tint, Offset(3 * u, 19 * u), Offset(21 * u, 19 * u), 1.6f * u, StrokeCap.Round)
}

/** The sessions' closure with the server's time, which ticks only while there is one to count down. */
@Composable
private fun rememberSessionsClosure(): Pair<Closure, Long>? {
    val closures by TeamBulletin.closures.collectAsStateWithLifecycle()
    val closure = closures["sessions"] ?: return null
    val now by produceState(TeamBulletin.now(), closure) {
        while (true) {
            value = TeamBulletin.now()
            delay(CLOSURE_TICK_MS)
        }
    }
    return if (closure.over(now)) null else closure to now
}

private const val CLOSURE_TICK_MS = 5_000L

private fun DrawScope.ticketGlyph(tint: Color) {
    val s = size.minDimension
    val u = s / 24f
    val outline = Path().apply {
        moveTo(3 * u, 8 * u)
        quadraticTo(5 * u, 8 * u, 5 * u, 6 * u)
        lineTo(19 * u, 6 * u)
        quadraticTo(19 * u, 8 * u, 21 * u, 8 * u)
        lineTo(21 * u, 16 * u)
        quadraticTo(19 * u, 16 * u, 19 * u, 18 * u)
        lineTo(5 * u, 18 * u)
        quadraticTo(5 * u, 16 * u, 3 * u, 16 * u)
        close()
    }
    drawPath(outline, tint, style = Stroke(1.6f * u, join = StrokeJoin.Round))
    drawLine(tint, Offset(9 * u, 6.5f * u), Offset(9 * u, 17.5f * u), 1.6f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * u, 2.2f * u)))
}

private val TicketShape = RoundedCornerShape(16.dp)
private val CORNER = 16.dp
private val TICKET_W = 232.dp
private val TICKET_H = 312.dp
private val ART_H = 146.dp
/** The Thor's top screen, where the proposal's coordinates were taken: a ticket from 70 to 382, its ring 63 to 389. */
private val BAND_PAD = 14.dp
private val PILL_H = 34.dp
private val QUERY_W = 124.dp
private val TITLE_PAD = 14.dp
/** The status box's own edge: the keys above line up with it on the right. */
private val TITLE_END = STATUS_BOX_EDGE
private val STATUS_EDGE = STATUS_BOX_EDGE
/** The dual hints' key caps, and the folded code pill, set the bottom row's height. */
private val HINTS_H = 30.dp
private val HINTS_EDGE = STATUS_BOX_EDGE
private val TEASER_H = 36.dp
/** The ring's band and glow past the ticket: kept free above and below it. */
private val RING_CLEAR = 14.dp
private val BAR_CLEAR = 26.dp
private val UPCOMING_H = 30.dp
private val PEEK_MIN = 26.dp
private const val MIN_SCALE = 0.6f
/** The row of planned games takes its share of the height below the rooms. */
private const val MEET_MIN_SCALE = 0.45f
/** The page's way in, [eu.emufii.app.ui.Beat.PAGE_IN] and its overlap, with a frame to spare. */
private const val COVER_AFTER_MS = 600L
private val RING_W = 6.dp
private val TICKET_LIFT = 16.dp
private val SWIPE = 44.dp
private val GLOW_W = 640.dp
private const val GLOW_H = 470f
private val NEAR = 215.5.dp
private val FAR = 183.dp
private const val SMALL = 0.72f
private const val DIM = 0.42f
private const val OFFLINE_DIM = 0.45f
private const val FAR_ALPHA = 0.55f
private const val LEFT_FADE = 0.6f
private const val COMPOSED = 3
private const val MAX_SHIFT = 1.5f
private const val MAX_PIPS = 8
private const val STUB_LIFT = 6f
private const val SLIDE_MS = 220
private const val SENT_MS = 160
private const val SETTLE_MS = 220
private const val LEAVE_MS = 160
private const val ARRIVE_MS = 200
private const val TURN_MS = 900
private const val BACKDROP_MS = 900
private val SCRIM: Color get() = themeColor("finder.tickets.scrim", 0xFF06050A)
private val ROOM_NIGHT: List<Color> get() = listOf(themeColor("finder.tickets.room-night-top", 0xFF15131D), themeColor("finder.tickets.room-night-middle", 0xFF0B0A10), themeColor("finder.tickets.room-night-bottom", 0xFF07060A))
private val ROOM_DAY: List<Color> get() = listOf(themeColor("finder.tickets.room-day-top", 0xFFF7F5F1), Day.floor, Day.floorLow)
private val INK3: Color get() = themeColor("finder.tickets.ink-tertiary", 0xFF6F6884)
private val HINT_INK: Color get() = themeColor("finder.tickets.hint-ink", 0xFF8A84A0)
private val CHIP_FILL: Color get() = themeColor("finder.tickets.chip-fill", 0xBD0C0A12)
private val NEUTRAL_GLOW: Color get() = themeColor("finder.tickets.neutral-glow", 0xFFA5ACC8)
private val OFFLINE_GLOW: Color get() = themeColor("finder.tickets.offline-glow", 0xFF9696A0)
private val COVER_ALIGN = BiasAlignment(0f, -0.4f)
private val GREYED = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.2f) })
private val GREY = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
