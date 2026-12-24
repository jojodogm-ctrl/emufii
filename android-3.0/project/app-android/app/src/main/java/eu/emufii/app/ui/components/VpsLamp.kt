package eu.emufii.app.ui.components

import eu.emufii.app.ui.theme.themeColor

import eu.emufii.app.ui.nav.navTarget
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.RelayRegion
import eu.emufii.app.network.RelayRegions
import eu.emufii.app.secondscreen.VpsState
import eu.emufii.app.secondscreen.VpsStatus
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.ErrorDark
import eu.emufii.app.ui.theme.ErrorLight
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

object ServerPicker {
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open.asStateFlow()

    private val _measuring = MutableStateFlow(false)
    val measuring: StateFlow<Boolean> = _measuring.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client by lazy { CoordinatorClient() }
    private var measureJob: Job? = null

    fun openMenu() {
        _open.value = true
        measure { RelayRegions.refresh(client); RelayRegions.remeasure() }
    }

    /** The figures stay on screen while this runs; only the refresh mark turns. */
    fun remeasureNow() {
        measure {
            if (RelayRegions.options.value.isEmpty()) RelayRegions.refresh(client, force = true)
            else RelayRegions.remeasure()
        }
    }

    private fun measure(block: suspend () -> Unit) {
        if (measureJob?.isActive == true) return
        measureJob = scope.launch {
            _measuring.value = true
            try {
                block()
            } finally {
                _measuring.value = false
            }
        }
    }

    fun close() {
        _open.value = false
    }

    fun pick(entry: Int) {
        val options = RelayRegions.options.value
        RelayRegions.setManual(if (entry == 0) null else options.getOrNull(entry - 1)?.region?.id)
        _open.value = false
    }
}

enum class LampLabel {
    FULL,

    /** The round-trip under the dot, for the bottom navigation. */
    LATENCY,

    NONE
}

@Composable
fun VpsLamp(
    modifier: Modifier = Modifier,
    dotSize: Dp = 15.dp,
    label: LampLabel = LampLabel.FULL,
    bars: Boolean = false,
    shape: Shape = PillShape,
    bare: DpSize = DpSize(48.dp, 48.dp),
    labelProgress: Float = 1f,
) {
    LaunchedEffect(Unit) { VpsStatus.keepPolling() }

    val state by VpsStatus.state.collectAsStateWithLifecycle()
    val dark = LocalEmufiiDarkTheme.current
    val options by RelayRegions.options.collectAsStateWithLifecycle()
    val manual by RelayRegions.manual.collectAsStateWithLifecycle()
    val auto by RelayRegions.auto.collectAsStateWithLifecycle()
    val open by ServerPicker.open.collectAsStateWithLifecycle()
    val client = remember { CoordinatorClient() }
    LaunchedEffect(Unit) {
        RelayRegions.refresh(client)
        // The figure follows the player's Wi-Fi: the region list stays cached, the ping does not. Behind an emulator
        // nobody reads it, and it went on pinging every relay.
        eu.emufii.app.notify.AppForeground.visible.collectLatest { visible ->
            while (visible) {
                delay(REMEASURE_MS)
                RelayRegions.remeasure()
            }
        }
    }
    val current = RelayRegions.resolved(options, manual, auto) ?: options.firstOrNull()?.region?.id

    val rtt = options.firstOrNull { it.region.id == current }?.rttMs
    val target = when (state) {
        VpsState.ONLINE -> latencyColor(rtt, dark)
        VpsState.OFFLINE -> if (dark) ErrorDark else ErrorLight
        VpsState.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val tone by animateColorAsState(target, tween(500), label = "lamp-tone")
    val breath = if (!bars && state != VpsState.UNKNOWN) eu.emufii.app.ui.rememberSlowClock() else null

    val interaction = remember { MutableInteractionSource() }
    DisposableEffect(Unit) { onDispose { ServerPicker.close() } }

    val latency = rtt?.let { stringResource(R.string.relay_rtt, it.roundToInt()) }
    val status = stringResource(
        when (state) {
            VpsState.ONLINE -> R.string.panel_vps_online
            VpsState.OFFLINE -> R.string.panel_vps_offline
            VpsState.UNKNOWN -> R.string.panel_vps_unknown
        }
    )
    val named = stringResource(R.string.panel_vps) + " · " + (latency.takeIf { state == VpsState.ONLINE } ?: status)
    val chrome = Modifier
        .navTarget(shape = shape, name = named.takeIf { label != LampLabel.FULL || labelProgress == 0f })
        .clip(shape)
        .tap(interactionSource = interaction, indication = null) {
            if (open) ServerPicker.close() else ServerPicker.openMenu()
        }
    val dot = @Composable {
        Box(
            modifier = Modifier
                .size(dotSize)
                .drawBehind {
                    if (breath != null) {
                        val glow = eu.emufii.app.ui.slowBreath(breath.value)
                        val r = size.minDimension * 1.15f
                        drawCircle(
                            Brush.radialGradient(
                                listOf(tone.copy(alpha = 0.26f * glow), tone.copy(alpha = 0f)),
                                center = center,
                                radius = r
                            ),
                            radius = r
                        )
                    }
                }
                .drawBehind {
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.6f).compositeOver(tone), tone),
                            center = androidx.compose.ui.geometry.Offset(size.width * 0.35f, size.height * 0.3f),
                            radius = size.minDimension * 0.75f
                        )
                    )
                }
        )
    }
    val mark: @Composable () -> Unit = if (bars) { { SignalMark(state, rtt, dotSize) } } else dot
    val where = options.firstOrNull { it.region.id == current }?.let { regionName(it.region) }
    val spoken = stringResource(R.string.panel_vps) + ": " +
        listOfNotNull(status, where, latency.takeIf { state == VpsState.ONLINE }).joinToString(" · ")

    Box(modifier) {
        val bareMark = label != LampLabel.FULL
        val inset = if (bareMark) 6.dp else lerp((bare.width - dotSize) / 2, 10.dp, labelProgress)
        Row(
            modifier = chrome
                .clearAndSetSemantics {
                    contentDescription = spoken
                    role = Role.Button
                }
                .sizeIn(minWidth = if (bareMark) bare.width else 0.dp, minHeight = if (bareMark) bare.height else 0.dp)
                .padding(horizontal = inset, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp * labelProgress, Alignment.CenterHorizontally)
        ) {
            // One Row for every label: a lamp that changes label while focused keeps its focus.
            if (label == LampLabel.LATENCY) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    mark()
                    Text(
                        latency ?: stringResource(R.string.panel_vps_unknown),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                mark()
                // `.rail-server .rail-text`: 13 black over 11.5 semi-bold in the secondary ink.
                if (label == LampLabel.FULL) Column(Modifier.graphicsLayer { alpha = labelProgress }) {
                    Text(
                        stringResource(R.string.panel_vps),
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip
                    )
                    Text(
                        listOfNotNull(status, where, latency.takeIf { state == VpsState.ONLINE }).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }
    }
}

@Composable
internal fun regionName(r: RelayRegion): String = when (r.id) {
    "eu" -> stringResource(R.string.region_eu)
    "use" -> stringResource(R.string.region_use)
    "usw" -> stringResource(R.string.region_usw)
    "jp" -> stringResource(R.string.region_jp)
    else -> r.name.ifBlank { r.id }
}

internal fun latencyColor(rtt: Double?, dark: Boolean): Color = when {
    rtt == null || rtt < 60 -> if (dark) GoodDark else GoodLight
    rtt < 130 -> themeColor("vps-lamp.latency-fair", 0xFFF2B233)
    else -> if (dark) ErrorDark else ErrorLight
}


/** How often the lamp re-pings the relays while it is on screen. */
private const val REMEASURE_MS = 15_000L
