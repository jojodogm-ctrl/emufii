package eu.emufii.app.ui.screens.session

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.res.stringResource
import eu.emufii.app.R
import eu.emufii.app.library.Backend
import eu.emufii.app.session.Session

/** Live round trip to the session's relay in ms, null until the tunnel answers. */
internal val LocalSessionPing = compositionLocalOf<Int?> { null }

internal fun sessionLeaveMessage(session: Session): Int = when {
    session.managedAzahar && session.role == Session.Role.HOST -> R.string.session_azahar_close_confirm
    session.managedAzahar -> R.string.session_azahar_leave_confirm
    session.role == Session.Role.HOST -> R.string.session_close_confirm
    else -> R.string.session_leave_confirm
}

/** ARMSX2 accepts a launch intent without confirming that the emulated game started. */
internal fun completedLaunchLabel(backend: Backend): Int? = when {
    backend == Backend.ARMSX2 -> null
    backend.hasNetplay -> R.string.session_launch_done_step2
    else -> R.string.session_launch_done
}

internal fun hostedPspLaunchMessage(gate: LaunchGate): Int? = when (gate) {
    LaunchGate.PspRelayUnavailable -> R.string.session_psp_relay_unavailable
    LaunchGate.PspRejoin -> R.string.session_psp_rejoin
    LaunchGate.PspPresenceUnavailable -> R.string.session_psp_presence_unavailable
    LaunchGate.PspClosed -> R.string.flow_host_closed
    LaunchGate.HostNotLaunched -> R.string.session_ds_waiting_host
    else -> null
}

@Composable
internal fun launchLabel(
    session: Session,
    directPs2: Boolean,
    waitingForHost: Boolean,
    gate: LaunchGate = LaunchGate.None,
): String = when {
    session.rom == null -> stringResource(R.string.session_no_rom)
    gate == LaunchGate.GuestsSettingUp -> stringResource(R.string.session_waiting_guests_setup)
    gate == LaunchGate.RelayUnavailable -> stringResource(R.string.flow_azahar_relay_unavailable)
    gate == LaunchGate.HostNotLaunched -> stringResource(R.string.session_ds_waiting_host)
    gate in setOf(LaunchGate.PspRelayUnavailable, LaunchGate.PspRejoin, LaunchGate.PspPresenceUnavailable, LaunchGate.PspClosed) ->
        stringResource(requireNotNull(hostedPspLaunchMessage(gate)))
    waitingForHost && session.backend == Backend.MELONDS ->
        stringResource(R.string.session_ds_waiting_host)
    waitingForHost -> stringResource(
        R.string.session_netplay_waiting_host,
        session.backend.emulatorName,
    )
    session.backend == Backend.AZAHAR ||
            session.backend == Backend.EDEN ||
            session.backend == Backend.PPSSPP ||
            session.backend == Backend.MELONDS ||
            session.backend == Backend.EMUFII ||
            session.backend == Backend.ARMSX2 ->
        stringResource(
            if (session.backend.hasNetplay && !directPs2) R.string.session_launch_step2
            else R.string.session_launch_emulation
        )

    session.backend == Backend.DOLPHIN -> stringResource(R.string.session_dolphin_lobby)
    else -> stringResource(R.string.session_unsupported_short)
}

internal fun launchWaits(session: Session, directPs2: Boolean, waitingForHost: Boolean): Boolean =
    (directPs2 || session.backend == Backend.MELONDS) && waitingForHost

internal fun launchEnabled(
    session: Session,
    netplayPrepared: Boolean,
    directPs2: Boolean,
    waitingForHost: Boolean,
    pspConfigured: Boolean,
    gate: LaunchGate = LaunchGate.None
): Boolean =
    session.rom != null && session.backend != Backend.NONE && !waitingForHost && gate == LaunchGate.None &&
            (session.backend != Backend.PPSSPP || pspConfigured) &&
            (!session.backend.hasNetplay || netplayPrepared || directPs2)
