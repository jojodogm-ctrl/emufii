package eu.emufii.app.ui.components

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.network.RelayRegions
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.InsetShape
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.Soft
import eu.emufii.app.ui.theme.Teal
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The desktop's server panel (`renderServerTab`, `.srv-*`): a header with its Ping button, Automatic on a soft
 * plate, then one flat row per relay with its latency and three bars. Composed once by the app, every lamp only
 * opens it; a dialog window with its own navigation layer, so the rows are ordinary stops and B closes it.
 */
@Composable
fun ServerPickerHost() {
    val open by ServerPicker.open.collectAsStateWithLifecycle()
    // Kept for its way out: dropped the moment it closed, the plate was cut where every other prompt sinks and fades.
    Leaving(Unit.takeIf { open }) { ServerPickerFrame() }
}

@Composable
private fun ServerPickerFrame() {
    SkyDialogFrame(
        onDismiss = { ServerPicker.close() },
        maxWidth = PANEL_WIDTH,
        contentPadding = PaddingValues(0.dp),
        spacing = 0.dp,
        // Drawn in the plate's outline: laid under its clip as plain rects, the glows showed square past its corners.
        plateModifier = Modifier.drawBehind {
            val outline = eu.emufii.app.ui.theme.CardShape.createOutline(size, layoutDirection, this)
            drawOutline(outline, Brush.radialGradient(listOf(Coral.bright.copy(alpha = 0.10f), Color.Transparent), Offset(size.width * 0.12f, 0f), size.width * 0.45f))
            drawOutline(outline, Brush.radialGradient(listOf(Teal.bright.copy(alpha = 0.12f), Color.Transparent), Offset(size.width * 0.88f, size.height), size.width * 0.50f))
        }
    ) {
        ServerHeader()
        Column(
            Modifier
                .weight(1f, fill = false)
                .fadingScroll()
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ServerList()
        }
    }
}

@Composable
private fun ServerHeader() {
    val measuring by ServerPicker.measuring.collectAsStateWithLifecycle()
    val border = Soft.border()
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(border, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
            .padding(start = 18.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Soft.bg()), contentAlignment = Alignment.Center) {
            GlobeMark(accentUi(), Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.relay_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(R.string.relay_subtitle),
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Row(
            Modifier
                .height(30.dp)
                .skyTap(PillShape) { ServerPicker.remeasureNow() }
                .background(Soft.bg())
                .border(1.dp, Soft.border(), PillShape)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RefreshMark(spinning = measuring, color = MaterialTheme.colorScheme.onSurface)
            Text(
                stringResource(R.string.relay_ping),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ServerList() {
    val options by RelayRegions.options.collectAsStateWithLifecycle()
    val manual by RelayRegions.manual.collectAsStateWithLifecycle()
    val auto by RelayRegions.auto.collectAsStateWithLifecycle()
    val measured = options.any { it.rttMs != null }
    val best = options.firstOrNull { it.region.id == auto }
    val pending = "…"

    ServerRow(
        chosen = manual == null,
        prominent = true,
        onTap = { ServerPicker.pick(0) },
        leading = { chosen -> AutoBadge(chosen) },
        title = stringResource(R.string.relay_auto),
        place = stringResource(R.string.relay_auto_place),
        trailing = {
            val rtt = best?.rttMs
            Text(
                when {
                    best != null && rtt != null -> relayTitle(best.region.id, best.region.name) + " · " + stringResource(R.string.relay_rtt, rtt.roundToInt())
                    measured -> stringResource(R.string.relay_none)
                    else -> pending
                },
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    )
    if (options.isEmpty()) return
    Text(
        stringResource(R.string.relay_list).uppercase(),
        fontSize = 10.5.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.8.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)
    )
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { i, o ->
            val rtt = o.rttMs
            ServerRow(
                chosen = manual == o.region.id,
                prominent = false,
                offline = measured && rtt == null,
                onTap = { ServerPicker.pick(i + 1) },
                leading = { FlagBadge(o.region.id) },
                title = relayTitle(o.region.id, o.region.name),
                place = relayPlace(o.region.id),
                badge = if (manual == null && auto == o.region.id && rtt != null) stringResource(R.string.sessions_relay_in_use) else null,
                trailing = {
                    Text(
                        when {
                            rtt != null -> stringResource(R.string.relay_rtt, rtt.roundToInt())
                            measured -> stringResource(R.string.relay_offline)
                            else -> pending
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        fontSize = 13.sp,
                        fontWeight = if (rtt != null) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (rtt != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        modifier = Modifier.widthIn(min = 56.dp)
                    )
                    SignalBars(rtt)
                }
            )
        }
    }
}

/** `.server-picker-row`: 54 high (64 for Automatic, on a soft plate), flat, the chosen one tinted at 16 %. */
@Composable
private fun ServerRow(
    chosen: Boolean,
    prominent: Boolean,
    onTap: () -> Unit,
    leading: @Composable (Boolean) -> Unit,
    title: String,
    place: String,
    trailing: @Composable () -> Unit,
    offline: Boolean = false,
    badge: String? = null,
) {
    val accent = accentUi()
    val fill by animateColorAsState(
        when {
            chosen -> accent.copy(alpha = 0.16f)
            prominent -> Soft.bg()
            else -> Color.Transparent
        },
        tween(140),
        label = "server-row"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (prominent) 64.dp else 54.dp)
            .skyTap(InsetShape, role = Role.RadioButton, preferred = chosen, onClick = onTap)
            .background(fill)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.alpha(if (offline) 0.45f else 1f)) { leading(chosen) }
        Column(Modifier.weight(1f).alpha(if (offline) 0.45f else 1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    place,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (badge != null) {
                    Text(
                        badge.uppercase(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp,
                        color = accent,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(PillShape)
                            .background(accent.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 1.dp)
                    )
                }
            }
        }
        trailing()
        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            if (chosen) CheckMark(accent, Modifier.size(16.dp))
        }
    }
}

@Composable
private fun AutoBadge(chosen: Boolean) {
    val bg = if (chosen) accentUi() else Soft.hover()
    val ink = if (chosen) onAccentUi() else MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.size(36.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        CompassMark(ink, Modifier.size(18.dp))
    }
}

@Composable
private fun relayTitle(id: String, fallback: String): String = when (id) {
    "eu" -> stringResource(R.string.region_eu)
    "use" -> stringResource(R.string.relay_name_use)
    "usw" -> stringResource(R.string.relay_name_usw)
    "jp" -> stringResource(R.string.relay_name_jp)
    else -> fallback.ifBlank { id }
}

@Composable
private fun relayPlace(id: String): String = when (id) {
    "eu" -> stringResource(R.string.relay_place_eu)
    "use" -> stringResource(R.string.relay_place_use)
    "usw" -> stringResource(R.string.relay_place_usw)
    "jp" -> stringResource(R.string.relay_place_jp)
    else -> ""
}

/** `.signal-bars`: 4 dp bars of 6, 11 and 16, lit by latency in the compatibility colours. */
@Composable
internal fun SignalBars(rtt: Double?) {
    val lit = signalLevel(rtt)
    val on = signalInk(lit)
    val off = Soft.border()
    Row(Modifier.height(16.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        listOf(6.dp, 11.dp, 16.dp).forEachIndexed { i, h ->
            Box(Modifier.width(4.dp).height(h).clip(RoundedCornerShape(2.dp)).background(if (i < lit) on else off))
        }
    }
}

internal fun signalLevel(rtt: Double?): Int = when {
    rtt == null -> 0
    rtt < GOOD_BELOW_MS -> 3
    rtt < WARN_BELOW_MS -> 2
    else -> 1
}

internal fun signalInk(level: Int): Color = when (level) {
    3 -> themeColor("server-sheet.signal-good", 0xFF1FA98B)
    2 -> themeColor("server-sheet.signal-fair", 0xFFC98A12)
    else -> themeColor("server-sheet.signal-poor", 0xFFE5604F)
}

/** The same three bars as a 24-unit glyph: lit by latency, greyed and struck off, or lit one after the other while unknown. */
@Composable
internal fun SignalMark(state: eu.emufii.app.secondscreen.VpsState, rtt: Double?, size: Dp) {
    val ink = MaterialTheme.colorScheme.onSurface
    val waiting = state == eu.emufii.app.secondscreen.VpsState.UNKNOWN ||
        state == eu.emufii.app.secondscreen.VpsState.ONLINE && rtt == null
    val offline = state == eu.emufii.app.secondscreen.VpsState.OFFLINE
    val pulse = if (waiting && rememberAnimationsEnabled()) {
        rememberInfiniteTransition(label = "signal-wait")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(SIGNAL_WAIT_MS, easing = LinearEasing)), label = "signal-wait-t")
    } else null
    val wait = MaterialTheme.colorScheme.onSurfaceVariant
    val lit = signalLevel(rtt)
    val on = signalInk(lit)
    Canvas(
        Modifier
            .size(size)
            .then(if (offline) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else Modifier)
    ) {
        val u = this.size.minDimension / 24f
        SIGNAL_BARS.forEachIndexed { i, (x, top) ->
            val color = when {
                offline -> ink.copy(alpha = 0.22f)
                waiting -> wait.copy(alpha = pulse?.let { barPulse(it.value, i) } ?: 0.2f)
                i < lit -> on
                else -> ink.copy(alpha = 0.16f)
            }
            drawLine(color, Offset(x * u, top * u), Offset(x * u, 19.5f * u), strokeWidth = 3.2f * u, cap = StrokeCap.Round)
        }
        if (offline) {
            drawLine(Color.Black, Offset(3.5f * u, 4f * u), Offset(20.5f * u, 21.5f * u), strokeWidth = 5.2f * u, blendMode = BlendMode.Clear)
            drawLine(themeColor("server-sheet.signal-offline-slash", 0xFF8F8796), Offset(4.5f * u, 5f * u), Offset(19.5f * u, 20.5f * u), strokeWidth = 2.1f * u, cap = StrokeCap.Round)
        }
    }
}

/** Bar i peaks at 0.2 + 0.2 i of the cycle, from 0.2 to full and back by 0.45 + 0.2 i, as `serveur-connexion.svg`. */
private fun barPulse(t: Float, i: Int): Float {
    val rise = 0.2f * i
    val peak = rise + 0.2f
    val fall = peak + 0.25f
    return when {
        t <= rise || t >= fall -> 0.2f
        t <= peak -> 0.2f + 0.8f * (t - rise) / (peak - rise)
        else -> 1f - 0.8f * (t - peak) / (fall - peak)
    }
}

private val SIGNAL_BARS = listOf(6f to 16.2f, 12f to 11.6f, 18f to 6.6f)
private const val SIGNAL_WAIT_MS = 1200

@Composable
private fun GlobeMark(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val u = size.width / 24f
        val s = Stroke(2.2f * u)
        drawCircle(color, 10f * u, center, style = s)
        drawLine(color, Offset(2f * u, 12f * u), Offset(22f * u, 12f * u), s.width)
        drawOval(color, Offset(8f * u, 2f * u), Size(8f * u, 20f * u), style = s)
    }
}

@Composable
private fun CompassMark(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val u = size.width / 24f
        drawCircle(color, 10f * u, center, style = Stroke(2.2f * u))
        val p = Path().apply {
            moveTo(16.24f * u, 7.76f * u)
            lineTo(14.12f * u, 14.12f * u)
            lineTo(7.76f * u, 16.24f * u)
            lineTo(9.88f * u, 9.88f * u)
            close()
        }
        drawPath(p, color, style = Stroke(2.2f * u, join = StrokeJoin.Round))
    }
}

@Composable
private fun CheckMark(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val p = Path().apply {
            moveTo(w * 0.18f, w * 0.52f)
            lineTo(w * 0.40f, w * 0.74f)
            lineTo(w * 0.84f, w * 0.28f)
        }
        drawPath(p, color, style = Stroke(w * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun RefreshMark(spinning: Boolean, color: Color) {
    val moving = rememberAnimationsEnabled()
    val turn = if (spinning && moving) {
        rememberInfiniteTransition(label = "relay-refresh").animateFloat(
            0f, 360f,
            infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "relay-refresh-turn"
        ).value
    } else 0f
    Canvas(Modifier.size(13.dp).rotate(turn)) {
        val w = size.width
        val stroke = w * 0.16f
        val inset = stroke / 2 + w * 0.06f
        drawArc(color, -60f, 300f, false, Offset(inset, inset), Size(w - inset * 2, w - inset * 2), style = Stroke(stroke, cap = StrokeCap.Round))
        val r = (w - inset * 2) / 2
        val a = (-60f) * PI.toFloat() / 180f
        val tip = Offset(w / 2 + r * cos(a), w / 2 + r * sin(a))
        val head = Path().apply {
            moveTo(tip.x - w * 0.22f, tip.y - w * 0.02f)
            lineTo(tip.x + w * 0.02f, tip.y + w * 0.02f)
            lineTo(tip.x - w * 0.02f, tip.y - w * 0.26f)
        }
        drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** `.srv-flag`: 30 by 20, rounded 4, a soft shadow and a hairline; drawn, never an emoji. */
@Composable
internal fun FlagBadge(id: String, width: Dp = FLAG_W, height: Dp = FLAG_H) {
    Canvas(
        Modifier
            .padding(horizontal = 3.dp)
            .shadow(3.dp, FlagShape, ambientColor = FlagShadow, spotColor = FlagShadow)
            .size(width = width, height = height)
            .clip(FlagShape)
    ) {
        when (id) {
            "eu" -> drawEu()
            "use", "usw", "na" -> drawUs()
            "jp" -> drawJp()
            else -> drawRect(themeColor("server-sheet.flag-unknown", 0xFF6B72E0))
        }
        drawRoundRect(Color.Black.copy(alpha = 0.18f), style = Stroke(0.5f * density), cornerRadius = CornerRadius(4.dp.toPx()))
    }
}

/** The desktop's EU flag: twelve dots on a 4.6/16 ring, not stars, readable at 20 px. */
private fun DrawScope.drawEu() {
    drawRect(themeColor("server-sheet.flag-eu-blue", 0xFF2347A8))
    val ring = size.height * 4.6f / 16f
    repeat(12) { i ->
        val a = (i / 12f) * 2f * PI.toFloat()
        drawCircle(themeColor("server-sheet.flag-eu-star", 0xFFFFD43B), size.height * 0.8f / 16f, Offset(center.x + ring * cos(a), center.y + ring * sin(a)))
    }
}

private fun DrawScope.drawUs() {
    drawRect(Color.White)
    val stripe = size.height / 13f
    for (i in 0..12 step 2) drawRect(themeColor("server-sheet.flag-us-red", 0xFFC8303A), topLeft = Offset(0f, i * stripe), size = Size(size.width, stripe))
    drawRect(themeColor("server-sheet.flag-us-blue", 0xFF2B3A75), size = Size(size.width * 10.5f / 24f, stripe * 7))
}

private fun DrawScope.drawJp() {
    drawRect(Color.White)
    drawCircle(themeColor("server-sheet.flag-jp-red", 0xFFBC002D), size.height * 4.6f / 16f, center)
}

private val FlagShape = RoundedCornerShape(4.dp)
private val FlagShadow: Color get() = themeColor("server-sheet.flag-shadow", 0x40090711)
private val FLAG_W = 30.dp
private val FLAG_H = 20.dp
private val PANEL_WIDTH = 480.dp
private const val GOOD_BELOW_MS = 60.0
private const val WARN_BELOW_MS = 130.0
