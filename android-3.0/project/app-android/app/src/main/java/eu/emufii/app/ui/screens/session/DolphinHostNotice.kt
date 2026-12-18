package eu.emufii.app.ui.screens.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console
import eu.emufii.app.session.Session
import eu.emufii.app.ui.components.GhostButton
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.ui.components.PadDialogText

internal class DolphinHostNotice(role: Session.Role, console: Console?, assistedGuest: Boolean = false) {
    val gameCube = console == Console.GAMECUBE
    val message = when {
        role != Session.Role.HOST || console?.backend != Backend.DOLPHIN -> null
        gameCube -> R.string.dolphin_host_gamecube
        console == Console.WII -> R.string.dolphin_host_wii
        else -> null
    }
    private val guestCheck = assistedGuest && role == Session.Role.GUEST && console?.backend == Backend.DOLPHIN
    var allowed by mutableStateOf(message == null && !guestCheck)
        private set
    private var cancelled = false

    fun accept() {
        if (!cancelled) allowed = true
    }

    fun cancel(leave: () -> Unit) {
        if (allowed || cancelled) return
        cancelled = true
        leave()
    }
}

@Composable
internal fun DolphinHostNoticeDialog(notice: DolphinHostNotice, onLeave: () -> Unit) {
    val message = notice.message
    val cancel = { notice.cancel(onLeave) }
    PadDialog(
        title = stringResource(if (message == null) R.string.session_dolphin_replace_title else R.string.dolphin_host_title),
        onDismiss = cancel,
        dismissOnOutside = false,
        actions = {
            GhostButton(label = stringResource(R.string.common_cancel), onClick = cancel)
            GhostButton(label = stringResource(R.string.dolphin_host_continue), onClick = notice::accept)
        }
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (message != null) {
                PadDialogText(stringResource(message))
                PadDialogText(stringResource(R.string.dolphin_host_check))
            }
            if (notice.gameCube) {
                PadDialogText(stringResource(R.string.session_dolphin_gc_slots))
                PadDialogText(stringResource(R.string.session_dolphin_gc_ports))
            }
            PadDialogText(stringResource(R.string.session_dolphin_replace_check))
            PadDialogText(stringResource(R.string.session_dolphin_restore_hint))
        }
    }
}

internal class DolphinRoomCheck {
    class Request

    private var pending: Request? = null
    var prompt by mutableStateOf<Request?>(null)
        private set

    fun opened() {
        prompt = null
        pending = Request()
    }

    fun returned() {
        prompt = pending
    }

    fun accept(request: Request, ready: Boolean, currentRoom: Boolean): Boolean {
        if (request !== prompt) return false
        reset()
        return ready && currentRoom
    }

    fun reset() {
        pending = null
        prompt = null
    }
}

@Composable
internal fun DolphinRoomDialog(onAnswer: (Boolean) -> Unit) {
    val decline = { onAnswer(false) }
    PadDialog(
        title = stringResource(R.string.session_dolphin_verify_title),
        onDismiss = decline,
        dismissOnOutside = false,
        actions = {
            GhostButton(label = stringResource(R.string.session_dolphin_not_ready), onClick = decline)
            GhostButton(label = stringResource(R.string.session_dolphin_room_ready), onClick = { onAnswer(true) })
        }
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PadDialogText(stringResource(R.string.session_dolphin_verify_room))
            PadDialogText(stringResource(R.string.session_dolphin_restore_hint))
        }
    }
}
