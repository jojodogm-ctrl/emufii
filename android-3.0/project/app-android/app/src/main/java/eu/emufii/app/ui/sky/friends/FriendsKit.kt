package eu.emufii.app.ui.sky.friends

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.social.GameRef
import eu.emufii.app.social.Person
import eu.emufii.app.social.PersonKind
import eu.emufii.app.social.Presence
import eu.emufii.app.social.Source
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.components.avatarFrame
import eu.emufii.app.ui.components.friendFrame
import eu.emufii.app.ui.halfRateFrame
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.DiscordGlyph
import eu.emufii.app.ui.tap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.focus.focusProperties
import eu.emufii.app.ui.screens.library.KeyFace
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme

internal val PLATE_WIDTH = 360.dp
internal val SECOND_WIDTH = 340.dp
internal val PLATE_GAP = 16.dp
internal val ROW_HEIGHT = 50.dp
internal val RowShape = androidx.compose.foundation.shape.RoundedCornerShape(PopupTokens.itemCorner)

internal const val DIM = 0.45f

internal const val RING_AT = eu.emufii.app.ui.PopupMotion.RING_AT

@Composable
internal fun presenceInk(presence: Presence): Color = when (presence) {
    Presence.PLAYING, Presence.ONLINE -> if (LocalEmufiiDarkTheme.current) GoodDark else GoodLight
    Presence.IDLE -> eu.emufii.app.ui.components.statusInk(eu.emufii.app.profile.OnlineStatus.AWAY)
    Presence.AWAY -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
}

/** The game a friend is in, matched against the library by title id, then by name, as the join flow does. */
internal fun gameRom(library: List<Rom>, game: GameRef?): Rom? {
    if (game == null) return null
    return library.firstOrNull { game.titleId != null && it.sessionId.equals(game.titleId, ignoreCase = true) }
        ?: library.firstOrNull { it.displayName.equals(game.title, ignoreCase = true) }
}

internal fun gameRom(library: List<Rom>, title: String, titleId: String?): Rom? = gameRom(library, GameRef(title, titleId))

internal val Person.discordOnly: Boolean get() = sources == setOf(Source.DISCORD)

@Composable
internal fun Person.profileFrame(): String? = if (inParty) partyFrame else friendFrame(friendCode)

/** What a row says under the name, from the structured fields; Discord's own words are never shown raw. */
@Composable
internal fun personLine(p: Person): String = when (p.kind) {
    PersonKind.FRIEND_REQUEST -> stringResource(R.string.fp_wants_friend)
    PersonKind.PARTY_INVITE -> stringResource(R.string.fp_invites_party, p.partyName ?: stringResource(R.string.fp_party))
    PersonKind.SESSION_INVITE -> p.game?.let { stringResource(R.string.fp_invites_game, it.title) } ?: stringResource(R.string.fp_invites_session)
    PersonKind.DISCORD_INVITE -> stringResource(R.string.fp_discord_invite)
    PersonKind.DISCORD_JOIN_REQUEST -> stringResource(R.string.fp_discord_join_request)
    PersonKind.PARTY_MEMBER -> stringResource(R.string.fp_in_your_party)
    PersonKind.FRIEND -> when (p.presence) {
        Presence.PLAYING -> p.game?.let { game ->
            if (p.players > 0) stringResource(R.string.fp_game_players, game.title, p.players) else game.title
        } ?: stringResource(R.string.fp_playing_emufii)
        Presence.ONLINE -> when {
            p.inParty -> stringResource(R.string.fp_in_your_party)
            p.discordOnly -> stringResource(R.string.fp_online_discord)
            else -> stringResource(R.string.friends_online)
        }
        Presence.IDLE -> if (p.inParty) stringResource(R.string.fp_in_your_party) else stringResource(R.string.status_away)
        Presence.AWAY -> p.lastGame?.let { game ->
            listOfNotNull(game.title, agoOf(p.lastPlayedAt ?: 0L)).joinToString(" · ")
        } ?: stringResource(R.string.friends_offline)
    }
}

/** The desktop's `ago()`: minutes, hours, yesterday, days; null when unknown. */
@Composable
internal fun agoOf(at: Long): String? {
    if (at <= 0L) return null
    val min = ((System.currentTimeMillis() - at) / 60_000L).toInt()
    return when {
        min < 2 -> stringResource(R.string.friends_just_now)
        min < 60 -> stringResource(R.string.social_ago_min, min)
        min < 60 * 24 -> stringResource(R.string.social_ago_h, min / 60)
        min < 60 * 48 -> stringResource(R.string.social_yesterday)
        else -> stringResource(R.string.social_ago_days, min / (60 * 24))
    }
}

/** An avatar with its presence dot cut into the plate; [talk] rings it on the shared 30 Hz grid. */
@Composable
internal fun Face(name: String, file: java.io.File?, size: Dp, presence: Presence?, talk: State<Float>? = null, modifier: Modifier = Modifier, frame: String? = null, animate: Boolean = false, own: eu.emufii.app.profile.OnlineStatus? = null) {
    val ring = eu.emufii.app.ui.theme.accentUi()
    Box(
        modifier
            .size(size)
            .then(
                if (talk == null) Modifier else Modifier.drawBehind {
                    val t = talk.value
                    if (t < 0f) return@drawBehind
                    val a = 0.35f + 0.45f * (0.5f + 0.5f * kotlin.math.sin(t * 2f * Math.PI.toFloat()))
                    drawCircle(ring.copy(alpha = a), radius = this.size.minDimension / 2f + 2.5.dp.toPx(), style = Stroke(2.dp.toPx()))
                }
            )
    ) {
        Avatar(name = name, imageFile = file, size = size, animate = animate)
        if (frame != null) androidx.compose.foundation.layout.Spacer(Modifier.matchParentSize().avatarFrame(frame, size))
        // The player's own face shows the status they chose, invisible included; a friend's, what the coordinator said.
        val status = own ?: when (presence) {
            null, Presence.AWAY -> null
            Presence.IDLE -> eu.emufii.app.profile.OnlineStatus.AWAY
            Presence.PLAYING, Presence.ONLINE -> eu.emufii.app.profile.OnlineStatus.ONLINE
        }
        if (status != null) {
            val dot = (size.value * 0.3f).coerceIn(8f, 13f).dp
            val plate = plateInk()
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(dot)
                    .clip(CircleShape)
                    .background(plate)
                    .padding(2.dp)
            ) { eu.emufii.app.ui.components.StatusMark(status, Modifier.matchParentSize()) }
        }
    }
}

/** A phase 0..1 every [period] ms on the shared 30 Hz grid while [active], else -1: one redraw for every slow thing. */
@Composable
internal fun rememberTalkPulse(active: Boolean, period: Long = TALK_PERIOD_MS): State<Float> {
    val phase = remember { mutableFloatStateOf(-1f) }
    val moving = rememberAnimationsEnabled()
    LaunchedEffect(active, moving) {
        if (!active) {
            phase.floatValue = -1f
            return@LaunchedEffect
        }
        if (!moving) {
            phase.floatValue = 0.25f
            return@LaunchedEffect
        }
        var frame = 0L
        while (true) {
            frame = halfRateFrame(frame)
            phase.floatValue = ((frame / 1_000_000L) % period) / period.toFloat()
        }
    }
    return phase
}

private const val TALK_PERIOD_MS = 1_100L

@Composable
internal fun DiscordMark(color: Color, size: Dp = 13.dp) = DiscordGlyph(color, size)

@Composable
internal fun GroupCaption(label: String, count: Int, live: Boolean, discord: Boolean = false) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.padding(start = 6.dp, top = 8.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (live) Box(Modifier.size(6.dp).clip(CircleShape).background(presenceInk(Presence.PLAYING)))
        if (discord) DiscordMark(secondary.copy(alpha = 0.75f), 12.dp)
        Text(label.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.9.sp, color = secondary.copy(alpha = 0.75f))
        Text("$count", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = secondary.copy(alpha = 0.5f))
    }
}

/** A key cap and its word, as on the footers, for a hint written on the row under the cursor. */
@Composable
internal fun RowHint(key: String, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        KeyFace(key, 18.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), MaterialTheme.colorScheme.onSurfaceVariant, 9.5.sp)
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** A round key for the finger (mic, sound, accept); the pad reaches the same thing through its shortcut. */
@Composable
internal fun RoundKey(lit: Boolean, onClick: () -> Unit, size: Dp = 30.dp, glyph: DrawScope.(Color) -> Unit) {
    val accent = eu.emufii.app.ui.theme.accentUi()
    val ink = if (lit) accent else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (lit) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
            .then(touchOnly(onClick)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(size * 0.5f)) { glyph(ink) }
    }
}

/** For the finger only: never a focus stop of its own, the pad reaches the same thing elsewhere. */
@Composable
internal fun touchOnly(onClick: () -> Unit): Modifier = Modifier
    .focusProperties { canFocus = false }
    .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

/** A rounded rect between [from] (in the plate's own pixels) and the whole plate. */
internal class GrowShape(private val k: Float, private val from: Rect, private val corner: Dp, private val fromCorner: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val to = Rect(0f, 0f, size.width, size.height)
        val r = Rect(lerp(from.left, to.left, k), lerp(from.top, to.top, k), lerp(from.right, to.right, k), lerp(from.bottom, to.bottom, k))
        val c = with(density) { lerp(fromCorner.toPx(), corner.toPx(), k) }
        return Outline.Rounded(RoundRect(r, CornerRadius(c)))
    }
}

internal object Glyphs {
    private fun DrawScope.w(f: Float) = size.minDimension * f
    private val discordPath by lazy { androidx.compose.ui.graphics.vector.PathParser().parsePathString(eu.emufii.app.ui.screens.DISCORD_PATH).toPath() }

    val discord: DrawScope.(Color) -> Unit = { c ->
        scale(size.minDimension / 24f, pivot = Offset.Zero) { drawPath(discordPath, c) }
    }

    val mic: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawRoundRect(c, Offset(s * 0.36f, s * 0.08f), Size(s * 0.28f, s * 0.5f), CornerRadius(s * 0.14f))
        drawArc(c, 0f, 180f, false, Offset(s * 0.22f, s * 0.3f), Size(s * 0.56f, s * 0.42f), style = Stroke(w(0.09f), cap = StrokeCap.Round))
        drawLine(c, Offset(s / 2, s * 0.72f), Offset(s / 2, s * 0.9f), w(0.09f), StrokeCap.Round)
    }
    val micOff: DrawScope.(Color) -> Unit = { c ->
        mic(c)
        val s = size.minDimension
        drawLine(c, Offset(s * 0.14f, s * 0.12f), Offset(s * 0.86f, s * 0.88f), w(0.09f), StrokeCap.Round)
    }
    val phones: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawArc(c, 180f, 180f, false, Offset(s * 0.14f, s * 0.14f), Size(s * 0.72f, s * 0.72f), style = Stroke(w(0.09f)))
        drawRoundRect(c, Offset(s * 0.1f, s * 0.5f), Size(s * 0.2f, s * 0.34f), CornerRadius(s * 0.06f))
        drawRoundRect(c, Offset(s * 0.7f, s * 0.5f), Size(s * 0.2f, s * 0.34f), CornerRadius(s * 0.06f))
    }
    val phonesOff: DrawScope.(Color) -> Unit = { c ->
        phones(c)
        val s = size.minDimension
        drawLine(c, Offset(s * 0.12f, s * 0.12f), Offset(s * 0.88f, s * 0.88f), w(0.09f), StrokeCap.Round)
    }
    val plus: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawLine(c, Offset(s / 2, s * 0.18f), Offset(s / 2, s * 0.82f), w(0.12f), StrokeCap.Round)
        drawLine(c, Offset(s * 0.18f, s / 2), Offset(s * 0.82f, s / 2), w(0.12f), StrokeCap.Round)
    }
    val check: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        val p = Path().apply { moveTo(s * 0.18f, s * 0.52f); lineTo(s * 0.42f, s * 0.75f); lineTo(s * 0.84f, s * 0.28f) }
        drawPath(p, c, style = Stroke(w(0.12f), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    val cross: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawLine(c, Offset(s * 0.24f, s * 0.24f), Offset(s * 0.76f, s * 0.76f), w(0.11f), StrokeCap.Round)
        drawLine(c, Offset(s * 0.76f, s * 0.24f), Offset(s * 0.24f, s * 0.76f), w(0.11f), StrokeCap.Round)
    }
    val play: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawPath(Path().apply { moveTo(s * 0.3f, s * 0.18f); lineTo(s * 0.82f, s * 0.5f); lineTo(s * 0.3f, s * 0.82f); close() }, c)
    }
    val stop: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawRoundRect(c, Offset(s * 0.24f, s * 0.24f), Size(s * 0.52f, s * 0.52f), CornerRadius(s * 0.08f))
    }
    val enter: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawLine(c, Offset(s * 0.12f, s / 2), Offset(s * 0.62f, s / 2), w(0.1f), StrokeCap.Round)
        val p = Path().apply { moveTo(s * 0.44f, s * 0.3f); lineTo(s * 0.64f, s / 2); lineTo(s * 0.44f, s * 0.7f) }
        drawPath(p, c, style = Stroke(w(0.1f), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawRoundRect(c, Offset(s * 0.56f, s * 0.12f), Size(s * 0.32f, s * 0.76f), CornerRadius(s * 0.08f), style = Stroke(w(0.09f)))
    }
    val exit: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawRoundRect(c, Offset(s * 0.12f, s * 0.12f), Size(s * 0.36f, s * 0.76f), CornerRadius(s * 0.08f), style = Stroke(w(0.09f)))
        drawLine(c, Offset(s * 0.38f, s / 2), Offset(s * 0.88f, s / 2), w(0.1f), StrokeCap.Round)
        val p = Path().apply { moveTo(s * 0.7f, s * 0.3f); lineTo(s * 0.9f, s / 2); lineTo(s * 0.7f, s * 0.7f) }
        drawPath(p, c, style = Stroke(w(0.1f), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    val people: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawCircle(c, s * 0.15f, Offset(s * 0.38f, s * 0.32f), style = Stroke(w(0.09f)))
        drawArc(c, 180f, 180f, false, Offset(s * 0.12f, s * 0.56f), Size(s * 0.52f, s * 0.5f), style = Stroke(w(0.09f), cap = StrokeCap.Round))
        drawCircle(c, s * 0.11f, Offset(s * 0.7f, s * 0.36f), style = Stroke(w(0.08f)))
        drawArc(c, 200f, 160f, false, Offset(s * 0.56f, s * 0.6f), Size(s * 0.36f, s * 0.4f), style = Stroke(w(0.08f), cap = StrokeCap.Round))
    }
    val personPlus: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawCircle(c, s * 0.16f, Offset(s * 0.38f, s * 0.32f), style = Stroke(w(0.09f)))
        drawArc(c, 180f, 180f, false, Offset(s * 0.1f, s * 0.58f), Size(s * 0.56f, s * 0.5f), style = Stroke(w(0.09f), cap = StrokeCap.Round))
        drawLine(c, Offset(s * 0.8f, s * 0.3f), Offset(s * 0.8f, s * 0.62f), w(0.09f), StrokeCap.Round)
        drawLine(c, Offset(s * 0.64f, s * 0.46f), Offset(s * 0.96f, s * 0.46f), w(0.09f), StrokeCap.Round)
    }
    val pad: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawRoundRect(c, Offset(s * 0.06f, s * 0.26f), Size(s * 0.88f, s * 0.48f), CornerRadius(s * 0.22f), style = Stroke(w(0.09f)))
        drawLine(c, Offset(s * 0.24f, s / 2), Offset(s * 0.42f, s / 2), w(0.08f), StrokeCap.Round)
        drawLine(c, Offset(s * 0.33f, s * 0.41f), Offset(s * 0.33f, s * 0.59f), w(0.08f), StrokeCap.Round)
        drawCircle(c, s * 0.045f, Offset(s * 0.64f, s * 0.46f))
        drawCircle(c, s * 0.045f, Offset(s * 0.75f, s * 0.55f))
    }
    val bin: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawLine(c, Offset(s * 0.16f, s * 0.26f), Offset(s * 0.84f, s * 0.26f), w(0.09f), StrokeCap.Round)
        drawLine(c, Offset(s * 0.4f, s * 0.14f), Offset(s * 0.6f, s * 0.14f), w(0.09f), StrokeCap.Round)
        drawRoundRect(c, Offset(s * 0.26f, s * 0.3f), Size(s * 0.48f, s * 0.58f), CornerRadius(s * 0.08f), style = Stroke(w(0.09f)))
    }
    val copy: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawRoundRect(c, Offset(s * 0.3f, s * 0.3f), Size(s * 0.56f, s * 0.56f), CornerRadius(s * 0.1f), style = Stroke(w(0.09f)))
        drawRoundRect(c, Offset(s * 0.12f, s * 0.12f), Size(s * 0.5f, s * 0.5f), CornerRadius(s * 0.1f), style = Stroke(w(0.09f)))
    }
    val share: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        drawLine(c, Offset(s / 2, s * 0.1f), Offset(s / 2, s * 0.62f), w(0.09f), StrokeCap.Round)
        val p = Path().apply { moveTo(s * 0.3f, s * 0.3f); lineTo(s / 2, s * 0.1f); lineTo(s * 0.7f, s * 0.3f) }
        drawPath(p, c, style = Stroke(w(0.09f), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val box = Path().apply { moveTo(s * 0.3f, s * 0.46f); lineTo(s * 0.16f, s * 0.46f); lineTo(s * 0.16f, s * 0.9f); lineTo(s * 0.84f, s * 0.9f); lineTo(s * 0.84f, s * 0.46f); lineTo(s * 0.7f, s * 0.46f) }
        drawPath(box, c, style = Stroke(w(0.09f), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    val lens: DrawScope.(Color) -> Unit = { c ->
        val s = size.minDimension
        // Ring and handle together span the box evenly, so the glyph sits centred where the ring alone would not.
        drawCircle(c, s * 0.28f, Offset(s * 0.41f, s * 0.41f), style = Stroke(w(0.1f)))
        drawLine(c, Offset(s * 0.62f, s * 0.62f), Offset(s * 0.865f, s * 0.865f), w(0.11f), StrokeCap.Round)
    }
    val ready: DrawScope.(Color) -> Unit = check
}
