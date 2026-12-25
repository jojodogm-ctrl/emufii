package eu.emufii.app.ui.screens.session

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.network.Member
import eu.emufii.app.ui.components.avatarFrame
import eu.emufii.app.profile.playerDisplayName
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.color
import eu.emufii.app.ui.sky.ink
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.PillShape
import java.io.File

/** One player as a seat: the face ringed in teal for you, violet for the others; a newcomer pops in with a ring. */
@Composable
internal fun Seat(
    name: String,
    picture: File?,
    line: String,
    me: Boolean,
    arrived: Boolean,
    face: Dp = 56.dp,
    frame: String? = null,
) {
    val moving = rememberAnimationsEnabled()
    val pop = remember { Animatable(if (arrived && moving) 0f else 1f) }
    val wave = remember { Animatable(if (arrived && moving) 0f else 1f) }
    LaunchedEffect(arrived) {
        if (arrived && moving) {
            pop.animateTo(1f, tween(900, easing = Ease.Pop))
        }
    }
    LaunchedEffect(arrived) {
        if (arrived && moving) repeat(2) {
            wave.snapTo(0f)
            wave.animateTo(1f, tween(1400))
        }
    }
    val dark = LocalEmufiiDarkTheme.current
    val ringColor = if (me) SkyTone.Teal.color() else themeColor("session.lobby.ring-other", 0xFF6B72E0).copy(alpha = 0.55f)
    val gapColor = if (dark) Night.panel else Color.White
    val teal = SkyTone.Teal.color()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.width(face + 30.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(bottom = 4.dp)) {
            Canvas(Modifier.size(face + 10.dp)) {
                drawCircle(ringColor, radius = size.minDimension / 2f)
                drawCircle(gapColor, radius = size.minDimension / 2f - 2.dp.toPx())
                if (wave.value < 1f) {
                    drawCircle(
                        teal.copy(alpha = 0.9f * (1f - wave.value)),
                        radius = size.minDimension / 2f * (1f + 0.7f * wave.value),
                        style = Stroke(3.dp.toPx())
                    )
                }
            }
            Avatar(
                name = name,
                imageFile = picture,
                size = face,
                modifier = Modifier.graphicsLayer {
                    alpha = pop.value.coerceIn(0f, 1f)
                    scaleX = 0.3f + 0.7f * pop.value
                    scaleY = 0.3f + 0.7f * pop.value
                }.avatarFrame(frame, face),
                animate = false
            )
        }
        Text(name, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, style = FigtreeStyle.copy(shadow = sceneShadow()))
        Text(line, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, style = FigtreeStyle.copy(shadow = sceneShadow()))
    }
}

/** `.ss-seat.free`: a dashed empty face that opens the invitation. */
@Composable
internal fun FreeSeat(onInvite: () -> Unit, face: Dp = 56.dp) {
    val dashed = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .width(face + 30.dp)
            .skyTap(RoundedCornerShape(18.dp), onClick = onInvite)
            .padding(vertical = 2.dp)
    ) {
        Box(Modifier.padding(bottom = 4.dp).size(face + 10.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(face)) {
                drawCircle(dashed, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 6f))))
            }
            Text("+", fontSize = 24.sp, fontWeight = FontWeight.Black, color = SkyTone.Coral.ink())
        }
        Text(stringResource(R.string.sessions_free_seat), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(stringResource(R.string.session_invite), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Everyone in the room as seats, you first, and the free seat that invites. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Seats(
    you: String,
    yourPicture: File?,
    others: List<Member>,
    pictures: Map<String, File>,
    hostName: String?,
    arrivedId: String?,
    onInvite: (() -> Unit)?,
    modifier: Modifier = Modifier,
    face: Dp = 56.dp,
    center: Boolean = false,
    ready: Boolean? = null,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(14.dp, if (center) Alignment.CenterHorizontally else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val youLabel = when (ready) {
            true -> R.string.fp_seat_ready
            false -> R.string.fp_seat_waiting
            null -> R.string.session_you
        }
        Seat(playerDisplayName(you), yourPicture, stringResource(youLabel), me = true, arrived = false, face = face, frame = eu.emufii.app.ui.components.ownFrame())
        others.forEach { m ->
            key(m.id) {
                Seat(
                    name = playerDisplayName(m.name),
                    picture = pictures[m.id],
                    line = when {
                        ready != null -> stringResource(if (m.setup == true) R.string.fp_seat_ready else R.string.fp_seat_waiting)
                        m.host || m.name == hostName -> stringResource(R.string.finder_host)
                        m.forSeconds >= 60 -> stringResource(R.string.duration_minutes, m.forSeconds / 60)
                        else -> stringResource(R.string.sessions_connected)
                    },
                    me = false,
                    arrived = m.id == arrivedId,
                    face = face,
                    frame = m.frame
                )
            }
        }
        if (onInvite != null) FreeSeat(onInvite, face)
    }
}

/** The step labels carry their own "1. " for the panel buttons; the list numbers them itself. */
internal fun String.removeNumbering(): String = replace(NUMBERED, "")

private val NUMBERED = Regex("^\\d+\\.\\s+")

/** `.ss-arrive`: a pill that drops in at the top when someone joins, and leaves on its own. */
@Composable
internal fun ArrivalBanner(name: String?, modifier: Modifier = Modifier) {
    val dark = LocalEmufiiDarkTheme.current
    val last = remember { arrayOfNulls<String>(1) }
    if (name != null) last[0] = name
    val shown = last[0]
    AnimatedVisibility(
        visible = name != null,
        modifier = modifier,
        enter = fadeIn(tween(300)) + slideInVertically(tween(420, easing = Ease.Rail)) { -it } + scaleIn(tween(420, easing = Ease.Rail), initialScale = 0.9f),
        exit = fadeOut(tween(300)) + slideOutVertically(tween(300)) { -it / 2 }
    ) {
        val fill = if (dark) themeColor("session.lobby.arrival-banner-dark", 0xFF272238) else Color.White
        val frost = eu.emufii.app.ui.frost()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .then(if (frost == null) Modifier.clip(PillShape).background(fill) else Modifier.frostFace(frost, PillShape, rim = false))
                .border(1.dp, SkyTone.Teal.color().copy(alpha = 0.35f), PillShape)
                .padding(start = 16.dp, end = 22.dp, top = 11.dp, bottom = 11.dp)
        ) {
            LiveDot(SkyTone.Teal.color())
            Text(
                stringResource(R.string.sessions_player_arrived, shown ?: ""),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun membersNote(count: Int): String = pluralStringResource(R.plurals.sessions_in_room, count, count)
