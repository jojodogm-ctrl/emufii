package eu.emufii.app.ui.screens.finder

import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.LocalOnGlass
import eu.emufii.app.ui.PageArt
import eu.emufii.app.ui.drawRim
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostPane
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.plateShadow
import eu.emufii.app.ui.rim
import eu.emufii.app.ui.rowsIn
import eu.emufii.app.ui.theme.themeColor

import eu.emufii.app.ui.sky.STATUS_BOX_EDGE
import eu.emufii.app.ui.sky.LocalShellPadding
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.BoxWithConstraints
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import eu.emufii.app.ui.screens.session.Tnum
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import eu.emufii.app.R
import eu.emufii.app.artwork.COVER_REQUEST_PX
import eu.emufii.app.artwork.rememberHeroArt
import eu.emufii.app.artwork.rememberTileArt
import eu.emufii.app.library.Console
import eu.emufii.app.network.RelayRegion
import eu.emufii.app.profile.playerDisplayName
import eu.emufii.app.session.SessionCodes
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.components.FlagBadge
import eu.emufii.app.ui.components.SignalBars
import eu.emufii.app.ui.components.UmdFace
import eu.emufii.app.ui.components.latencyColor
import eu.emufii.app.ui.components.regionName
import eu.emufii.app.ui.components.rememberPpssppReady
import eu.emufii.app.ui.components.rememberPs2Ready
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.CODE_LENGTH
import eu.emufii.app.ui.screens.library.FadeToLatest
import eu.emufii.app.ui.screens.library.KeyFace
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.ShelfRoom
import eu.emufii.app.ui.screens.library.WindowBleed
import eu.emufii.app.ui.screens.library.coverTone
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.screens.library.raisedInk
import eu.emufii.app.ui.screens.library.tintOver
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.typedKey
import eu.emufii.app.ui.sky.STATUS_BOX_HEIGHT
import eu.emufii.app.ui.sky.MenuRoom
import eu.emufii.app.ui.sky.PanelStatusBox
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.friends.GrowShape
import eu.emufii.app.ui.sky.friends.RING_AT
import eu.emufii.app.ui.sky.friends.RowHint
import eu.emufii.app.ui.sky.friends.touchOnly
import eu.emufii.app.ui.sky.ink
import eu.emufii.app.ui.sky.labelPlate
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.ErrorDark
import eu.emufii.app.ui.theme.ErrorLight
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Dual: the whole rear panel, the code and its keys on one plate and the room's game coming up out of the slot in it. */
@Composable
internal fun CounterPanel(state: FinderState) {
    val density = LocalDensity.current
    val found = state.match as? CodeMatch.Found
    val tone = roomTone(found?.room)
    val slot = rememberSlot(found?.room)
    val block = joinBlock(state)
    val jump = remember { CounterJump() }
    val lands = rememberLandings(state, jump, canJoin(state, block))
    var origin by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot().y }) {
        val floorY = origin + with(density) { FLOOR_Y.toPx() }
        val lipY = origin + with(density) { DESK_Y.toPx() }
        val room = rememberLayerBackdrop()
        PageArt(room)
        MenuRoom(SurfaceNames.PANEL, room) { ShelfRoom(tone, floorY, lipY, caseWidth = 0.dp, modifier = it) }
        PanelStatusBox()
        Box(Modifier.padding(start = 12.dp, top = 8.dp).height(28.dp).labelPlate(PillShape).padding(start = 6.dp, end = 12.dp), contentAlignment = Alignment.Center) {
            RowHint("▲", stringResource(R.string.counter_rooms))
        }
        Box(Modifier.align(Alignment.TopCenter).width(PANEL_W).fillMaxHeight()) {
            Spacer(Modifier.offset(DESK_X, DESK_TOP).size(DESK_W, DESK_H).glass(RoundedCornerShape(24.dp)))
            SlotLight(tone, lit = found != null)
            SlotWindow(slot, looking = state.match is CodeMatch.Looking, modifier = Modifier.offset(SLOT_X, SLOT_Y))
            Box(Modifier.offset(INFO_X, INFO_Y).size(INFO_W, INFO_H), contentAlignment = Alignment.BottomStart) {
                Box(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                    FadeToLatest(faceOf(state), Modifier.fillMaxWidth(), FACE_MS, sizeToLatest = true) { face -> InfoCard(state, face) }
                }
            }
            OnGlass {
                CodeBoxes(
                    state,
                    boxWidth = 46.dp, boxHeight = 50.dp, gap = 8.dp, fontSize = 26.sp,
                    modifier = Modifier.offset(BOXES_X, BOXES_Y).size(BOXES_W, BOXES_H)
                )
                Keypad(
                    state, jump,
                    keyHeight = 27.dp, gap = 6.dp,
                    firstPreferred = !state.loading && state.all.isEmpty(),
                    modifier = Modifier.offset(KEYPAD_X, KEYPAD_Y)
                )
                Row(
                    Modifier.offset(y = ACTIONS_Y).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                ) {
                    val context = LocalContext.current
                    ActionPill(
                        width = 140.dp,
                        label = stringResource(R.string.settings_entry_paste),
                        cap = "Select",
                        glyph = PasteGlyph,
                        enabled = !state.joining,
                        onClick = { pasteCode(context, state) }
                    )
                    ActionPill(
                        width = 116.dp,
                        label = stringResource(R.string.counter_erase),
                        cap = "B",
                        glyph = EraseGlyph,
                        enabled = state.code.isNotEmpty() && !state.joining,
                        preferred = lands.eraseNow,
                        renew = lands.erase,
                        onClick = { eraseOne(state) }
                    )
                    JoinPill(state, block, preferred = lands.joinNow, renew = lands.join)
                }
            }
        }
    }
}

/** One screen: the counter as a plate over the tickets while state.counterOpen; B on empty boxes closes it. */
@Composable
internal fun CounterPlate(state: FinderState, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val open = state.counterOpen
    val k = eu.emufii.app.ui.rememberPopupClock(open)
    val shown by remember { derivedStateOf { !k.gone } }
    if (!open && !shown) return
    val hold = remember { derivedStateOf { !state.counterOpen || !k.settled } }
    // The layer lasts until the plate has folded: switched off at once, its keys left the ring standing where the plate had been.
    NavLayer(onBack = onClose, modifier = modifier.fillMaxSize(), active = open || shown) {
        CounterKeys(state, dual = false, onClose = onClose)
        val block = joinBlock(state)
        val jump = remember { CounterJump() }
        val lands = rememberLandings(state, jump, canJoin(state, block))
        val context = LocalContext.current
        val frost = frost()
        val fill = frost?.face?.brush() ?: SolidColor(plateInk())
        val rim = rim(frost)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            WindowBleed {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = k.value * SCRIM; compositingStrategy = CompositingStrategy.ModulateAlpha }
                        .background(PopupTokens.veilInk)
                        .then(touchOnly(onClose))
                )
            }
            // A screen too short or narrow for it gets the plate drawn smaller, still centred above the bottom row.
            val page = LocalShellPadding.current
            val bottom = page.calculateBottomPadding() + STATUS_BOX_EDGE + STATUS_BOX_HEIGHT + PLATE_LIFT +
                // Upright, the folded counter stands above the status box (`TicketsPage`): the plate clears it too.
                if (eu.emufii.app.ui.sky.LocalSkyLayout.current.isCompact) STATUS_BOX_HEIGHT else 0.dp
            // Under the page's title row, which stays readable above the plate.
            val room = maxHeight - page.calculateTopPadding() - ticketsHead() - TITLE_GAP - bottom - PLATE_LIFT
            val scale = minOf(1f, room / PLATE_H, (maxWidth - PLATE_LIFT * 2) / PLATE_W).coerceAtLeast(MIN_PLATE_SCALE)
            val density = LocalDensity.current
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom)) {
                CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
                    Box(
                        Modifier
                            .size(PLATE_W, PLATE_H)
                            .counterTyping(state, dual = false)
                    ) {
                        Spacer(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    shape = GrowShape(k.grown, PILL_FROM.toPx(this), PLATE_CORNER, PILL_CORNER)
                                    clip = true
                                    alpha = k.plateLight
                                    compositingStrategy = CompositingStrategy.ModulateAlpha
                                    plateShadow(k.plateLight)
                                }
                                .frostPane(frost)
                                .drawBehind {
                                    drawRect(fill)
                                    drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.04f), 1f to Color.Transparent, endY = 50.dp.toPx()))
                                    if (rim != null) drawRim(rim, GrowShape(k.grown, PILL_FROM.toPx(this), PLATE_CORNER, PILL_CORNER).createOutline(size, layoutDirection, this))
                                }
                        )
                        CompositionLocalProvider(LocalNavHold provides hold, LocalOnGlass provides true) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val full = androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, size)
                                        rowsIn(androidx.compose.ui.geometry.lerp(PILL_FROM.toPx(this), full, k.grown), k.rowsLight)
                                    }
                            ) {
                                PlateHeader(state, onErase = { eraseOne(state) }, onPaste = { pasteCode(context, state) })
                                CodeBoxes(
                                    state,
                                    boxWidth = 40.dp, boxHeight = 46.dp, gap = 7.dp, fontSize = 23.sp,
                                    modifier = Modifier.offset(y = 64.dp).fillMaxWidth().height(46.dp)
                                )
                                Keypad(
                                    state, jump,
                                    keyHeight = 25.dp, gap = 5.dp,
                                    firstPreferred = true,
                                    modifier = Modifier.align(Alignment.TopCenter).offset(y = 124.dp)
                                )
                                Box(Modifier.align(Alignment.TopCenter).offset(y = 255.dp)) {
                                    JoinPill(state, block, preferred = canJoin(state, block), renew = lands.join)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * B, X, Select and Start while the counter holds the cursor: on the page's layer for the rear panel (its own layer is
 * never asked), inside the plate's layer on one screen, where [CounterPlate] calls it itself.
 */
@Composable
internal fun CounterKeys(state: FinderState, dual: Boolean, onClose: () -> Unit) {
    val here = if (dual) Nav.onPanel else state.counterOpen
    val context = LocalContext.current
    val joinable = canJoin(state, joinBlock(state))
    val typed = state.code.isNotEmpty()
    NavBack(enabled = here && typed) { eraseOne(state) }
    BackHandler(enabled = here && typed) { eraseOne(state) }
    if (!dual) {
        NavBack(enabled = here && !typed) { onClose() }
        BackHandler(enabled = here && !typed) { onClose() }
    }
    NavShortcut(NavKey.X, enabled = here && typed && !state.joining, priority = 2) { state.onCodeChange("") }
    NavShortcut(NavKey.Select, enabled = here && !state.joining, priority = 2) { pasteCode(context, state) }
    NavShortcut(NavKey.Start, enabled = here && joinable, priority = 2) { state.onJoin() }
}

/** A hardware keyboard types into the boxes while the counter holds the cursor; the panel's window never takes keys. */
internal fun Modifier.counterTyping(state: FinderState, dual: Boolean): Modifier = onPreviewKeyEvent { event ->
    val here = if (dual) Nav.onPanel else state.counterOpen
    here && typedKey(event, { typeChar(state, it) }, { eraseOne(state) })
}

private fun fits(code: String, c: Char): Boolean =
    code.length < CODE_LENGTH && (if (code.length < CODE_SPLIT) c in CODE_LETTERS else c in CODE_DIGITS)

private fun typeChar(state: FinderState, c: Char) {
    if (!state.joining && fits(state.code, c)) state.onCodeChange(state.code + c)
}

private fun eraseOne(state: FinderState) {
    if (!state.joining && state.code.isNotEmpty()) state.onCodeChange(state.code.dropLast(1))
}

private fun pasteCode(context: Context, state: FinderState) {
    if (state.joining) return
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val text = runCatching { clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() }
        .getOrNull() ?: return
    val code = buildString { for (c in SessionCodes.normalize(text)) if (fits(toString(), c)) append(c) }
    if (code.isNotEmpty()) state.onCodeChange(code)
}

private fun canJoin(state: FinderState, block: String?): Boolean =
    state.match is CodeMatch.Found && block == null && !state.joining

@Composable
private fun joinBlock(state: FinderState): String? {
    val ps2Ready = rememberPs2Ready()
    val pspReady = rememberPpssppReady()
    val room = (state.match as? CodeMatch.Found)?.room
    val context = LocalContext.current
    val status = room?.session?.let { session ->
        val admitted = eu.emufii.app.ds.DsCatalog.enabled &&
            session.ds?.let { spec -> eu.emufii.app.ds.DsCatalog.validate(context, spec) &&
                if (spec.mode == eu.emufii.app.ds.DsTier.SILVER) eu.emufii.dsnemul.DsNemulRuntime.supported
                else eu.emufii.dshle.DsHleRuntime.supported } == true
        eu.emufii.app.ds.DsJoinPolicy.finderStatus(session, admitted)
    }
    return when {
        state.offline || state.match is CodeMatch.Offline -> stringResource(R.string.relay_offline)
        room == null -> null
        status == eu.emufii.app.ds.FinderJoinStatus.INCOMPATIBLE -> stringResource(R.string.ds_hle_incompatible)
        // Every copy of the game read, none the host's: the room would refuse it. Not yet read is no refusal.
        room.fit == eu.emufii.app.library.CopyFit.DIFFERS -> stringResource(R.string.finder_copy_needed)
        room.console == Console.PS2 && !ps2Ready -> stringResource(R.string.finder_ps2_profile)
        room.console == Console.PSP && !pspReady -> stringResource(R.string.finder_ppsspp_setup)
        status == eu.emufii.app.ds.FinderJoinStatus.STARTING -> stringResource(R.string.finder_starting)
        else -> null
    }
}

@Composable
private fun roomTone(room: FinderRoom?): Color? = room?.rom?.let { coverTone(it) }

@Stable
private class CounterJump {
    var col by mutableIntStateOf(-1)
    var token by mutableIntStateOf(0)

    fun at(column: Int) {
        col = column
        token++
    }
}

/**
 * Where the cursor is sent: Join once a room answers the code, Erase when nothing does, the digit row after the third
 * letter. Each token renews its stop, so `Nav.land` finds it among the new ones; the token is kept afterwards, so the
 * stop is not rebuilt (and the cursor not dropped) when the match goes away.
 */
private class CounterLandings {
    var join: Any? = null
    var erase: Any? = null
    var joinNow = false
    var eraseNow = false
}

@Composable
private fun rememberLandings(state: FinderState, jump: CounterJump, joinable: Boolean): CounterLandings {
    val joinKey = if (joinable) listOf(state.presentTick, state.code) else null
    val eraseKey = if (state.match is CodeMatch.Nobody) listOf(state.presentTick, state.code) else null
    val seen = remember { arrayOf(joinKey, eraseKey, jump.token) }
    val lands = remember { CounterLandings() }
    var land = false
    if (joinKey != null && joinKey != seen[0]) {
        seen[0] = joinKey
        lands.join = joinKey
        land = true
    }
    if (eraseKey != null && eraseKey != seen[1]) {
        seen[1] = eraseKey
        lands.erase = eraseKey
        land = true
    }
    if (jump.token != seen[2]) {
        seen[2] = jump.token
        land = true
    }
    lands.joinNow = joinKey != null && joinKey == lands.join
    lands.eraseNow = eraseKey != null && eraseKey == lands.erase
    if (land) Nav.land()
    return lands
}

@Stable
private class CounterSlot(start: FinderRoom?) {
    var room by mutableStateOf(start)
    val rise = Animatable(if (start != null) 1f else 0f)
}

/** The media in the slot: the last room found stays drawn while it sinks, and a new one rises only once the old is in. */
@Composable
private fun rememberSlot(found: FinderRoom?): CounterSlot {
    val slot = remember { CounterSlot(found) }
    val moving = rememberAnimationsEnabled()
    SideEffect {
        if (found != null && slot.room?.session?.code == found.session.code) slot.room = found
    }
    LaunchedEffect(found?.session?.code) {
        val sink = tween<Float>(SINK_MS, easing = FastOutLinearInEasing)
        if (found == null || slot.room?.session?.code != found.session.code) {
            if (moving) slot.rise.animateTo(0f, sink) else slot.rise.snapTo(0f)
        }
        if (found == null) return@LaunchedEffect
        slot.room = found
        if (moving) slot.rise.animateTo(1f, tween(RISE_MS, easing = LinearOutSlowInEasing)) else slot.rise.snapTo(1f)
    }
    return slot
}

/** The cone over the slot and its pool on the desk, in the cover's tone; neutral and dimmer while the slot is empty. */
@Composable
private fun SlotLight(tone: Color?, lit: Boolean) {
    val colour = animateColorAsState(tone ?: NEUTRAL_LIGHT, tween(RISE_MS), label = "slot-tone")
    val strength = animateFloatAsState(if (lit) 1f else 0.55f, tween(RISE_MS), label = "slot-light")
    val dark = LocalEmufiiDarkTheme.current
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(DESK_Y + 60.dp)
            .drawBehind {
                val c = colour.value
                val s = strength.value * if (dark) 1f else 0.6f
                val centre = Offset(SLOT_X.toPx() + SLOT_W.toPx() / 2f, 104.dp.toPx())
                val radius = 150.dp.toPx()
                scale(0.96f, 1f, pivot = centre) {
                    drawCircle(
                        Brush.radialGradient(
                            0f to c.copy(alpha = 0.42f * s), 0.6f to c.copy(alpha = 0.12f * s), 0.85f to Color.Transparent,
                            center = centre, radius = radius
                        ),
                        radius = radius, center = centre
                    )
                }
                val pool = Offset(centre.x, DESK_Y.toPx())
                val reach = 180.dp.toPx()
                scale(1f, 0.4f, pivot = pool) {
                    drawCircle(
                        Brush.radialGradient(0f to c.copy(alpha = 0.22f * s), 1f to Color.Transparent, center = pool, radius = reach),
                        radius = reach, center = pool
                    )
                }
                drawRoundRect(
                    Color.Black.copy(alpha = if (dark) 0.7f else 0.35f),
                    topLeft = Offset(SLIT_X.toPx(), DESK_Y.toPx() - 3.dp.toPx()),
                    size = Size(SLIT_W.toPx(), 7.dp.toPx()),
                    cornerRadius = CornerRadius(3.5.dp.toPx())
                )
            }
    )
}

/** The window over the slot: a fixed clip at the counter's edge, the media rising out of it. Nothing in it takes the cursor. */
@Composable
private fun SlotWindow(slot: CounterSlot, looking: Boolean, modifier: Modifier) {
    val ghost = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.11f)
    Box(modifier.size(SLOT_W, SLOT_H).clipToBounds()) {
        Spacer(
            Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 6.dp)
                .size(74.dp, 104.dp)
                .graphicsLayer { alpha = 1f - slot.rise.value }
                .drawBehind {
                    drawRoundRect(
                        ghost,
                        cornerRadius = CornerRadius(7.dp.toPx()),
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
                    )
                }
        )
        if (looking) SlotBreath()
        val room = slot.room
        if (room != null) {
            val tone = roomTone(room) ?: NEUTRAL_LIGHT
            Spacer(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(50.dp)
                    .graphicsLayer { alpha = slot.rise.value }
                    .drawBehind {
                        val foot = Offset(size.width / 2f, size.height + 20.dp.toPx())
                        drawCircle(
                            Brush.radialGradient(0f to tone.copy(alpha = 0.45f), 1f to Color.Transparent, center = foot, radius = size.width / 2f),
                            radius = size.width / 2f, center = foot
                        )
                    }
            )
            key(room.session.code) {
                val shape = mediaSize(room.console)
                MediaArt(
                    room,
                    shape,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .offset(y = 6.dp)
                        .graphicsLayer { translationY = (1f - slot.rise.value) * (shape.height + 8.dp).toPx() }
                )
            }
        }
    }
}

/** While the code is looked up: a thin glow breathing in the slot, alpha only. */
@Composable
private fun SlotBreath() {
    val accent = accentUi()
    val breath = rememberInfiniteTransition(label = "slot-breath")
    val a = breath.animateFloat(0.15f, 0.7f, infiniteRepeatable(tween(BREATH_MS, easing = LinearEasing), RepeatMode.Reverse), label = "slot-breath-a")
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = a.value }
            .drawBehind {
                val foot = Offset(size.width / 2f, size.height)
                scale(1f, 0.35f, pivot = foot) {
                    drawCircle(
                        Brush.radialGradient(0f to accent.copy(alpha = 0.6f), 1f to Color.Transparent, center = foot, radius = size.width * 0.5f),
                        radius = size.width * 0.5f, center = foot
                    )
                }
            }
    )
}

private class CounterMedia(val width: Dp, val height: Dp, val disc: Boolean)

private fun mediaSize(console: Console?, height: Dp = 104.dp): CounterMedia = when (console) {
    Console.PS2, Console.GAMECUBE, Console.WII, Console.PSP -> CounterMedia(height * 0.96f, height * 0.96f, disc = true)
    Console.DS, Console.THREE_DS -> CounterMedia(height * 0.85f, height * 0.8f, disc = false)
    else -> CounterMedia(height * 0.71f, height, disc = false)
}

@Composable
private fun MediaArt(room: FinderRoom, shape: CounterMedia, modifier: Modifier = Modifier) {
    val cover = room.rom?.let { rememberTileArt(it).value.model } ?: rememberHeroArt(room.session.romTitle, room.console).value
    val title = room.session.romTitle ?: room.session.code
    if (room.console == Console.PSP) UmdFace(modifier.size(shape.width, shape.height)) {
        CoverImage(cover, title, Modifier.fillMaxSize())
    } else if (shape.disc) DiscArt(cover, title, shape.width, modifier) else CardArt(cover, title, shape, modifier)
}

@Composable
private fun CoverImage(model: Any?, title: String, modifier: Modifier) {
    if (model == null) {
        Box(modifier.background(themeColor("finder.counter.background", 0xFFECE9F1)), contentAlignment = Alignment.Center) {
            Text(
                title,
                color = themeColor("finder.counter.cover-title", 0xFF221B26),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(4.dp)
            )
        }
        return
    }
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(model).size(COVER_REQUEST_PX).build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}

/** `.cart.sw`: a dark shell with its top-right corner cut, the cover on its label, a ridge at its foot. */
private val CardShell = GenericShape { size, _ ->
    val r = size.width * 0.095f
    moveTo(0f, r)
    quadraticTo(0f, 0f, r, 0f)
    lineTo(size.width * 0.8f, 0f)
    lineTo(size.width, size.height * 0.1f)
    lineTo(size.width, size.height - r)
    quadraticTo(size.width, size.height, size.width - r, size.height)
    lineTo(r, size.height)
    quadraticTo(0f, size.height, 0f, size.height - r)
    close()
}

@Composable
private fun CardArt(cover: Any?, title: String, shape: CounterMedia, modifier: Modifier) {
    Box(
        modifier
            .size(shape.width, shape.height)
            .shadow(6.dp, CardShell, clip = false, ambientColor = eu.emufii.app.ui.theme.ShadowTone.ambient, spotColor = eu.emufii.app.ui.theme.ShadowTone.spot)
            .clip(CardShell)
            .background(Brush.verticalGradient(listOf(themeColor("finder.counter.card-art-top", 0xFF3B3A42), themeColor("finder.counter.card-art-bottom", 0xFF26252C))))
            .drawWithContent {
                drawContent()
                drawLine(Color.White.copy(alpha = 0.12f), Offset(0f, 0.5f), Offset(size.width * 0.8f, 0.5f), 1.dp.toPx())
                val ridge = 4.dp.toPx() * size.height / 104.dp.toPx()
                drawRoundRect(
                    Color.White.copy(alpha = 0.07f),
                    topLeft = Offset(size.width * 0.135f, size.height - size.height * 0.067f - ridge),
                    size = Size(size.width * 0.73f, ridge),
                    cornerRadius = CornerRadius(ridge / 2f)
                )
            }
    ) {
        CoverImage(
            cover,
            title,
            Modifier
                .padding(start = shape.width * 0.081f, top = shape.height * 0.067f)
                .size(shape.width * 0.838f, shape.height * 0.69f)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}

@Composable
private fun DiscArt(cover: Any?, title: String, diameter: Dp, modifier: Modifier) {
    Box(
        modifier
            .size(diameter)
            .shadow(6.dp, CircleShape, clip = false, ambientColor = eu.emufii.app.ui.theme.ShadowTone.ambient, spotColor = eu.emufii.app.ui.theme.ShadowTone.spot)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .clip(CircleShape)
            .background(Brush.radialGradient(0f to themeColor("finder.counter.disc-shine-1", 0xFFDDDDDD), 0.3f to themeColor("finder.counter.disc-shine-2", 0xFFBBBBBB), 0.7f to themeColor("finder.counter.disc-shine-3", 0xFFEEEEEE), 1f to themeColor("finder.counter.disc-shine-4", 0xFFCCCCCC)))
            .drawWithContent {
                drawContent()
                val centre = Offset(size.width / 2f, size.height / 2f)
                val hub = size.minDimension * 0.15f
                drawCircle(
                    Brush.radialGradient(
                        0f to themeColor("finder.counter.disc-hole", 0xFF0B0A10), 0.34f to themeColor("finder.counter.disc-hole", 0xFF0B0A10), 0.36f to themeColor("finder.counter.disc-hub", 0xE6E6E6EB),
                        0.62f to themeColor("finder.counter.disc-hub", 0xE6E6E6EB), 0.64f to themeColor("finder.counter.disc-hub-edge", 0x40FFFFFF), 1f to themeColor("finder.counter.disc-hub-edge", 0x40FFFFFF),
                        center = centre, radius = hub
                    ),
                    radius = hub, center = centre
                )
            }
    ) {
        CoverImage(cover, title, Modifier.fillMaxSize().clip(CircleShape))
    }
}

private sealed interface CounterFace {
    data object Idle : CounterFace
    data object Looking : CounterFace
    data object Nobody : CounterFace
    data object Offline : CounterFace

    /** Equal by room and privacy only: the coordinator's detail arriving later fades its line in, not the whole card. */
    class Room(val found: CodeMatch.Found) : CounterFace {
        override fun equals(other: Any?): Boolean =
            other is Room && other.found.room.session.code == found.room.session.code && other.found.private == found.private

        override fun hashCode(): Int = found.room.session.code.hashCode() * 31 + found.private.hashCode()
    }
}

private fun faceOf(state: FinderState): CounterFace {
    val match = state.match
    return when {
        match is CodeMatch.Found -> CounterFace.Room(match)
        state.offline || match is CodeMatch.Offline -> CounterFace.Offline
        match is CodeMatch.Nobody -> CounterFace.Nobody
        match is CodeMatch.Looking -> CounterFace.Looking
        else -> CounterFace.Idle
    }
}

private enum class CounterKickerTone { Plain, Live, Bad }

private class CounterCardText(val kicker: String, val tone: CounterKickerTone, val title: String, val body: String?)

@Composable
private fun cardText(state: FinderState, face: CounterFace): CounterCardText = when (face) {
    CounterFace.Idle -> {
        val len = state.code.length
        CounterCardText(
            kicker = when {
                len == 0 || len >= CODE_LENGTH -> stringResource(R.string.sessions_join_code)
                len < CODE_SPLIT -> pluralStringResource(R.plurals.counter_letters_left, CODE_SPLIT - len, CODE_SPLIT - len)
                else -> pluralStringResource(R.plurals.counter_digits_left, CODE_LENGTH - len, CODE_LENGTH - len)
            },
            tone = CounterKickerTone.Plain,
            title = stringResource(R.string.counter_idle_title),
            body = stringResource(if (len >= CODE_SPLIT) R.string.counter_letters_done else R.string.counter_idle_body)
        )
    }
    CounterFace.Looking -> CounterCardText(stringResource(R.string.counter_looking), CounterKickerTone.Plain, spacedCode(state.code), null)
    CounterFace.Nobody -> CounterCardText(
        stringResource(R.string.counter_nobody_kicker), CounterKickerTone.Bad,
        stringResource(R.string.counter_nobody_title), stringResource(R.string.counter_nobody_body)
    )
    CounterFace.Offline -> CounterCardText(
        stringResource(R.string.counter_offline_kicker), CounterKickerTone.Bad,
        stringResource(R.string.counter_offline_title), stringResource(R.string.counter_offline_body)
    )
    is CounterFace.Room -> {
        val room = face.found.room
        val host = hostOf(room)
        CounterCardText(
            kicker = when {
                face.found.private -> stringResource(R.string.counter_kicker_private, host)
                room.friend -> stringResource(R.string.counter_kicker_friend, host)
                else -> stringResource(R.string.counter_kicker_open, ageLabel(room.session.ageSeconds))
            },
            tone = if (face.found.private || room.friend) CounterKickerTone.Live else CounterKickerTone.Plain,
            title = room.session.romTitle ?: stringResource(R.string.finder_unknown_game),
            body = null
        )
    }
}

private fun spacedCode(code: String): String = if (code.length > CODE_SPLIT) code.take(CODE_SPLIT) + "‑" + code.drop(CODE_SPLIT) else code

@Composable
private fun InfoCard(state: FinderState, face: CounterFace) {
    val text = cardText(state, face)
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Kicker(text.kicker, text.tone)
        Text(
            text.title,
            fontSize = 20.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-0.015).em,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (face is CounterFace.Room) {
            val found = (state.match as? CodeMatch.Found)?.takeIf { it.room.session.code == face.found.room.session.code } ?: face.found
            RoomFacts(state, found)
        } else if (text.body != null) {
            Text(text.body, fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Console, host, players, then the region; under it the library line and the ping. Region and ping fade in where they go, moving nothing. */
@Composable
private fun RoomFacts(state: FinderState, found: CodeMatch.Found) {
    val room = found.room
    val dark = LocalEmufiiDarkTheme.current
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val region = found.detail?.region
    val rtt = state.rtt(region)
    val regionIn = animateFloatAsState(if (region != null) 1f else 0f, tween(FACE_MS), label = "facts-region")
    val pingIn = animateFloatAsState(if (rtt != null) 1f else 0f, tween(FACE_MS), label = "facts-ping")
    val style = Tnum.copy(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = secondary)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        room.console?.let {
            Text(it.label, style = style.copy(color = ink, fontWeight = FontWeight.ExtraBold), maxLines = 1)
            FactDot()
        }
        Text(hostOf(room), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 96.dp))
        FactDot()
        Text(playersLabel(room.session.players), style = style, maxLines = 1)
        if (region != null) {
            Row(
                Modifier.weight(1f, fill = false).graphicsLayer { alpha = regionIn.value },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FactDot()
                FlagBadge(region, 16.dp, 11.dp)
                Text(regionName(RelayRegion(region, "", "")), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val good = room.rom != null && room.fit != eu.emufii.app.library.CopyFit.DIFFERS &&
            room.fit != eu.emufii.app.library.CopyFit.UNKNOWN
        Text(
            stringResource(when {
                room.rom == null -> R.string.counter_not_in_library
                room.fit == eu.emufii.app.library.CopyFit.SAME -> R.string.counter_copy_same
                room.fit == eu.emufii.app.library.CopyFit.DIFFERS -> R.string.counter_copy_differs
                room.fit == eu.emufii.app.library.CopyFit.UNKNOWN -> R.string.counter_copy_checking
                else -> R.string.social_in_library
            }),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (good) (if (dark) GoodDark else GoodLight) else secondary.copy(alpha = 0.75f),
            maxLines = 1
        )
        if (rtt != null) {
            Row(
                Modifier.graphicsLayer { alpha = pingIn.value },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FactDot()
                SignalBars(rtt)
                Text(
                    stringResource(R.string.relay_rtt, rtt.roundToInt()),
                    style = style.copy(color = latencyColor(rtt, dark), fontWeight = FontWeight.ExtraBold),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FactDot() {
    Text("·", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
}

@Composable
private fun Kicker(text: String, tone: CounterKickerTone, modifier: Modifier = Modifier) {
    val dark = LocalEmufiiDarkTheme.current
    val color = when (tone) {
        CounterKickerTone.Plain -> MaterialTheme.colorScheme.onSurfaceVariant
        CounterKickerTone.Live -> SkyTone.Coral.ink()
        CounterKickerTone.Bad -> if (dark) ErrorDark else ErrorLight
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (tone == CounterKickerTone.Live) {
            Box(
                Modifier
                    .size(12.dp)
                    .drawBehind {
                        drawCircle(color.copy(alpha = 0.18f), radius = 6.dp.toPx())
                        drawCircle(color, radius = 3.dp.toPx())
                    }
            )
        }
        Text(
            text.uppercase(),
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.1.em,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** The plate's head: the card's kicker and title, the media left of them once a room answers, Erase and Paste as hints. */
@Composable
private fun PlateHeader(state: FinderState, onErase: () -> Unit, onPaste: () -> Unit) {
    val face = faceOf(state)
    val found = (face as? CounterFace.Room)?.found
    val slot = rememberSlot(found?.room)
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp).fillMaxWidth().height(46.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(32.dp, 40.dp), contentAlignment = Alignment.Center) {
            slot.room?.let { room ->
                key(room.session.code) {
                    val shape = mediaSize(room.console, 40.dp)
                    MediaArt(
                        room,
                        shape,
                        Modifier.graphicsLayer {
                            val r = slot.rise.value
                            alpha = r
                            scaleX = 0.8f + 0.2f * r
                            scaleY = scaleX
                        }
                    )
                }
            }
        }
        FadeToLatest(face, Modifier.weight(1f), FACE_MS) { shown ->
            val text = cardText(state, shown)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Kicker(text.kicker, text.tone, Modifier.weight(1f, fill = false))
                    val region = (state.match as? CodeMatch.Found)?.takeIf { shown is CounterFace.Room }?.detail?.region
                    if (region != null) PlatePing(state, region)
                }
                Text(
                    text.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(touchOnly(onErase)) { RowHint("B", stringResource(R.string.counter_erase)) }
        Box(touchOnly(onPaste)) { RowHint("Select", stringResource(R.string.settings_entry_paste)) }
    }
}

@Composable
private fun PlatePing(state: FinderState, region: String) {
    val dark = LocalEmufiiDarkTheme.current
    val rtt = state.rtt(region)
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(FACE_MS)) }
    Row(
        Modifier.graphicsLayer { alpha = shown.value },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FlagBadge(region, 16.dp, 11.dp)
        if (rtt != null) {
            Text(
                stringResource(R.string.relay_rtt, rtt.roundToInt()),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = latencyColor(rtt, dark),
                maxLines = 1
            )
        }
    }
}

/** Per box: the fall of a presented code and the pop of a typed character, read at draw time only. */
private class CounterBoxMotion(var code: String, var tick: Int) {
    val fall = List(CODE_LENGTH) { mutableFloatStateOf(1f) }
    val pop = List(CODE_LENGTH) { mutableFloatStateOf(1f) }
    val jobs = arrayOfNulls<Job>(CODE_LENGTH)
}

@Composable
private fun CodeBoxes(state: FinderState, boxWidth: Dp, boxHeight: Dp, gap: Dp, fontSize: TextUnit, modifier: Modifier) {
    val code = state.code
    val tick = state.presentTick
    val motion = remember { CounterBoxMotion(code, tick) }
    val scope = rememberCoroutineScope()
    val moving = rememberAnimationsEnabled()
    SideEffect {
        if (code == motion.code && tick == motion.tick) return@SideEffect
        val before = motion.code
        val presented = tick != motion.tick
        motion.code = code
        motion.tick = tick
        if (!moving) return@SideEffect
        for (i in code.indices) {
            if (!presented && before.getOrNull(i) == code[i]) continue
            motion.jobs[i]?.cancel()
            val value = if (presented) motion.fall[i] else motion.pop[i]
            (if (presented) motion.pop[i] else motion.fall[i]).floatValue = 1f
            // Hidden in this frame already: the launch below only starts on the next one.
            value.floatValue = 0f
            motion.jobs[i] = scope.launch {
                if (presented) delay(i * FALL_STAGGER_MS)
                animate(0f, 1f, animationSpec = tween(if (presented) FALL_MS else POP_MS, easing = if (presented) LightSpring else LinearOutSlowInEasing)) { v, _ ->
                    value.floatValue = v
                }
            }
        }
    }

    val nobody = state.match is CodeMatch.Nobody
    val shakeKey = if (nobody) listOf(tick, code) else null
    val shake = remember { Animatable(0f) }
    val shookFor = remember { arrayOf(shakeKey) }
    LaunchedEffect(shakeKey) {
        if (shakeKey == null || shakeKey == shookFor[0]) return@LaunchedEffect
        shookFor[0] = shakeKey
        if (!moving) return@LaunchedEffect
        shake.snapTo(0f)
        shake.animateTo(0f, keyframes {
            durationMillis = SHAKE_MS
            4f at 40
            -4f at 80
            4f at 120
            -4f at 160
            4f at 200
        })
    }

    val dark = LocalEmufiiDarkTheme.current
    val ink = if (nobody) (if (dark) ErrorDark else ErrorLight) else MaterialTheme.colorScheme.onSurface
    val well = wellInk()
    val accent = accentUi()
    val caretAt = if (code.length < CODE_LENGTH && !nobody) code.length else -1
    Box(
        modifier.graphicsLayer { translationX = shake.value * density },
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
            repeat(CODE_LENGTH) { i ->
                if (i == CODE_SPLIT) {
                    Box(
                        Modifier
                            .padding(horizontal = 4.dp)
                            .size(12.dp, 3.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f), PillShape)
                    )
                }
                Box(
                    Modifier
                        .size(boxWidth, boxHeight)
                        .drawBehind {
                            val corner = CornerRadius(10.dp.toPx())
                            drawRoundRect(well, cornerRadius = corner)
                            drawRoundRect(
                                Brush.verticalGradient(0f to Color.Black.copy(alpha = if (dark) 0.45f else 0.12f), 1f to Color.Transparent, endY = 6.dp.toPx()),
                                cornerRadius = corner
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val ch = code.getOrNull(i)
                    if (ch != null) {
                        val fall = motion.fall[i]
                        val pop = motion.pop[i]
                        Text(
                            ch.toString(),
                            fontSize = fontSize,
                            fontWeight = FontWeight.Black,
                            color = ink,
                            style = Tnum,
                            maxLines = 1,
                            modifier = Modifier.graphicsLayer {
                                val f = fall.floatValue
                                val p = pop.floatValue
                                alpha = minOf(f, p).coerceIn(0f, 1f)
                                translationY = (1f - f) * -FALL_FROM.toPx()
                                val s = 1.2f - 0.2f * p
                                scaleX = s
                                scaleY = s
                            }
                        )
                    } else if (i == caretAt) {
                        Caret(accent, boxHeight * 0.52f)
                    }
                }
            }
        }
    }
}

@Composable
private fun Caret(color: Color, height: Dp) {
    val a = eu.emufii.app.ui.rememberHalfRateWave(CARET_MS)
    Box(
        Modifier
            .size(3.dp, height)
            .graphicsLayer { alpha = 1f - 0.85f * a.value }
            .background(color, RoundedCornerShape(2.dp))
    )
}

private val KEY_ROWS = listOf(CODE_LETTERS.substring(0, 8), CODE_LETTERS.substring(8, 16), CODE_LETTERS.substring(16, 24), CODE_DIGITS)

/** The 32 characters a code can hold: the letters lit for the first three boxes, the digits for the last three. Nothing moves. */
@Composable
private fun Keypad(state: FinderState, jump: CounterJump, keyHeight: Dp, gap: Dp, firstPreferred: Boolean, modifier: Modifier) {
    val len = state.code.length
    val lettersLit = len < CODE_SPLIT && !state.joining
    val digitsLit = len in CODE_SPLIT until CODE_LENGTH && !state.joining
    val lettersGlow = animateFloatAsState(if (lettersLit) 1f else 0f, tween(LIT_MS), label = "keys-letters")
    val digitsGlow = animateFloatAsState(if (digitsLit) 1f else 0f, tween(LIT_MS), label = "keys-digits")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        KEY_ROWS.forEachIndexed { r, row ->
            val digits = r == KEY_ROWS.lastIndex
            val lit = if (digits) digitsLit else lettersLit
            val glow = if (digits) digitsGlow else lettersGlow
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEachIndexed { c, ch ->
                    val first = c == 0 && (if (digits) digitsLit else lettersLit && r == 0)
                    val jumped = digits && c == jump.col && jump.token > 0
                    PadKey(
                        ch,
                        lit = lit,
                        glow = glow,
                        height = keyHeight,
                        preferred = (firstPreferred && first) || (jumped && len == CODE_SPLIT),
                        renew = if (jumped) jump.token else null,
                        onClick = {
                            if (fits(state.code, ch) && !state.joining) {
                                if (!digits && state.code.length == CODE_SPLIT - 1) jump.at(c)
                                typeChar(state, ch)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PadKey(ch: Char, lit: Boolean, glow: State<Float>, height: Dp, preferred: Boolean, renew: Any?, onClick: () -> Unit) {
    val dark = LocalEmufiiDarkTheme.current
    // On the frosted plate the keys are tints, as the wells are.
    val glass = if (frost() != null) plateInk() else null
    val well = wellInk(onGlass = false)
    // By day a white key on the white plate has no edge: there the keys are wells, as the code boxes are.
    val on = (if (dark) themeColor("finder.counter.pad-key-lit-dark", 0xFF1C1925) else well)
        .let { if (glass != null) it.tintOver(glass) else it }
    val off = (if (dark) themeColor("finder.counter.pad-key-dark", 0xFF15131C) else well.copy(alpha = 0.45f).compositeOver(Color.White))
        .let { if (glass != null) it.tintOver(glass) else it }
    val shape = KeyShape
    Box(
        Modifier
            .size(KEY_W, height)
            .counterTap(shape, enabled = lit, preferred = preferred, renew = renew, onClick = onClick)
            .drawBehind {
                val g = glow.value
                drawRect(lerp(off, on, g))
                drawRect(Color.White.copy(alpha = 0.035f * g), size = Size(size.width, 1.dp.toPx()))
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            ch.toString(),
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.graphicsLayer { alpha = UNLIT + (1f - UNLIT) * glow.value }
        )
    }
}

/** Join, at a fixed width: the room's host, "Joining…", what blocks it or "Offline" take the label's place, never more room. */
@Composable
private fun JoinPill(state: FinderState, block: String?, preferred: Boolean, renew: Any?) {
    val found = state.match as? CodeMatch.Found
    val live = canJoin(state, block)
    val label = when {
        state.joining -> stringResource(R.string.sessions_joining)
        block != null -> block
        found != null && found.room.friend -> stringResource(R.string.sessions_join_host, hostOf(found.room))
        else -> stringResource(R.string.join_action)
    }
    ActionPill(
        width = 196.dp,
        label = label,
        cap = "Start",
        glyph = PlayGlyph,
        enabled = live,
        accent = live,
        preferred = preferred,
        renew = renew,
        onClick = { if (canJoin(state, block)) state.onJoin() }
    )
}

@Composable
private fun ActionPill(
    width: Dp,
    label: String,
    cap: String,
    glyph: DrawScope.(Color) -> Unit,
    enabled: Boolean,
    onClick: () -> Unit,
    accent: Boolean = false,
    preferred: Boolean = false,
    renew: Any? = null,
) {
    val dark = LocalEmufiiDarkTheme.current
    val glass = frost() != null
    val plain = when {
        glass -> raisedInk()
        dark -> themeColor("finder.counter.key-plain-dark", 0xFF2A2638)
        else -> Color.White
    }
    val dim = when {
        glass -> wellInk()
        dark -> themeColor("finder.counter.key-dim-dark", 0xFF211E2C)
        else -> themeColor("finder.counter.key-dim-light", 0xFFEDEAE4)
    }
    val fill by animateColorAsState(
        when {
            accent -> accentUi()
            enabled -> plain
            else -> dim
        },
        tween(LIT_MS), label = "pill-fill"
    )
    val ink = when {
        accent -> onAccentUi()
        enabled -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    }
    Row(
        Modifier
            .width(width)
            .height(ACTION_H)
            .counterTap(PillShape, enabled = enabled, preferred = preferred, renew = renew, onClick = onClick)
            .drawBehind { drawRect(fill) }
            .padding(start = 11.dp, end = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Canvas(Modifier.size(15.dp).graphicsLayer { alpha = if (enabled || accent) 1f else 0.7f }) { glyph(ink) }
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        KeyFace(
            cap,
            20.dp,
            if (accent) ink.copy(alpha = 0.18f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
            if (accent) ink else MaterialTheme.colorScheme.onSurfaceVariant,
            10.5.sp
        )
    }
}

/** A stop that keeps its exact size (no 48 dp floor) and can be renewed for a landing: the keys and the three actions. */
@Composable
private fun Modifier.counterTap(shape: Shape, enabled: Boolean, preferred: Boolean, renew: Any?, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val sink = animateFloatAsState(if (pressed) 1f else 0f, Motion.press(), label = "counter-press")
    val panel = LocalNavLayer.current?.panelOf != null
    return this
        .graphicsLayer {
            val s = 1f - PRESS_DROP * sink.value
            scaleX = s
            scaleY = s
        }
        .navTarget(
            preferred = preferred,
            enabled = enabled,
            shape = shape,
            renew = renew,
            onActivate = if (panel) onClick else null,
        )
        .clip(shape)
        .tap(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

private val PasteGlyph: DrawScope.(Color) -> Unit = { c ->
    val s = size.minDimension
    val stroke = Stroke(s * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawRoundRect(c, Offset(s * 0.18f, s * 0.14f), Size(s * 0.64f, s * 0.8f), CornerRadius(s * 0.12f), style = stroke)
    drawRoundRect(c, Offset(s * 0.34f, s * 0.04f), Size(s * 0.32f, s * 0.18f), CornerRadius(s * 0.06f))
    drawLine(c, Offset(s * 0.34f, s * 0.5f), Offset(s * 0.66f, s * 0.5f), s * 0.1f, StrokeCap.Round)
    drawLine(c, Offset(s * 0.34f, s * 0.7f), Offset(s * 0.58f, s * 0.7f), s * 0.1f, StrokeCap.Round)
}

private val EraseGlyph: DrawScope.(Color) -> Unit = { c ->
    val s = size.minDimension
    val body = Path().apply {
        moveTo(s * 0.3f, s * 0.2f)
        lineTo(s * 0.92f, s * 0.2f)
        lineTo(s * 0.92f, s * 0.8f)
        lineTo(s * 0.3f, s * 0.8f)
        lineTo(s * 0.06f, s * 0.5f)
        close()
    }
    drawPath(body, c, style = Stroke(s * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawLine(c, Offset(s * 0.48f, s * 0.38f), Offset(s * 0.72f, s * 0.62f), s * 0.11f, StrokeCap.Round)
    drawLine(c, Offset(s * 0.72f, s * 0.38f), Offset(s * 0.48f, s * 0.62f), s * 0.11f, StrokeCap.Round)
}

private val PlayGlyph: DrawScope.(Color) -> Unit = { c ->
    val s = size.minDimension
    val p = Path().apply {
        moveTo(s * 0.22f, s * 0.12f)
        lineTo(s * 0.88f, s * 0.5f)
        lineTo(s * 0.22f, s * 0.88f)
        close()
    }
    drawPath(p, c)
}

@Composable
private fun hostOf(room: FinderRoom): String = room.session.hostName?.let { playerDisplayName(it) } ?: stringResource(R.string.finder_host)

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

private class CounterDpRect(val left: Dp, val top: Dp, val right: Dp, val bottom: Dp) {
    fun toPx(density: androidx.compose.ui.unit.Density): Rect = with(density) { Rect(left.toPx(), top.toPx(), right.toPx(), bottom.toPx()) }
}

/** `.ctr` on the Thor's 538 x 468 dp panel: every place below is the mockup's, in dp from its top-left corner. */
private val PANEL_W = 538.dp
private val DESK_X = 17.dp
private val DESK_TOP = 158.dp
private val DESK_W = 504.dp
private val DESK_H = 288.dp
private val DESK_Y = 166.dp
private val FLOOR_Y = 150.dp
private val SLOT_X = 90.dp
private val SLOT_Y = 40.dp
private val SLOT_W = 120.dp
private val SLOT_H = DESK_Y - SLOT_Y
private val SLIT_X = 100.dp
private val SLIT_W = 100.dp
private val INFO_X = 214.dp
private val INFO_Y = 42.dp
private val INFO_W = 307.dp
private val INFO_H = 108.dp
private val BOXES_X = 67.dp
private val BOXES_Y = 180.dp
private val BOXES_W = 404.dp
private val BOXES_H = 66.dp
private val KEYPAD_X = 64.dp
private val KEYPAD_Y = 258.dp
/** Their ring ends at 439 of 468: 7 dp and the glow clear of the edge. */
private val ACTIONS_Y = 398.dp
private val ACTION_H = 34.dp
private val KEY_W = 46.dp
private val KeyShape = RoundedCornerShape(8.dp)

/** The single-screen plate grows out of the hint pill at the foot of the tickets. */
private val PLATE_W = 550.dp
private val PLATE_H = 303.dp
/** Above the status box, and the least room kept around the plate. */
private val PLATE_LIFT = 20.dp
private const val MIN_PLATE_SCALE = 0.6f
private val TITLE_GAP = 4.dp
private val PLATE_CORNER = 18.dp
private val PILL_CORNER = 18.dp
private val PILL_FROM = CounterDpRect(145.dp, 263.dp, 405.dp, 299.dp)

private val FALL_FROM = 40.dp
private val NEUTRAL_LIGHT: Color get() = themeColor("finder.counter.neutral-light", 0xFFA5ACC8)
private val LightSpring = CubicBezierEasing(0.34f, 1.36f, 0.64f, 1f)

private const val UNLIT = 0.22f
private const val SCRIM = 0.5f
private const val PRESS_DROP = 0.04f
private const val RISE_MS = 320
private const val SINK_MS = 200
private const val FALL_MS = 180
private const val FALL_STAGGER_MS = 30L
private const val POP_MS = 120
private const val SHAKE_MS = 240
private const val LIT_MS = 140
private const val FACE_MS = 160
private const val BREATH_MS = 1100
private const val CARET_MS = 600
