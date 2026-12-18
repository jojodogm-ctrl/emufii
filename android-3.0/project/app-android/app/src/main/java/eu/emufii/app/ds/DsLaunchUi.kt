package eu.emufii.app.ds

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.profile.AvatarSync
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.ui.components.FramedAvatar
import eu.emufii.app.ui.components.ownFrame
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.GlintLine
import eu.emufii.app.ui.screens.library.CoverArt
import eu.emufii.app.ui.screens.library.HeroBackdrop
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.color
import eu.emufii.dshle.DsRuntimeUiState

@Composable
internal fun DsLaunchProgress(message: String, color: Color = LocalContentColor.current) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(message, Modifier.testTag("ds-player-status").semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = color, textAlign = TextAlign.Center)
        GlintLine(moving = rememberAnimationsEnabled(), done = null,
            track = color.copy(alpha = .12f), glint = SkyTone.Teal.color(),
            modifier = Modifier.fillMaxWidth(.7f).progressSemantics())
    }
}

@Composable
internal fun DsLaunchOverlay(
    visible: Boolean,
    dual: Boolean,
    lower: Boolean,
    @StringRes message: Int,
    runtime: DsRuntimeUiState? = null,
    cancel: () -> Unit,
) {
    val duration = if (rememberAnimationsEnabled()) 220 else 0
    AnimatedVisibility(visible, enter = EnterTransition.None, exit = fadeOut(tween(duration))) {
        val context = LocalContext.current
        val current by remember(context) { DsSessionManager.get(context).session }.collectAsStateWithLifecycle()
        val session = current?.takeIf { runtime == null || it.code == runtime.roomCode }
        DsLaunchContent(session, session?.title ?: runtime?.title ?: "Nintendo DS", dual, lower, message, visible, cancel, runtime)
    }
}

@Composable
internal fun DsLaunchContent(
    session: DsSessionView?,
    title: String,
    dual: Boolean,
    lower: Boolean,
    @StringRes message: Int,
    visible: Boolean,
    cancel: () -> Unit,
    runtime: DsRuntimeUiState? = null,
) {
    val rom = remember(session?.rom) { session?.rom?.toRom() }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.surface).testTag("ds-launch")
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
        contentAlignment = Alignment.Center) {
        HeroBackdrop(rom, Modifier.matchParentSize(), floorFrom = 1f, softDp = 14f)
        Box(Modifier.matchParentSize().background(colors.surface.copy(alpha = .66f)))
        val compact = maxHeight < 360.dp
        val showProgress = !dual || lower
        val wide = maxWidth >= 520.dp && maxWidth > maxHeight && !dual
        val coverSize = minOf(maxWidth * .32f, maxHeight * (if (wide || dual) .44f else .30f), 196.dp)
        Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            if (wide && rom != null) CoverArt(rom, Modifier.size(coverSize))
            Column(Modifier.widthIn(max = 320.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
                if (!wide && !lower && rom != null) CoverArt(rom, Modifier.size(coverSize))
                Text(title, style = MaterialTheme.typography.titleLarge, color = colors.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                if (!lower && session != null) LaunchPlayers(session, runtime)
                if (showProgress) {
                    DsLaunchProgress(stringResource(message), colors.onSurface)
                    TextButton(onClick = cancel, enabled = visible, modifier = Modifier.testTag("ds-launch-cancel")) {
                        Text(stringResource(R.string.ds_player_stop_preparation))
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchPlayers(session: DsSessionView, runtime: DsRuntimeUiState?) {
    val context = LocalContext.current
    val profile by remember(context) { ProfileStore(context).profile }.collectAsStateWithLifecycle()
    val pictures by AvatarSync.get(context).memberFiles.collectAsStateWithLifecycle()
    val size = 36.dp
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FramedAvatar(profile.name, profile.avatarFile, size, ownFrame())
        if (runtime != null && runtime.players.isNotEmpty()) {
            runtime.players.filter { it.seat != runtime.playerSeat }.forEach { player ->
                val member = session.memberFor(player)
                FramedAvatar(member?.name ?: player.name, pictures[member?.id], size, member?.frame)
            }
        } else {
            session.members.filter { it.id != session.me && it.id != profile.id }.forEach { member ->
                FramedAvatar(member.name, pictures[member.id], size, member.frame)
            }
        }
    }
}
