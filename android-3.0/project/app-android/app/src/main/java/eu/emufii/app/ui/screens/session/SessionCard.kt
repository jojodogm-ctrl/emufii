package eu.emufii.app.ui.screens.session

import eu.emufii.app.ui.frostRim
import eu.emufii.app.ui.theme.themeColor

import eu.emufii.app.ui.components.fadingScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.dolphin.DolphinBuffers
import eu.emufii.app.profile.AvatarSync
import eu.emufii.app.profile.Friend
import eu.emufii.app.secondscreen.PanelStep
import eu.emufii.app.session.RoomWifiState
import eu.emufii.app.ui.CodeGlyph
import eu.emufii.app.ui.DrawnCheck
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.TrailerSpinner
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.components.CopyMark
import eu.emufii.app.ui.components.LocalSheetMaxHeight
import eu.emufii.app.ui.components.drawBookGlyph
import eu.emufii.app.ui.copyToClipboard
import eu.emufii.app.ui.frostPane
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.CODE_LENGTH
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.drawGlobeGlyph
import eu.emufii.app.ui.screens.library.drawPlayGlyph
import eu.emufii.app.ui.screens.library.drawSlidersGlyph
import eu.emufii.app.ui.screens.library.errorTone
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.delay

/** The faces of the session's plate; every one but Main goes back to it on B. */
internal enum class SessionFace { Main, Invite, Guide, Connection, Leave }

/** Friends to ask in, online ones first, and the call that asks one. */
internal class SessionInvite(val friends: suspend () -> List<Pair<Friend, Boolean>>, val send: (code: String, name: String) -> Unit)

/** What the emulator's form wants typed by hand: the face's title, the emulator, a word on it, and the values. */
internal class SessionConnection(
    val title: String,
    val emulator: String?,
    val note: String?,
    val rows: List<Pair<String, String>>,
    val wifi: RoomWifiState = RoomWifiState.Off,
    val toggleWifi: (() -> Unit)? = null,
    val path: String? = null,
    val buffers: DolphinBuffers? = null,
    val setup: ((Int) -> Unit)? = null,
)

/** The plate's content, whatever the console: a console without a guide or a form by hand has no tile for it. */
internal class SessionCardModel(
    val code: String,
    val isHost: Boolean,
    val steps: List<PanelStep>,
    val copyCode: () -> Unit,
    val invite: SessionInvite?,
    val guide: (@Composable () -> Unit)?,
    val connection: SessionConnection?,
    val open: (SessionFace) -> Unit,
    val leave: () -> Unit,
    val status: (@Composable () -> Unit)? = null,
    val returnToRoom: (() -> Unit)? = null,
    val launchTag: String? = null,
    val leaveMessage: Int = if (isHost) R.string.session_close_confirm else R.string.session_leave_confirm,
) {
    /** The first step still to do when it can be pressed, else the invitation: never a stop the pad cannot take. */
    val landing: Int get() {
        val primary = steps.indexOfFirst { !it.done }.takeIf { it >= 0 } ?: steps.lastIndex
        return if (steps.getOrNull(primary)?.enabled == true) primary else -1
    }
}

/**
 * The session as one plate, of the library card's family: the code at its head, the road to the game, the
 * invitation, then the housekeeping tiles. A face that changes keeps the plate and resizes it from its foot.
 */
@Composable
internal fun SessionCard(
    model: SessionCardModel,
    face: SessionFace,
    tone: Color?,
    compact: Boolean,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val parent = LocalNavHold.current
    var cameFrom by remember { mutableStateOf(SessionFace.Main) }
    LaunchedEffect(face) { if (face != SessionFace.Main) cameFrom = face }
    NavLanding(face)
    val codeLanded = remember { booleanArrayOf(false) }
    Box(modifier.sessionPlate(plateInk(), tone ?: Color.Transparent)) {
        AnimatedContent(
            targetState = face,
            transitionSpec = {
                (fadeIn(tween(FACE_IN_MS, delayMillis = FACE_OVERLAP_MS)) togetherWith fadeOut(tween(FACE_OUT_MS)))
                    .using(SizeTransform(clip = false) { _, _ -> tween(FACE_SIZE_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)) })
            },
            contentAlignment = Alignment.BottomCenter,
            label = "session-card-face"
        ) { shown ->
            val swap = transition
            val hold = remember { derivedStateOf { parent?.value == true || swap.isRunning } }
            CompositionLocalProvider(LocalNavHold provides hold, eu.emufii.app.ui.LocalOnGlass provides true) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(if (maxHeight.value.isFinite()) Modifier.heightIn(max = maxHeight).fadingScroll() else Modifier)
                        .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp)
                ) {
                    val live = shown == face
                    when (shown) {
                        SessionFace.Main -> MainFace(model, live, cameFrom, compact, codeLanded)
                        SessionFace.Invite -> InviteFace(model, live)
                        SessionFace.Guide -> GuideFace(model, live, maxHeight)
                        SessionFace.Connection -> ConnectionFace(model, live)
                        SessionFace.Leave -> LeaveFace(model, live)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.MainFace(m: SessionCardModel, enabled: Boolean, cameFrom: SessionFace, compact: Boolean, codeLanded: BooleanArray) {
    CodeHeader(m, enabled, compact, codeLanded)
    m.status?.invoke()
    val back = cameFrom == SessionFace.Main
    val row = if (compact) ROW_COMPACT else ROW_HEIGHT
    // A step that can be pressed once the one before has run in the emulator takes the cursor back from the
    // invitation it waited on: renewed, `Nav.land` finds it among the new stops.
    val landed = remember { intArrayOf(m.landing) }
    if (m.landing != landed[0]) {
        if (enabled && back && m.landing >= 0) eu.emufii.app.ui.nav.Nav.land()
        landed[0] = m.landing
    }
    m.steps.forEachIndexed { i, step ->
        SessionLine(
            renew = if (i == m.landing) m.landing else null,
            label = step.label.removeNumbering(),
            sub = if (i == 0 && m.connection?.setup == null) m.connection?.buffers?.let {
                stringResource(R.string.session_buffer_estimate, it.recommended)
            } else null,
            glyph = if (i == m.steps.lastIndex) ({ drawPlayGlyph(it) }) else ({ drawSlidersGlyph(it) }),
            onClick = step.onPress,
            enabled = enabled && step.enabled,
            preferred = back && m.landing == i,
            mark = lineState(step),
            wakes = true,
            dim = !step.enabled && !step.done,
            height = row,
            modifier = if (i == m.steps.lastIndex && m.launchTag != null) Modifier.testTag(m.launchTag) else Modifier,
        )
    }
    if (m.returnToRoom != null) {
        SessionLine(stringResource(R.string.ds_player_stop_preparation), { drawBackGlyph(it) }, m.returnToRoom, enabled,
            height = row, modifier = Modifier.testTag("ds-player-back-room"))
    }
    val buffers = m.connection?.buffers
    val apply = m.connection?.setup
    if (m.isHost && buffers != null && apply != null) {
        val value = buffers.recommended
        SessionLine(
            label = stringResource(R.string.session_dolphin_open_tuned, value),
            sub = stringResource(R.string.session_dolphin_persisted, buffers.estimateMs(value)),
            glyph = { drawSlidersGlyph(it) },
            onClick = { apply(value) },
            enabled = enabled,
            wakes = true,
            height = row,
        )
    }
    if (m.invite != null) {
        if (!compact) Caption(stringResource(R.string.card_together))
        SessionLine(
            label = stringResource(R.string.session_invite),
            glyph = { drawInviteGlyph(it) },
            onClick = { m.open(SessionFace.Invite) },
            enabled = enabled,
            preferred = (back && m.landing == -1) || cameFrom == SessionFace.Invite,
            height = row,
        )
    }
    Rule()
    val leaveLabel = stringResource(if (m.isHost) R.string.session_close else R.string.session_leave)
    if (m.guide == null && m.connection == null) {
        SessionLine(leaveLabel, { drawLeaveGlyph(it) }, { m.open(SessionFace.Leave) }, enabled, preferred = cameFrom == SessionFace.Leave, danger = true, height = row)
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val slot = Modifier.weight(1f)
        val tile = if (compact) TILE_COMPACT else TILE_HEIGHT
        if (m.guide != null) SessionTile(stringResource(R.string.session_guide), { drawBookGlyph(it) }, slot, tile, enabled, preferred = cameFrom == SessionFace.Guide) { m.open(SessionFace.Guide) }
        m.connection?.let { c ->
            SessionTile(c.title, { drawGlobeGlyph(it) }, slot, tile, enabled, preferred = cameFrom == SessionFace.Connection) { m.open(SessionFace.Connection) }
        }
        SessionTile(leaveLabel, { drawLeaveGlyph(it) }, slot, tile, enabled, preferred = cameFrom == SessionFace.Leave, danger = true) { m.open(SessionFace.Leave) }
    }
    Spacer(Modifier.height(2.dp))
    PopupFooter(
        *listOfNotNull(
            "A" to stringResource(R.string.panel_hint_choose),
            "X" to stringResource(R.string.friends_copy),
            m.invite?.let { "Y" to stringResource(R.string.panel_hint_invite) },
            "B" to stringResource(R.string.panel_hint_leave),
        ).toTypedArray()
    )
}

/** The code in its six boxes, a stop that copies it. The server is the scene's, under the logo. */
@Composable
private fun CodeHeader(m: SessionCardModel, enabled: Boolean, compact: Boolean, codeLanded: BooleanArray) {
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val copy = stringResource(R.string.sessions_copy_code)
    Row(
        Modifier.fillMaxWidth().padding(bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            Modifier
                .skyTap(shape, enabled = enabled, onClick = m.copyCode)
                .semantics { contentDescription = copy }
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (!compact) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.session_code_label).uppercase(),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.12.em,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                CopyMark(size = 12.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            CodeTiles(m.code, box = if (compact) 25.dp else 29.dp, fontSize = if (compact) 18.sp else 21.sp, landed = codeLanded)
        }
    }
}

/** The session code as the join keypad shows it: six boxes, a bar after the third, in the single accent. */
@Composable
internal fun CodeTiles(code: String, box: Dp, fontSize: TextUnit, landed: BooleanArray = booleanArrayOf(true)) {
    val chars = code.filter { it.isLetterOrDigit() }
    val accent = accentUi()
    val style = FigtreeStyle.copy(fontSize = fontSize, fontWeight = FontWeight.Black, fontFeatureSettings = "tnum")
    if (chars.length != CODE_LENGTH) {
        Text(code.ifBlank { "—" }, style = style, color = accent, maxLines = 1)
        return
    }
    val moving = rememberAnimationsEnabled()
    // Under a planted media the plate composes unseen and only then comes in: dropped then, the six blurred
    // glyphs cost the reveal a frame each.
    val instant = landed[0] || !moving || eu.emufii.app.ui.components.SessionCartridge.reveal < 1f
    var count by remember { mutableIntStateOf(if (instant) CODE_LENGTH else 0) }
    LaunchedEffect(Unit) {
        if (count == CODE_LENGTH) return@LaunchedEffect
        delay(CODE_DROP_DELAY_MS)
        repeat(CODE_LENGTH) {
            count++
            delay(CODE_DROP_STEP_MS)
        }
        landed[0] = true
    }
    val shape = RoundedCornerShape(box * 0.26f)
    val well = wellInk()
    Row(horizontalArrangement = Arrangement.spacedBy(box * 0.16f), verticalAlignment = Alignment.CenterVertically) {
        chars.forEachIndexed { i, c ->
            Box(Modifier.size(box, box * 1.25f).clip(shape).background(well), contentAlignment = Alignment.Center) {
                CodeGlyph(c.toString(), landed = i < count, style = style, color = accent, instant = instant)
            }
            if (i == 2) {
                Box(
                    Modifier
                        .padding(horizontal = 1.dp)
                        .size(width = box * 0.3f, height = 3.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.InviteFace(m: SessionCardModel, enabled: Boolean) {
    val context = LocalContext.current
    val friends by produceState<List<Pair<Friend, Boolean>>?>(null) { value = m.invite?.friends?.invoke().orEmpty() }
    val pictures by AvatarSync.get(context).friendFiles.collectAsStateWithLifecycle()
    FaceHeader(stringResource(R.string.session_invite), null)
    val list = friends
    when {
        list == null -> Box(Modifier.fillMaxWidth().height(ROW_HEIGHT * 2), contentAlignment = Alignment.Center) {
            TrailerSpinner(color = accentUi(), size = 24.dp, stroke = 3.dp)
        }
        list.none { it.second } -> Note(stringResource(R.string.session_invite_none))
        else -> Column(
            Modifier.heightIn(max = INVITE_LIST_MAX).fadingScroll(),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val first = list.indexOfFirst { it.second }
            list.forEachIndexed { index, (friend, online) ->
                val name = friend.name?.takeIf { it.isNotBlank() } ?: friend.displayCode
                SessionLine(
                    label = name,
                    glyph = {},
                    onClick = {
                        m.invite?.send?.invoke(friend.code, name)
                        m.open(SessionFace.Main)
                    },
                    enabled = enabled && online,
                    preferred = index == first,
                    dim = !online,
                    sub = stringResource(if (online) R.string.friends_online else R.string.friends_offline),
                    leading = { FriendFace(name, pictures[friend.code], online) },
                )
            }
        }
    }
    if (list == null || list.none { it.second }) {
        SessionLine(stringResource(R.string.common_close), { drawBackGlyph(it) }, { m.open(SessionFace.Main) }, enabled, preferred = true, plain = true)
    }
    Spacer(Modifier.height(2.dp))
    PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.panel_hint_back))
}

@Composable
private fun FriendFace(name: String, picture: java.io.File?, online: Boolean) {
    val dark = LocalEmufiiDarkTheme.current
    Box(Modifier.size(28.dp)) {
        Avatar(name = name, imageFile = picture, size = 28.dp)
        if (online) Box(
            Modifier
                .align(Alignment.BottomEnd)
                .size(8.dp)
                .clip(CircleShape)
                .background(if (dark) GoodDark else GoodLight)
        )
    }
}

/** What the emulator wants to know before the game starts, read from the same sheets as before. */
@Composable
private fun ColumnScope.GuideFace(m: SessionCardModel, enabled: Boolean, maxHeight: Dp) {
    val room = if (maxHeight == Dp.Infinity) Dp.Unspecified else (maxHeight - GUIDE_CHROME).coerceAtLeast(GUIDE_MIN)
    CompositionLocalProvider(LocalSheetMaxHeight provides room) {
        Box(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) { m.guide?.invoke() }
    }
    SessionLine(stringResource(R.string.common_done), { drawBackGlyph(it) }, { m.open(SessionFace.Main) }, enabled, preferred = true, plain = true)
    Spacer(Modifier.height(2.dp))
    PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.panel_hint_back))
}

/** The address and port to type by hand; with a plan, everything the emulator's form asks for. */
@Composable
private fun ColumnScope.ConnectionFace(m: SessionCardModel, enabled: Boolean) {
    val c = m.connection ?: return
    FaceHeader(c.title, c.emulator)
    c.path?.let { Note(it) }
    c.buffers?.let { choices ->
        val options = listOf(
            R.string.session_dolphin_balanced to choices.recommended,
            R.string.session_dolphin_quicker to choices.quicker,
            R.string.session_dolphin_smoother to choices.smoother,
        ).distinctBy { it.second }
        var preference by remember(m.code) { mutableIntStateOf(R.string.session_dolphin_balanced) }
        val index = options.indexOfFirst { it.first == preference }.coerceAtLeast(0)
        val (name, buffer) = options[index]
        SessionLine(
            label = stringResource(name, buffer),
            glyph = { drawSlidersGlyph(it) },
            onClick = { preference = options[(index + 1) % options.size].first },
            enabled = enabled && options.size > 1,
            sub = stringResource(R.string.session_dolphin_priority),
        )
        Note(stringResource(R.string.session_dolphin_queue, choices.pollsPerSecond, choices.estimateMs(buffer)))
        Note(stringResource(R.string.session_dolphin_buffer, buffer))
        c.setup?.let { setup ->
            SessionLine(stringResource(R.string.session_dolphin_set_buffer, buffer), { drawSlidersGlyph(it) }, {
                m.open(SessionFace.Main)
                setup(buffer)
            }, enabled)
        }
    }
    c.toggleWifi?.let { toggle ->
        val (label, hint) = when (c.wifi) {
            RoomWifiState.Off -> R.string.session_wifi_pair to R.string.session_wifi_explain
            RoomWifiState.Checking -> R.string.common_cancel to R.string.session_wifi_waiting
            RoomWifiState.Failed -> R.string.session_wifi_pair to R.string.session_wifi_unavailable
            is RoomWifiState.Ready -> R.string.session_wifi_tunnel to R.string.session_wifi_confirmed
        }
        Note(stringResource(hint))
        SessionLine(stringResource(label), { drawGlobeGlyph(it) }, toggle, enabled)
    }
    c.note?.let { Note(it) }
    c.rows.forEachIndexed { i, (label, value) -> CopyLine(label, value, enabled, preferred = i == 0) }
    Spacer(Modifier.height(2.dp))
    PopupFooter("A" to stringResource(R.string.friends_copy), "B" to stringResource(R.string.panel_hint_back))
}

@Composable
private fun ColumnScope.LeaveFace(m: SessionCardModel, enabled: Boolean) {
    FaceHeader(stringResource(if (m.isHost) R.string.session_close else R.string.session_leave), null)
    Note(stringResource(m.leaveMessage))
    SessionLine(stringResource(R.string.common_cancel), { drawBackGlyph(it) }, { m.open(SessionFace.Main) }, enabled, preferred = true, plain = true)
    SessionLine(
        stringResource(if (m.isHost) R.string.session_close else R.string.session_leave),
        { drawLeaveGlyph(it) },
        m.leave,
        enabled,
        danger = true
    )
    Spacer(Modifier.height(2.dp))
    PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.common_cancel))
}

@Composable
private fun FaceHeader(title: String, sub: String?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 3.dp).heightIn(min = 30.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub != null) {
            Box(Modifier.size(3.dp).clip(CircleShape).background(themeColor("session.card.background", 0xFF6F6884)))
            Text(sub, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun Caption(label: String) {
    Text(
        label.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.9.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.padding(start = 6.dp, top = 3.dp)
    )
}

@Composable
private fun Rule() {
    Box(Modifier.padding(horizontal = 6.dp, vertical = 3.dp).fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)))
}

/**
 * One line of the plate, as the game card's: a glyph on its disc, a label that changes in place, and on the right
 * the step's mark (spinner, check). [dim] greys it without changing its height; [wakes] pops it when it unlocks.
 */
@Composable
private fun SessionLine(
    label: String,
    glyph: DrawScope.(Color) -> Unit,
    onClick: () -> Unit,
    enabled: Boolean,
    preferred: Boolean = false,
    plain: Boolean = false,
    danger: Boolean = false,
    dim: Boolean = false,
    sub: String? = null,
    mark: LineState = LineState.Idle,
    wakes: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    height: Dp = ROW_HEIGHT,
    renew: Any? = null,
    modifier: Modifier = Modifier,
) {
    val moving = rememberAnimationsEnabled()
    val wake = remember { Animatable(1f) }
    var wasLocked by remember { mutableStateOf(dim) }
    LaunchedEffect(dim) {
        if (wakes && wasLocked && !dim) {
            delay(WAKE_DELAY_MS)
            Sfx.pop()
            if (moving) {
                wake.snapTo(0.94f)
                wake.animateTo(1f, tween(WAKE_MS, easing = Ease.Pop))
            }
        }
        wasLocked = dim
    }
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val red = errorTone()
    val accent = accentUi()
    val glyphInk = when {
        danger -> red
        dim -> secondary.copy(alpha = 0.55f)
        plain -> ink.copy(alpha = 0.8f)
        else -> accent
    }
    val labelInk = when {
        danger -> red
        dim -> ink.copy(alpha = 0.48f)
        else -> ink
    }
    Row(
        modifier
            .graphicsLayer {
                scaleX = wake.value
                scaleY = wake.value
            }
            .fillMaxWidth()
            .heightIn(min = height)
            .skyTap(shape, enabled = enabled, preferred = preferred, renew = renew, onClick = onClick)
            .then(if (danger) Modifier else Modifier.background(wellInk(), shape))
            .padding(horizontal = 8.dp, vertical = if (sub != null) 5.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (leading != null) leading() else {
            Box(Modifier.size(28.dp).clip(CircleShape).background(ink.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(16.dp)) { glyph(glyphInk) }
            }
        }
        Column(Modifier.weight(1f)) {
            FadingText(label, FigtreeStyle.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = labelInk))
            if (sub != null) Text(sub, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = mark,
                transitionSpec = { fadeIn(tween(SWAP_IN_MS)) togetherWith fadeOut(tween(SWAP_OUT_MS)) },
                label = "line-mark"
            ) { shown ->
                Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                    when (shown) {
                        LineState.Done -> DrawnCheck(done = true, disc = accent.copy(alpha = 0.2f), ink = accent, size = 20.dp)
                        LineState.Busy -> TrailerSpinner(color = accent, size = 16.dp, stroke = 2.dp)
                        LineState.Waiting -> TrailerSpinner(color = secondary, size = 16.dp, stroke = 2.dp, fps = 30)
                        LineState.Idle -> Unit
                    }
                }
            }
        }
    }
}

/** A square tile for the session's housekeeping: glyph over a few words. */
@Composable
private fun SessionTile(
    label: String,
    glyph: DrawScope.(Color) -> Unit,
    modifier: Modifier,
    height: Dp,
    enabled: Boolean,
    preferred: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val ink = if (danger) errorTone() else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier
            .height(height)
            .skyTap(shape, enabled = enabled, preferred = preferred, onClick = onClick)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        Canvas(Modifier.size(18.dp)) { glyph(ink) }
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (danger) ink else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/** One value to type somewhere else: its name above it, a stop that copies it. */
@Composable
private fun CopyLine(label: String, value: String, enabled: Boolean, preferred: Boolean) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val copy = stringResource(R.string.session_manual_copy, label)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .skyTap(shape, enabled = enabled, preferred = preferred) {
                copyToClipboard(context, label, value)
                Sfx.tick()
            }
            .semantics { contentDescription = copy }
            .background(wellInk(), shape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(label.uppercase(), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.1.em, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, style = Tnum)
        }
        CopyMark(size = 15.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The library card's plate: two drop shadows, a lit top edge in the cover's tone. */
@Composable
internal fun Modifier.sessionPlate(fill: Color, edge: Color): Modifier {
    val frost = eu.emufii.app.ui.frost()
    val face = frost?.face?.brush() ?: SolidColor(fill)
    val shape = RoundedCornerShape(PopupTokens.plateCorner)
    val rim = eu.emufii.app.ui.rim(frost)
    return this
        .graphicsLayer {
            this.shape = shape
            clip = true
            shadowElevation = 22.dp.toPx()
            ambientShadowColor = eu.emufii.app.ui.theme.ShadowTone.ambient
            spotShadowColor = eu.emufii.app.ui.theme.ShadowTone.spot
            // One image: the session's reveal and the rise fade each drawing on its own, and the plate's fill, wells,
            // rows and words showed through one another on the way in and out.
            compositingStrategy = CompositingStrategy.Offscreen
        }
        .frostPane(frost)
        .drawBehind {
            drawRect(face)
            drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.035f), 1f to Color.Transparent, endY = 40.dp.toPx()))
            drawRect(edge.copy(alpha = edge.alpha * 0.55f), size = Size(size.width, 1.dp.toPx()))
        }
        .then(if (rim != null) Modifier.frostRim(rim, shape) else Modifier)
}

/** A head and shoulders with a plus beside them. */
private fun DrawScope.drawInviteGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.1f
    drawCircle(color, radius = s * 0.16f, center = Offset(s * 0.4f, s * 0.3f), style = Stroke(w))
    drawArc(color, 180f, 180f, false, topLeft = Offset(s * 0.1f, s * 0.58f), size = Size(s * 0.6f, s * 0.6f), style = Stroke(w, cap = StrokeCap.Round))
    drawLine(color, Offset(s * 0.82f, s * 0.36f), Offset(s * 0.82f, s * 0.64f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.68f, s * 0.5f), Offset(s * 0.96f, s * 0.5f), strokeWidth = w, cap = StrokeCap.Round)
}

/** A door frame and an arrow leaving it. */
private fun DrawScope.drawLeaveGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.1f
    drawLine(color, Offset(s * 0.5f, s * 0.14f), Offset(s * 0.16f, s * 0.14f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.16f, s * 0.14f), Offset(s * 0.16f, s * 0.86f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.16f, s * 0.86f), Offset(s * 0.5f, s * 0.86f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.4f, s * 0.5f), Offset(s * 0.9f, s * 0.5f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.9f, s * 0.5f), Offset(s * 0.72f, s * 0.32f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.9f, s * 0.5f), Offset(s * 0.72f, s * 0.68f), strokeWidth = w, cap = StrokeCap.Round)
}

private fun DrawScope.drawBackGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.11f
    drawLine(color, Offset(s * 0.62f, s * 0.2f), Offset(s * 0.32f, s * 0.5f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.32f, s * 0.5f), Offset(s * 0.62f, s * 0.8f), strokeWidth = w, cap = StrokeCap.Round)
}

private val ROW_HEIGHT = 38.dp
private val TILE_HEIGHT = 56.dp
private val TILE_COMPACT = 44.dp
private val ROW_COMPACT = 36.dp
private val INVITE_LIST_MAX = 220.dp
private val GUIDE_CHROME = 96.dp
private val GUIDE_MIN = 140.dp
private const val FACE_OUT_MS = 90
// The new face starts before the old one is gone, as on the game card: waiting for it left the plate empty.
private const val FACE_OVERLAP_MS = 45
private const val FACE_IN_MS = 160
private const val FACE_SIZE_MS = 220
private const val WAKE_DELAY_MS = 380L
private const val WAKE_MS = 520
private const val CODE_DROP_DELAY_MS = 260L
private const val CODE_DROP_STEP_MS = 55L
