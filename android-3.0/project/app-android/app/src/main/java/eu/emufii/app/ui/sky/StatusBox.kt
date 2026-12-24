package eu.emufii.app.ui.sky

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import eu.emufii.app.ui.FrostKind
import eu.emufii.app.ui.dual.dualScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.togetherWith
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.Beat
import eu.emufii.app.ui.Ease
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.ui.theme.ErrorDark
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.themeBlock
import kotlinx.coroutines.delay
import java.util.Date

/**
 * Wi-Fi, battery and time against the top screen's corner, top right on the library and bottom right on the other
 * pages, on one screen. Pages keep [STATUS_BOX_WIDTH] by [STATUS_BOX_HEIGHT] free there. With the panel on it moves to
 * the panel's top-left corner.
 */
@Composable
fun StatusBox() {
    QuickPanelHost()
    if (dualScreen()) return
    val layout = LocalSkyLayout.current
    val safe = safePadding()
    val dir = LocalLayoutDirection.current
    val density = LocalDensity.current
    val end = safe.calculateEndPadding(dir)
    val dock = layout.hasRail && docked(STATUS)
    // Between pages the notch fades out of one corner and into the other: it never slides across the screen. The
    // corner follows the page chosen: waiting for the library to compose and claim the top one, it showed for a few
    // frames in the bottom corner on the way back from the settings, then jumped up.
    androidx.compose.animation.AnimatedContent(
        targetState = if (StatusSpot.hidden) null else StatusSpot.library && layout.hasRail,
        // On the pages' own beat: the library let go of its corner only once it had faded out, and the notch then
        // jumped in 160 ms over a page already settled.
        transitionSpec = {
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Beat.PAGE_IN, Beat.PAGE_OVERLAP, Ease.Dissolve)) togetherWith
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(Beat.PAGE_OUT, easing = Ease.Dissolve))
        },
        label = "status-spot",
        modifier = Modifier.fillMaxSize(),
    ) { top ->
        // Empty, the page without a notch still fills the screen: sized to nothing, it shrank the notch fading out and
        // cut it.
        if (top == null) {
            Box(Modifier.fillMaxSize())
            return@AnimatedContent
        }
        val live = when {
            dock && top && StatusSpot.topPadding == null ->
                StatusStand(DockShape(DOCK_CORNER, top = true, end = true), inner = PaddingValues(end = end, top = safe.calculateTopPadding()))
            dock && !top -> StatusStand(DockShape(DOCK_CORNER, bottom = true, end = true), inner = PaddingValues(end = end, bottom = barInset()))
            top -> StatusStand(Loose, outer = PaddingValues(end = end + EDGE, top = StatusSpot.topPadding ?: railMargin()))
            else -> StatusStand(Loose, outer = PaddingValues(end = end + EDGE,
                bottom = safe.calculateBottomPadding() + if (layout.hasRail) EDGE else barFootprint(density)))
        }
        // Fading out, the notch keeps the place it stood at: the settings drop the rail, and the corner it was leaving
        // moved under it.
        val held = remember { arrayOf(live) }
        val staying = transition.targetState == androidx.compose.animation.EnterExitState.Visible
        if (staying) held[0] = live
        Box(Modifier.fillMaxSize(), contentAlignment = if (top) Alignment.TopEnd else Alignment.BottomEnd) {
            StatusPlate(held[0], Modifier.themeBlock(STATUS), anchors = staying)
        }
    }
}

/** Where the notch stands: against the screen's corner, what it holds kept [inner] clear of a cutout or a bar, or [outer] off it. */
private class StatusStand(val shape: Shape, val outer: PaddingValues = PaddingValues(0.dp), val inner: PaddingValues = PaddingValues(0.dp))

private val DOCK_CORNER = 13.dp
private val Loose = RoundedCornerShape(LabelCorner)
private val PanelStand = StatusStand(DockShape(DOCK_CORNER, start = true, top = true))

/** [library]: the page that wants the notch in the top-right corner, over its art. [hidden]: the settings and the friends popup, whose plates take its room. */
object StatusSpot {
    /** A page with its own strip along the top edge (the onboarding's chapters) sets the notch level with it. */
    var topPadding by mutableStateOf<androidx.compose.ui.unit.Dp?>(null)
    var hidden by mutableStateOf(false)
    /** The shell's page is the library: false as soon as another page is chosen, while the library still fades out. */
    var library by mutableStateOf(true)
}

/** How many panel pages draw the status box in their own room; the panel's other faces get it from [PanelStatusOver]. */
internal object PanelStatus {
    var inPage by mutableIntStateOf(0)
}

/**
 * Two screens: the status box in the panel's top-left corner, drawn where the page calls it, right over its room, so
 * the page's plates, popups and veils cover it as they cover the room. The page keeps [PANEL_STATUS_CLEAR] free above
 * its plates on that side.
 */
@Composable
fun PanelStatusBox() {
    NoPanelStatus()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
        StatusPlate(PanelStand)
    }
}

/** A panel page without the status box: the host leaves it out too. */
@Composable
fun NoPanelStatus() {
    DisposableEffect(Unit) {
        PanelStatus.inPage++
        onDispose { PanelStatus.inPage-- }
    }
}

/** The panel host's: over a face that has no room of its own to hold it. */
@Composable
fun PanelStatusOver() {
    if (!dualScreen() || PanelStatus.inPage > 0) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
        StatusPlate(PanelStand)
    }
}

/** The notch: ZR or a finger opens its popup of quick settings ([QuickPanel]), grown out of it. */
@Composable
private fun StatusPlate(stand: StatusStand, modifier: Modifier = Modifier, anchors: Boolean = true) {
    val battery = rememberBattery()
    val wifi = rememberWifi()
    val time = rememberClock()
    Row(
        Modifier
            .padding(stand.outer)
            .then(modifier)
            .height(STATUS_BOX_HEIGHT + stand.inner.calculateTopPadding() + stand.inner.calculateBottomPadding())
            .onGloballyPositioned {
                // The notch fading out of the corner it leaves is not the one the popup grows out of.
                if (!anchors) return@onGloballyPositioned
                val bounds = it.boundsInRoot()
                val window = it.findRootCoordinates().size
                QuickPanel.notch = bounds
                QuickPanel.notchRight = bounds.center.x > window.width / 2f
                QuickPanel.notchLow = bounds.center.y > window.height / 2f
            }
            .labelPlate(stand.shape, FrostKind.Status)
            .clip(stand.shape)
            .tap(sound = {}) { QuickPanel.toggle() }
            .padding(stand.inner)
            .padding(start = 8.dp, end = 14.dp)
            .semantics { contentDescription = "${battery.percent} % · $time" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val ink = MaterialTheme.colorScheme.onSurface
        Box {
            eu.emufii.app.ui.screens.library.KeyFace("ZR", 22.dp, ink.copy(alpha = 0.14f), ink, 10.sp)
            // Something waits in the notch's notifications.
            val waiting by eu.emufii.app.notify.SystemNotes.notes.collectAsState()
            if (waiting.isNotEmpty()) Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 3.dp, y = (-3).dp)
                    .size(8.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(eu.emufii.app.ui.theme.accentUi())
            )
        }
        WifiGlyph(wifi, ink, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            BatteryGlyph(battery, ink)
            Text(
                "${battery.percent}%",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Text(
            time,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            fontSize = 14.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.sp,
            color = ink,
            maxLines = 1
        )
    }
}

private data class Battery(val percent: Int, val charging: Boolean)

@Composable
private fun rememberBattery(): Battery {
    val context = LocalContext.current
    var state by remember { mutableStateOf(readBattery(context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                state = readBattery(intent)
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return state
}

private fun readBattery(intent: Intent?): Battery {
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val percent = if (level >= 0 && scale > 0) level * 100 / scale else 0
    return Battery(percent, status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
}

/** 0 for no Wi-Fi, else 1 to 3 bars from the signal, from the default network's capabilities (no location permission). */
@Composable
internal fun rememberWifi(): Int {
    val context = LocalContext.current
    var bars by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                bars = if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) 0 else when {
                    // A VPN over Wi-Fi (Emufii's own tunnel) carries the transport but no strength.
                    caps.signalStrength == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED -> 3
                    caps.signalStrength >= -60 -> 3
                    caps.signalStrength >= -72 -> 2
                    else -> 1
                }
            }

            override fun onLost(network: Network) {
                bars = 0
            }
        }
        runCatching { manager?.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { manager?.unregisterNetworkCallback(callback) } }
    }
    return bars
}

@Composable
private fun rememberClock(): String {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            // To the next minute, so the figure turns with the system's.
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            now = System.currentTimeMillis()
        }
    }
    return remember(now) { DateFormat.getTimeFormat(context).format(Date(now)) }
}

/** Three arcs and a dot on the 24-unit grid of [SkyIcon]; no Wi-Fi greys them all under a slash. */
@Composable
private fun WifiGlyph(bars: Int, on: Color, off: Color) {
    val plate = labelInk()
    Canvas(Modifier.size(GLYPH_SIZE)) {
        val unit = size.minDimension / 24f
        scale(unit, unit, pivot = Offset.Zero) {
            val c = Offset(12f, 18.6f)
            for (i in 1..3) {
                val r = WIFI_RADII[i - 1]
                drawArc(
                    color = if (bars >= i) on else off,
                    startAngle = 220f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(c.x - r, c.y - r),
                    size = Size(r * 2, r * 2),
                    style = Stroke(GLYPH_STROKE, cap = StrokeCap.Round)
                )
            }
            drawCircle(if (bars > 0) on else off, 1.6f, c)
            if (bars == 0) {
                // Cut out of the arcs in the plate's ink, so the slash reads apart from them.
                drawLine(plate, Offset(4f, 4f), Offset(20f, 20f), GLYPH_STROKE + 3f, StrokeCap.Round)
                drawLine(on, Offset(4f, 4f), Offset(20f, 20f), GLYPH_STROKE, StrokeCap.Round)
            }
        }
    }
}

/** Drawn at the Wi-Fi glyph's weight: the same stroke on the same 24-unit scale. */
@Composable
private fun BatteryGlyph(battery: Battery, ink: Color) {
    // Low reads red even plugged in: the bolt alone says it charges.
    val fill = when {
        battery.percent <= 15 -> ErrorDark
        battery.charging -> GoodDark
        else -> ink
    }
    // Offscreen, so the bolt's rim can cut through the body and the fill on any plate.
    Canvas(Modifier.size(width = 22.dp, height = 12.dp).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val stroke = GLYPH_STROKE * GLYPH_SIZE.toPx() / 24f
        val half = stroke / 2f
        val nub = 2.dp.toPx()
        val body = Size(size.width - nub - 1.dp.toPx(), size.height)
        drawRoundRect(
            ink,
            topLeft = Offset(half, half),
            size = Size(body.width - stroke, body.height - stroke),
            cornerRadius = CornerRadius(3.5.dp.toPx() - half),
            style = Stroke(stroke)
        )
        drawRoundRect(
            ink,
            topLeft = Offset(size.width - nub, size.height * 0.32f),
            size = Size(nub, size.height * 0.36f),
            cornerRadius = CornerRadius(nub / 2f)
        )
        val inset = stroke + 1.5.dp.toPx()
        val w = (body.width - inset * 2) * (battery.percent.coerceIn(0, 100) / 100f)
        if (w > 0f) drawRoundRect(fill, topLeft = Offset(inset, inset), size = Size(w, body.height - inset * 2), cornerRadius = CornerRadius(1.5.dp.toPx()))
        if (battery.charging) {
            val bw = 7.dp.toPx()
            val bh = size.height - 1.dp.toPx()
            val left = (body.width - bw) / 2f
            val top = (size.height - bh) / 2f
            val bolt = Path().apply {
                BOLT.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(left + x * bw, top + y * bh) else lineTo(left + x * bw, top + y * bh) }
                close()
            }
            drawPath(bolt, Color.Black, style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round), blendMode = BlendMode.Clear)
            drawPath(bolt, ink)
        }
    }
}

private val BOLT = listOf(0.62f to 0f, 0.05f to 0.58f, 0.44f to 0.58f, 0.34f to 1f, 0.95f to 0.4f, 0.56f to 0.4f)

private val GLYPH_SIZE = 18.dp
private const val GLYPH_STROKE = 2.1f
private val WIFI_RADII = floatArrayOf(5.2f, 9.4f, 13.6f)

val STATUS_BOX_HEIGHT = 36.dp

/** Where the status box ends under the window's top, on the library. */
@Composable
internal fun statusBoxFoot(): Dp =
    (StatusSpot.topPadding ?: if (docked(STATUS)) safePadding().calculateTopPadding() else railMargin()) + STATUS_BOX_HEIGHT

/** How far above the window's foot the status box ends: without a rail it stands over the bottom bar's place, with the panel on it is not there. */
@Composable
internal fun statusBoxTop(): Dp {
    val layout = LocalSkyLayout.current
    val density = LocalDensity.current
    if (dualScreen()) return safePadding().calculateBottomPadding()
    return safePadding().calculateBottomPadding() + (if (layout.hasRail) EDGE else barFootprint(density)) + STATUS_BOX_HEIGHT
}
val STATUS_BOX_WIDTH = 220.dp
private const val STATUS = "shell.status"
/** The status box's gap to the screen's corner on one screen; pages line their bottom-right controls up with it. */
val STATUS_BOX_EDGE = 8.dp
private val EDGE = STATUS_BOX_EDGE
val PANEL_STATUS_EDGE = 12.dp
val PANEL_STATUS_CLEAR = PANEL_STATUS_EDGE + STATUS_BOX_HEIGHT + 10.dp
/** Where a line sharing the panel's top row with the status box may start. */
val PANEL_STATUS_END = PANEL_STATUS_EDGE + STATUS_BOX_WIDTH + 8.dp

