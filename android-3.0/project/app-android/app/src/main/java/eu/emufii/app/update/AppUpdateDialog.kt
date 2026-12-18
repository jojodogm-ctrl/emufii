package eu.emufii.app.update

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import eu.emufii.app.R
import eu.emufii.app.ds.DsSessionManager
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.party.PartyController
import eu.emufii.app.secondscreen.PanelLent
import eu.emufii.app.secondscreen.SecondScreen
import eu.emufii.app.secondscreen.SecondScreenModel
import eu.emufii.app.ui.Beat
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.PopupClock
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.components.LocalDialogOpen
import eu.emufii.app.ui.components.SkyDialogFrame
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.rememberPopupClock
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.SettingGlyphIcon
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyGlyph
import eu.emufii.app.ui.sky.SkyIcon
import eu.emufii.app.ui.theme.Soft
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.wg.EmufiiWgManager
import eu.emufii.app.wg.WgState
import kotlinx.coroutines.flow.first

@Composable
internal fun showAppUpdateDialog(): Boolean {
    val context = LocalContext.current
    val activity = LocalActivity.current as? ComponentActivity ?: return false
    val updates = remember(context) { AppUpdates.get(context) } ?: return false
    val state by updates.state.collectAsStateWithLifecycle()
    var mounted by remember { mutableStateOf(false) }
    if (state == AppUpdateState.Hidden && !mounted) return false
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updates.refreshPermission()
    }
    val party by PartyController.state.collectAsStateWithLifecycle()
    val tunnel by EmufiiWgManager.state.collectAsStateWithLifecycle()
    val dsManager = remember(context) { DsSessionManager.get(context) }
    val dsSession by dsManager.session.collectAsStateWithLifecycle()
    val canInstall by updates.canInstall.collectAsStateWithLifecycle()
    val launcherVisible by AppForeground.launcherVisible.collectAsStateWithLifecycle()
    val inSession = party.party != null || dsSession != null || PanelLent.upperApp ||
        tunnel !is WgState.Idle && tunnel !is WgState.Error
    val live = state.takeUnless {
        it == AppUpdateState.Hidden || it is AppUpdateState.Offer && it.automatic && (inSession || !launcherVisible || Nav.veiled)
    }
    UpdateWindow(live, inSession, confirm = { pending ->
        activity.lifecycle.withResumed { updates.confirm(activity, pending) }
    }) { shown, clock, verified ->
        DisposableEffect(Unit) {
            mounted = true
            onDispose { mounted = false }
        }
        UpdateDialog(
            shown, canInstall, inSession, clock, verified,
            dismiss = { if (updates.state.value === shown) updates.dismiss() },
            proceed = {
                when (shown) {
                    is AppUpdateState.Offer -> if (!inSession) updates.install(activity, shown) { settings.launch(it) }
                    is AppUpdateState.Installing -> updates.cancelPendingInstall(shown)
                    else -> Unit
                }
            }
        )
    }
    return live != null || mounted
}

@Composable
internal fun UpdateWindow(
    value: AppUpdateState?,
    inSession: Boolean,
    confirm: suspend (AppUpdateState.Confirm) -> Unit,
    content: @Composable (AppUpdateState, PopupClock, () -> Unit) -> Unit
) {
    var held by remember { mutableStateOf<AppUpdateState?>(null) }
    val live = value.takeUnless { it is AppUpdateState.Installing && !it.recovered && it.cancelMessage == null }
    val shown = live ?: held ?: return
    val pending = (live as? AppUpdateState.Confirm)?.takeUnless { inSession }
    var finished by remember(pending) { mutableStateOf(false) }
    var folded by remember(pending) { mutableStateOf(false) }
    val open = live != null && !finished
    val clock = rememberPopupClock(open, closeTogether = beat(Beat.SWAP_IN, Ease.Settle))
    if (open) SideEffect { held = shown }
    LaunchedEffect(open, pending) {
        if (open) return@LaunchedEffect
        snapshotFlow { clock.gone }.first { it }
        held = null
        folded = true
    }
    if (folded && pending != null) {
        LaunchedEffect(pending) { confirm(pending) }
        return
    }
    CompositionLocalProvider(LocalDialogOpen provides open) {
        content(shown, clock) { if (pending != null) finished = true }
    }
}

@Composable
internal fun UpdateDialog(
    shown: AppUpdateState,
    canInstall: Boolean,
    inSession: Boolean,
    clock: PopupClock,
    verified: () -> Unit,
    dismiss: () -> Unit,
    proceed: () -> Unit
) {
    val release = when (shown) {
        is AppUpdateState.Offer -> shown.release
        is AppUpdateState.Staging -> shown.release
        is AppUpdateState.Confirm -> shown.release
        is AppUpdateState.Installing -> shown.release
        else -> null
    }
    val version = when (shown) {
        is AppUpdateState.Confirm -> shown.versionName
        is AppUpdateState.Installing -> shown.versionName
        else -> release?.versionName
    }
    val title = stringResource(R.string.self_update_title)
    val recovering = shown is AppUpdateState.Installing && shown.recovered
    val verifiedUpdate = shown is AppUpdateState.Confirm && !inSession
    val busy = verifiedUpdate || shown == AppUpdateState.Checking || shown is AppUpdateState.Staging ||
        shown is AppUpdateState.Installing && !recovering
    val message = stringResource(when (shown) {
        AppUpdateState.Hidden -> return
        AppUpdateState.Checking -> R.string.self_update_checking
        is AppUpdateState.Message -> shown.text
        is AppUpdateState.Offer -> if (inSession) R.string.self_update_active_session else shown.messageForPermission(canInstall)
        is AppUpdateState.Staging -> R.string.self_update_downloading
        is AppUpdateState.Confirm -> if (inSession) R.string.self_update_active_session else R.string.self_update_continue
        is AppUpdateState.Installing -> if (shown.recovered) R.string.self_update_pending else R.string.self_update_installing
    })
    val action = when {
        recovering -> R.string.self_update_cancel_pending
        inSession -> null
        shown !is AppUpdateState.Offer -> null
        !canInstall -> R.string.self_update_settings
        shown.message == R.string.self_update_failed -> R.string.ra_retry
        else -> R.string.self_update_download
    }
    val close = when {
        shown is AppUpdateState.Confirm -> R.string.common_cancel
        version == null -> R.string.common_close
        else -> R.string.self_update_later
    }
    DisposableEffect(title, message) {
        val token = SecondScreen.putAside(SecondScreenModel.Asking(title = title, detail = message, social = false))
        onDispose { SecondScreen.takeBack(token) }
    }
    val layout = LocalSkyLayout.current
    val font = LocalDensity.current.fontScale
    val notes = release?.highlights.orEmpty()
    val wide = version != null && notes.isNotEmpty() && layout.width >= 700.dp && layout.height >= 380.dp && font <= 1.3f
    val open = LocalDialogOpen.current
    val target = if (busy) 1f else 0f
    val morph = remember { Animatable(target) }
    val spec = beat<Float>(if (busy) 350 else 280, LinearEasing)
    LaunchedEffect(target) { morph.animateTo(target, spec) }
    val moving by remember(target) { derivedStateOf { morph.value != target } }
    val settled by remember(clock) { derivedStateOf { clock.settled } }
    val blocked = !open || busy || moving || !settled
    SkyDialogFrame(
        clock = clock,
        onDismiss = { if (!blocked) dismiss() },
        dismissOnOutside = !blocked,
        maxWidth = if (wide) 660.dp else 490.dp,
        contentPadding = PaddingValues(0.dp),
        spacing = 0.dp
    ) {
        val layer = LocalNavLayer.current
        val parentHold = LocalNavHold.current
        val hold = remember(parentHold) { derivedStateOf { parentHold?.value == true || morph.value > 0f } }
        NavBack(enabled = blocked) {}
        LaunchedEffect(layer, busy, moving, open) {
            if (open && layer === Nav.topLayer) {
                Nav.stopHold()
                if (!busy && !moving) Nav.landOnPage()
            }
        }
        val input = Modifier.onPreviewKeyEvent { blocked }
            .pointerInput(blocked) {
                if (blocked) awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        Box(Modifier.fillMaxWidth().then(input)) {
            if (wide) Box(Modifier.matchParentSize()) { UpdateArtwork(version) }
            Column(
                Modifier.padding(start = if (wide) ART_WIDTH else 0.dp).padding(horizontal = 24.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                UpdateHeading(title, if (wide) null else version)
                if (notes.isNotEmpty()) {
                    Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        notes.take(2).forEachIndexed { index, text ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (index == 0) SkyIcon(SkyGlyph.Library, accentUi())
                                else SettingGlyphIcon(SettingGlyph.Gamepad, accentUi())
                                Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        HorizontalDivider(color = Soft.border())
                    }
                }
                UpdateMessage(message, wide)
                CompositionLocalProvider(LocalNavHold provides hold) {
                    UpdateControls(
                        morph, shown, if (busy) null else UpdateActions(close, action, recovering),
                        verifiedUpdate, verified,
                        dismiss = { if (!blocked) dismiss() },
                        proceed = { if (!blocked) proceed() }
                    )
                }
            }
        }
    }
}
