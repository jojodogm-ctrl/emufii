package eu.emufii.app.party

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.ui.GlassPane
import eu.emufii.app.ui.OverAll
import eu.emufii.app.ui.dual.DualOverlay
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.NavPanelOf
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.screens.library.GrowCard
import eu.emufii.app.ui.screens.library.PopupHeader
import kotlin.math.roundToInt

@Composable
internal fun LauncherVoice(modifier: Modifier = Modifier, profile: (@Composable () -> Unit)? = null) {
    val active by VoiceSession.state.collectAsStateWithLifecycle()
    val call = active ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        profile?.invoke()
        LauncherVoiceBubble(call)
    }
}

@Composable
internal fun LauncherVoiceBubble(call: VoiceContext) {
    var open by remember(call.accountId) { mutableStateOf(false) }
    var folding by remember(call.accountId) { mutableStateOf(false) }
    var bubble by remember { mutableStateOf<Rect?>(null) }
    val owner = remember {
        object : NavOwner() {
            override fun origin() = itemRect(0)
            override fun move(dir: NavDir) = dir == NavDir.Down && Nav.focusPageBelow()
        }
    }
    VoiceBubble(call, onOpen = { open = true },
        modifier = Modifier.navTarget(owner = owner, focusable = false, shape = CircleShape, ringWidth = 3.dp,
            ringMax = 4.dp, landing = false, onActivate = { open = true }),
        pillModifier = Modifier.navItem(owner, 0).onGloballyPositioned { bubble = it.boundsInRoot() },
    )
    if (!open && !folding) return
    val lower = dualScreen()
    val close = { open = false }
    val menu: @Composable () -> Unit = {
        val anchor = bubble.takeUnless { lower }
        VoiceMenuPlacement(lower, anchor, close) {
            VoiceMenuCard(call.title, call.countLabel(), close, open, anchor, onProgress = { folding = it > 0f }) {
                VoiceControls(call, lower, stringResource(R.string.common_close))
            }
        }
    }
    NavLayer(onBack = close) {
        val locals = currentCompositionLocalContext
        OverAll {
            CompositionLocalProvider(locals) {
                GlassPane { if (lower) VoiceDismissLayer(close) else menu() }
            }
        }
        if (lower) {
            val home = LocalNavLayer.current
            DualOverlay { NavPanelOf(home) { menu() } }
        }
    }
}

@Composable
internal fun VoiceMenuPlacement(lower: Boolean, anchor: Rect?, onClose: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        VoiceDismissLayer(onClose)
        Box(Modifier.layout { measurable, constraints ->
            val gap = 8.dp.roundToPx()
            val width = minOf((if (lower) 384.dp else 336.dp).roundToPx(), (constraints.maxWidth - 2 * gap).coerceAtLeast(0))
            val height = (constraints.maxHeight - 2 * gap).coerceAtLeast(0)
            val card = measurable.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = height))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val endX = (constraints.maxWidth - card.width - gap).coerceAtLeast(gap)
                val endY = (constraints.maxHeight - card.height - gap).coerceAtLeast(gap)
                val x = if (lower) (constraints.maxWidth - card.width) / 2
                    else if (layoutDirection == LayoutDirection.Ltr) anchor?.left?.roundToInt() ?: gap
                    else anchor?.right?.roundToInt()?.minus(card.width) ?: endX
                val y = if (lower) (constraints.maxHeight - card.height) / 2
                    else (anchor?.bottom?.roundToInt() ?: 56.dp.roundToPx()) + gap
                card.place(x.coerceIn(gap, endX), y.coerceIn(gap, endY))
            }
        }, propagateMinConstraints = true) { content() }
    }
}

@Composable
private fun VoiceDismissLayer(onClose: () -> Unit) {
    Spacer(Modifier.fillMaxSize().pointerInput(onClose) { detectTapGestures { onClose() } })
}

@Composable
internal fun VoiceMenuCard(
    title: String, subtitle: String, onClose: () -> Unit, open: Boolean = true, anchor: Rect? = null,
    onProgress: (Float) -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) {
    GrowCard(open, anchor, Color.Transparent, onProgress, Modifier.fillMaxWidth()
        .pointerInput(Unit) { detectTapGestures { } }
        .semantics { paneTitle = title; dismiss { onClose(); true } }) {
        PopupHeader(title, subtitle, Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 4.dp))
        content()
    }
}

@Composable
internal fun VoiceContext.countLabel() = stringResource(R.string.bubbles_count, participants.count { it.voice == VoiceMode.EMUFII })
