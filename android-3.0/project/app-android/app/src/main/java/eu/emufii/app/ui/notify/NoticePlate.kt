package eu.emufii.app.ui.notify

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.ui.TrailerSpinner
import eu.emufii.app.ui.components.Avatar
import eu.emufii.app.ui.components.CheckIcon
import eu.emufii.app.ui.components.CrossIcon
import eu.emufii.app.ui.components.WarnIcon
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.KeyFace
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.music.MusicCover
import eu.emufii.app.ui.screens.session.FramedCover
import eu.emufii.app.ui.sky.friends.DiscordMark
import eu.emufii.app.ui.sky.friends.gameRom
import eu.emufii.app.ui.sky.friends.touchOnly
import eu.emufii.app.ui.sky.oledInk
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.ErrorDark
import eu.emufii.app.ui.theme.ErrorLight
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.WarnDark
import eu.emufii.app.ui.theme.WarnLight
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.ui.theme.socialUi
import eu.emufii.app.ui.theme.themeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A ticket: a stub tinted by the notice's kind that carries the face, the cover or the glyph, a dotted line, then the
 * words. [life] runs from 1 to 0 while a timed notice stays, and draws the line that empties along its foot. A notice
 * whose words change fades them over; its buttons never fade, the cursor may be on one.
 */
@Composable
internal fun NoticePlate(
    notice: Notice,
    armed: () -> Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    life: (() -> Float)? = null,
    onReplaced: () -> Unit = {},
    moved: (() -> Float)? = null,
) {
    val moving = rememberAnimationsEnabled()
    val replaced by rememberUpdatedState(onReplaced)
    val held = remember { arrayOf(notice) }
    var face by remember { mutableStateOf(notice.face()) }
    val fade = remember { Animatable(1f) }
    val latest = notice.face()
    if (latest == face) held[0] = notice
    LaunchedEffect(latest) {
        if (latest == face) {
            fade.animateTo(1f, tween(FACE_IN_MS))
            return@LaunchedEffect
        }
        if (moving) fade.animateTo(0f, tween(FACE_OUT_MS))
        face = latest
        replaced()
        if (moving) fade.animateTo(1f, tween(FACE_IN_MS)) else fade.snapTo(1f)
    }
    val shown = held[0]

    val frost = frost()
    val fill = plateInk()
    val oled = oledInk()
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val tint = kindInk(shown.kind)
    val dots = ink.copy(alpha = 0.2f)
    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                shape = TicketShape
                clip = true
                shadowElevation = LIFT.toPx()
                ambientShadowColor = eu.emufii.app.ui.theme.ShadowTone.ambient
                spotShadowColor = eu.emufii.app.ui.theme.ShadowTone.spot
            }
            .then(if (frost == null) Modifier else Modifier.frostFace(frost, TicketShape, fill, moved))
            .drawWithContent {
                if (frost == null) drawRect(fill)
                drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.035f), 1f to Color.Transparent, endY = 40.dp.toPx()))
                drawContent()
                val left = life?.invoke() ?: 0f
                if (left > 0f) {
                    val h = LIFE_LINE.toPx()
                    val w = size.width * left
                    drawRect(tint.copy(alpha = 0.85f), Offset(if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - w, size.height - h), Size(w, h))
                }
            }
            .then(if (oled) Modifier.border(1.dp, eu.emufii.app.ui.theme.Oled.hairline, TicketShape) else Modifier)
            .then(if (notice.asks) Modifier else touchOnly { notice.onTap?.invoke(); onDismiss() })
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    val stub = STUB.toPx()
                    val ltr = layoutDirection == LayoutDirection.Ltr
                    drawRect(tint.copy(alpha = STUB_TINT), Offset(if (ltr) 0f else size.width - stub, 0f), Size(stub, size.height))
                    val x = if (ltr) stub else size.width - stub
                    dotted(dots, Offset(x, 0f), Offset(x, size.height))
                }
                .graphicsLayer { alpha = fade.value },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(STUB).padding(vertical = 8.dp), contentAlignment = Alignment.Center) { Lead(shown, tint) }
            Column(Modifier.weight(1f).padding(start = 13.dp, end = 14.dp, top = 9.dp, bottom = 11.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        (shown.kicker ?: sourceLabel(shown.kind.source())).uppercase(),
                        fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp, color = tint,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    if (life != null) Text(
                        stringResource(R.string.notice_now),
                        fontSize = 10.sp, fontWeight = FontWeight.Bold, color = secondary.copy(alpha = 0.7f), maxLines = 1,
                    )
                }
                shown.title?.let {
                    Text(it, fontSize = 15.sp, fontWeight = FontWeight.Black, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (shown.text.isNotBlank()) Text(
                    shown.text,
                    fontSize = if (shown.title == null) 13.5.sp else 12.5.sp,
                    lineHeight = if (shown.title == null) 17.sp else 16.sp,
                    fontWeight = if (shown.title == null) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (shown.title == null) ink else secondary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (notice.asks) Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .drawBehind { dotted(dots, Offset(0f, 0f), Offset(size.width, 0f)) }
                .padding(top = 9.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val back = notice.actions.firstOrNull { !it.primary }
            for (action in notice.actions) {
                NoticeButton(action, isBack = action === back, armed = armed)
            }
        }
    }
}

private fun DrawScope.dotted(color: Color, from: Offset, to: Offset) {
    val d = DOT.toPx()
    drawLine(color, from, to, d, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0.01f, d * 2.6f), d))
}

@Composable
private fun kindInk(kind: NoticeKind): Color {
    val dark = LocalEmufiiDarkTheme.current
    return when (kind) {
        NoticeKind.ERROR -> if (dark) ErrorDark else ErrorLight
        NoticeKind.WARNING -> if (dark) WarnDark else WarnLight
        NoticeKind.SUCCESS -> if (dark) GoodDark else GoodLight
        NoticeKind.SOCIAL -> socialUi()
        else -> accentUi()
    }
}

@Composable
private fun sourceLabel(source: NoticeSource): String = when (source) {
    NoticeSource.FRIENDS -> stringResource(R.string.notice_source_friends)
    NoticeSource.ERROR -> stringResource(R.string.notice_source_error)
    NoticeSource.WARNING -> stringResource(R.string.notice_source_warning)
    NoticeSource.DONE -> stringResource(R.string.notice_source_done)
    NoticeSource.PROGRESS -> stringResource(R.string.notice_source_progress)
    NoticeSource.EMUFII -> "Emufii"
}

@Composable
private fun NoticeButton(action: NoticeAction, isBack: Boolean, armed: () -> Boolean) {
    val fill = if (action.primary) accentUi() else wellInk(onGlass = true)
    val ink = if (action.primary) onAccentUi() else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .heightIn(min = 36.dp)
            .skyTap(PillShape, enabled = action.enabled, preferred = action.primary, onClick = { if (armed()) action.run() })
            .background(fill)
            .graphicsLayer { alpha = if (action.enabled) 1f else 0.5f }
            .padding(start = if (isBack) 8.dp else 18.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isBack) KeyFace("B", 22.dp, ink.copy(alpha = 0.1f), ink, 10.sp)
        Text(action.label, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
    }
}

@Composable
private fun Lead(notice: Notice, tint: Color) {
    when (val lead = notice.lead) {
        is NoticeLead.Person -> Face(lead, 34.dp)
        is NoticeLead.Game -> Box(Modifier.size(COVER)) {
            key(lead.rom?.libraryKey, lead.title, lead.titleId) {
                if (lead.rom != null) {
                    MusicCover(lead.rom, Modifier.size(COVER))
                } else {
                    FramedCover(rememberLibraryGame(lead.title, lead.titleId), lead.title, COVER, corner = 7.dp)
                }
            }
            lead.who?.let { who ->
                Box(Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 6.dp)) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(plateInk()), contentAlignment = Alignment.Center) {
                        Avatar(name = who.name, imageFile = who.picture, size = 20.dp, animate = false)
                    }
                }
            }
        }
        null -> KindGlyph(notice.kind, tint)
    }
}

@Composable
private fun Face(person: NoticeLead.Person, size: Dp) {
    Box(Modifier.size(size)) {
        Avatar(name = person.name, imageFile = person.picture, size = size, animate = false)
        if (person.discord) Box(
            Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp).size(20.dp).clip(CircleShape).background(plateInk()),
            contentAlignment = Alignment.Center,
        ) { DiscordMark(MaterialTheme.colorScheme.onSurfaceVariant, 12.dp) }
    }
}

@Composable
private fun KindGlyph(kind: NoticeKind, tint: Color) {
    Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
        when (kind) {
            NoticeKind.PROGRESS -> TrailerSpinner(color = tint, size = 20.dp, stroke = 2.5.dp)
            NoticeKind.ERROR -> CrossIcon(size = 15.dp, color = tint)
            NoticeKind.WARNING -> WarnIcon(size = 20.dp, color = tint)
            NoticeKind.SUCCESS -> CheckIcon(size = 20.dp, color = tint)
            NoticeKind.SOCIAL -> Box(Modifier.size(9.dp).clip(CircleShape).background(tint))
            NoticeKind.INFO -> EmufiiMark(26.dp)
        }
    }
}

/** Emufii itself is the one speaking: its logo, as the splash shows it. */
@Composable
private fun EmufiiMark(size: Dp) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(eu.emufii.app.R.drawable.emufii_logo_v3),
        contentDescription = null,
        modifier = Modifier.size(size),
    )
}

/** The library's own copy of a game, for its cover: matched on the session id first, then the title. */
@Composable
private fun rememberLibraryGame(title: String, titleId: String?): eu.emufii.app.library.Rom? {
    val context = LocalContext.current
    val rom by produceState<eu.emufii.app.library.Rom?>(null, title, titleId) {
        value = withContext(Dispatchers.IO) {
            val library = runCatching { RomsRepository.get(context).cachedOrScan() }.getOrDefault(emptyList())
            val want = eu.emufii.app.ui.components.titleKey(title)
            gameRom(library, title, titleId) ?: library.firstOrNull { eu.emufii.app.ui.components.titleKey(it.displayName) == want }
        }
    }
    return rom
}

private val TicketShape = RoundedCornerShape(16.dp)
internal val TICKET_WIDTH = 320.dp
private val STUB = 56.dp
private val LIFT = 16.dp
private val COVER = 40.dp
private val DOT = 2.dp
private val LIFE_LINE = 3.dp
private const val STUB_TINT = 0.12f
private const val FACE_OUT_MS = 110
private const val FACE_IN_MS = 140
