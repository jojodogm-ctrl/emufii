package eu.emufii.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.dolphin.dolphinBuffers
import eu.emufii.app.library.Backend
import eu.emufii.app.library.Rom
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.profile.AvatarSync
import eu.emufii.app.profile.Profile
import eu.emufii.app.profile.playerDisplayName
import eu.emufii.app.secondscreen.PanelStep
import eu.emufii.app.retro.RetroSeats
import eu.emufii.app.session.Session
import eu.emufii.app.session.RoomTiming
import eu.emufii.app.session.RoomWifiState
import eu.emufii.app.session.azaharLobby
import eu.emufii.app.session.classicNetplay
import eu.emufii.app.session.supportsRoomWifi
import eu.emufii.app.session.withRoomWifi
import eu.emufii.app.session.netplayPlan
import eu.emufii.app.session.ManualAzaharSetup
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.rememberPhysicalGameLaunch
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.screens.library.coverTone
import eu.emufii.app.ui.screens.session.ArrivalBanner
import eu.emufii.app.ui.screens.session.DolphinHostNotice
import eu.emufii.app.ui.screens.session.DolphinHostNoticeDialog
import eu.emufii.app.ui.screens.session.DolphinRoomDialog
import eu.emufii.app.ui.screens.session.EmulatorHintCard
import eu.emufii.app.ui.screens.session.LaunchGate
import eu.emufii.app.ui.screens.session.LocalSessionPing
import eu.emufii.app.ui.screens.session.PspHintCard
import eu.emufii.app.ui.screens.session.Seats
import eu.emufii.app.ui.screens.session.SessionCard
import eu.emufii.app.ui.screens.session.SessionCardModel
import eu.emufii.app.ui.screens.session.SessionConnection
import eu.emufii.app.ui.screens.session.SessionFace
import eu.emufii.app.ui.screens.session.SessionFacts
import eu.emufii.app.ui.screens.session.SessionInvite
import eu.emufii.app.ui.screens.session.SessionNotice
import eu.emufii.app.ui.screens.session.SessionNoticeCard
import eu.emufii.app.ui.screens.session.SessionRoom
import eu.emufii.app.ui.screens.session.SessionUiState
import eu.emufii.app.ui.screens.session.launchEnabled
import eu.emufii.app.ui.screens.session.sessionLeaveMessage
import eu.emufii.app.ui.screens.session.completedLaunchLabel
import eu.emufii.app.ui.screens.session.launchLabel
import eu.emufii.app.ui.screens.session.launchWaits
import eu.emufii.app.ui.screens.session.rememberSessionScreenState
import eu.emufii.app.ui.screens.settings.rememberPpssppSetup
import kotlinx.coroutines.delay

/**
 * The session around its planted cartridge: the game's art, its logo with the session's facts and who is in, and the
 * plate with everything to press, on the panel when there are two screens.
 */
@Composable
fun SessionScreen(
    session: Session,
    profile: Profile,
    client: CoordinatorClient,
    onLeave: () -> Unit,
    onSessionEnded: () -> Unit,
    onPlayersChanged: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state = rememberSessionScreenState(
        session = session,
        client = client,
        profile = profile,
        onSessionEnded = onSessionEnded,
    )
    val ui by state.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(ui.members.size) { onPlayersChanged(ui.members.size.coerceAtLeast(1)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, state) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state.onResumed()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            state.cancelAzaharLaunch()
        }
    }

    // Keep party auto-start and manual setup behind the same per-room decision.
    val assistedGuest = session.role == Session.Role.GUEST && session.backend == Backend.DOLPHIN && ui.automationOn
    val notice = remember(state, assistedGuest) { DolphinHostNotice(session.role, session.console, assistedGuest) }
    if (!notice.allowed) {
        DolphinHostNoticeDialog(notice) {
            state.stopLobby()
            onLeave()
        }
        return
    }

    state.dolphinCheck?.prompt?.let { request ->
        DolphinRoomDialog { ready -> state.confirmDolphin(request, ready) }
    }

    // The game from the session's own reference until the library's copy is read: the art is there from the first frame.
    val referenced = remember(session.rom) {
        session.rom?.let {
            Rom(
                uri = it.uri, filename = it.filename ?: it.displayName, displayName = it.displayName,
                console = it.console, titleIdHex = it.titleIdHex, productCode = it.productCode, ps2ElfCrc = it.ps2ElfCrc,
            )
        }
    }
    val rom = ui.sessionArt ?: referenced

    val netplayBusy by state.netplayBusy.collectAsStateWithLifecycle()
    val wifi by state.roomWifi.state.collectAsStateWithLifecycle()
    val roomTiming by state.roomTiming.collectAsStateWithLifecycle()
    val timing = roomTiming.takeUnless { ui.launched || wifi is RoomWifiState.Ready || wifi == RoomWifiState.Checking }
    val pictures by AvatarSync.get(context).memberFiles.collectAsStateWithLifecycle()
    val isHost = session.role == Session.Role.HOST
    val pspDiscIdentified by state.pspDiscIdentified.collectAsStateWithLifecycle()
    val pspSetup = if (pspDiscIdentified == true) {
        rememberPpssppSetup(state.pspConfig) { state.refreshPspSetup() }
    } else null
    val pspSetupError = if (session.backend == Backend.PPSSPP && session.rom != null && pspDiscIdentified == false) {
        R.string.ppsspp_config_unknown_game
    } else pspSetup?.error
    val physicalLaunch = rememberPhysicalGameLaunch()
    PartyDriver(session, state, ui, netplayBusy)
    LaunchedEffect(ui.sessionArt?.uri) {
        ui.sessionArt?.let { eu.emufii.app.artwork.PhysicalMediaArtwork.preload(context, it) }
    }
    val steps = sessionSteps(session, ui, netplayBusy || wifi == RoomWifiState.Checking, state::onNetplayStep, pspSetup?.let { it::pick }) {
        rom?.let { artworkRom ->
            physicalLaunch.inserted(artworkRom) {
                val current = state.uiState.value
                if (launchEnabled(session, current.netplayPrepared, current.ps2Automatic,
                        launchWaits(session, current.ps2Automatic, current.waitingForHost),
                        current.pspConfigured, current.launchGate)) {
                    state.onLaunchStep()
                } else false
            }
        }
    }

    var face by remember { mutableStateOf(SessionFace.Main) }
    val shown = if (ui.confirmingLeave) SessionFace.Leave else face
    val open: (SessionFace) -> Unit = { to ->
        when (to) {
            SessionFace.Leave -> state.confirmLeave()
            else -> {
                state.dismissLeave()
                face = to
            }
        }
    }
    val back = { if (shown == SessionFace.Main) state.confirmLeave() else open(SessionFace.Main) }
    NavBack(onBack = back)
    BackHandler(onBack = back)
    NavShortcut(NavKey.Y, enabled = shown == SessionFace.Main) {
        Sfx.click()
        open(SessionFace.Invite)
    }
    NavShortcut(NavKey.X, enabled = shown == SessionFace.Main) {
        Sfx.click()
        state.onCopyCode()
    }

    var arrived by remember { mutableStateOf<Pair<String, String>?>(null) }
    var seen by remember { mutableStateOf<Set<String>?>(null) }
    val ids = ui.others.map { it.id }.toSet()
    LaunchedEffect(ids) {
        val before = seen
        seen = ids
        if (before != null) {
            ui.others.firstOrNull { it.id !in before }?.let {
                Sfx.pop()
                arrived = it.id to it.name
            }
        }
    }
    LaunchedEffect(arrived) {
        if (arrived != null) {
            delay(ARRIVAL_MS)
            arrived = null
        }
    }

    val title = session.gameTitle ?: stringResource(R.string.finder_unknown_game)
    val role = stringResource(if (isHost) R.string.sessions_hosting else R.string.sessions_joined)
    val players = ui.others.size + 1
    val connectionSession = if (session.managedAzahar) session.copy(
        room = ui.azaharRoom, hostIp = ui.azaharRoom?.host.orEmpty(), port = ui.azaharRoom?.port?.toString().orEmpty(),
    ) else session.withRoomWifi(wifi)
    val plan = if (session.backend.hasNetplay && !ui.ps2Automatic) connectionSession.netplayPlan(profile.name) else null
    val canPair = session.supportsRoomWifi && ui.members.size == 2 && !ui.launched && !netplayBusy &&
        ui.manualAzaharSetup == null && !ui.netplayPrepared && !ui.netplayDone
    val offerSetup = isHost && session.rom != null && session.tunnelAttempt != null && ui.automationOn &&
        !ui.offline && !ui.netplayPrepared && !ui.netplayDone && !netplayBusy
    val model = SessionCardModel(
        code = session.code,
        isHost = isHost,
        steps = steps,
        copyCode = state::onCopyCode,
        invite = SessionInvite(state::invitableFriends, state::inviteFriend),
        guide = {
            val ping by state.ping.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalSessionPing provides ping.takeUnless { wifi is RoomWifiState.Ready }) {
                if (session.backend == Backend.PPSSPP && session.rom != null) {
                    PspHintCard(ui.pspConfigured, pspSetupError, session.shownAddress, players = players)
                } else EmulatorHintCard(session = connectionSession, automationOn = ui.automationOn, players = players)
            }
        },
        connection = connection(connectionSession, plan, wifi, if (canPair) state.roomWifi::toggle else null,
            timing, if (offerSetup) state.bufferedSetup(timing, ui.members) else null),
        leaveMessage = sessionLeaveMessage(session),
        open = open,
        leave = {
            state.dismissLeave()
            state.stopLobby()
            onLeave()
        },
    )
    val offlineTitle = stringResource(R.string.session_offline_title)
    val offlineBody = stringResource(R.string.session_offline_body)
    val offline = remember(ui.offline, offlineTitle, offlineBody) {
        if (ui.offline) SessionNotice("$offlineTitle. $offlineBody", SessionNotice.Kind.WARNING) else null
    }
    val pspNotice = pspSetupError?.let { SessionNotice(stringResource(it), SessionNotice.Kind.ERROR) }
    SessionNoticeCard(ui.status ?: pspNotice ?: offline, onGone = state::clearStatus, closable = ui.status != null)

    SessionRoom(
        rom = rom,
        title = title,
        facts = {
            val route = if (wifi is RoomWifiState.Ready) stringResource(R.string.session_wifi_ready) else null
            val seats = if (session.console?.twoPlayerRoom == true) {
                stringResource(R.string.hint_ds_players, players, RetroSeats.maxPlayers(session.console))
            } else null
            SessionFacts(listOfNotNull(role, session.console?.label, seats, route), session.region,
                state.ping.takeIf { route == null }, timing?.medianMs)
        },
        seats = { faceSize ->
            Seats(
                you = profile.name,
                yourPicture = profile.avatarFile,
                others = ui.others,
                pictures = pictures,
                hostName = null,
                arrivedId = arrived?.first,
                onInvite = null,
                face = faceSize,
                center = true,
                ready = ui.netplayPrepared.takeIf { session.azaharLobby },
            )
        },
        card = { compact, maxHeight -> SessionCard(model, shown, rom?.let { coverTone(it) }, compact = compact, maxHeight = maxHeight) },
        modifier = modifier,
    ) {
        ArrivalBanner(arrived?.second?.let { playerDisplayName(it) }, Modifier.align(Alignment.TopCenter).padding(top = 20.dp))
    }
}

/** What the emulator's form wants by hand: with a plan every field of it, else the address and the port. */
@Composable
private fun connection(
    session: Session,
    plan: eu.emufii.app.azahar.NetplayPlan?,
    wifi: RoomWifiState,
    toggleWifi: (() -> Unit)?,
    timing: RoomTiming?,
    setup: ((Int) -> Unit)?,
): SessionConnection {
    val emulator = session.backend.emulatorName
    val address = stringResource(
        when {
            session.room != null -> R.string.session_room_address
            session.backend == Backend.PPSSPP -> R.string.session_psp_address
            else -> R.string.session_host_address
        }
    )
    val port = stringResource(R.string.session_port)
    val rows = if (plan != null) listOfNotNull(
        address to plan.ip,
        port to plan.port.toString(),
        plan.roomName?.removePrefix("Emufii ")?.trim()?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.session_manual_room_name) to it },
        plan.preferredGame?.let { stringResource(R.string.session_game) to it },
        plan.password?.let { stringResource(R.string.session_manual_password) to it },
    ) else listOfNotNull(address to session.shownAddress, session.shownPort?.let { port to it })
    val buffers = if (session.role == Session.Role.HOST) timing?.dolphinBuffers(session.console) else null
    return SessionConnection(
        title = stringResource(when {
            wifi is RoomWifiState.Ready -> R.string.session_wifi_ready
            timing != null -> R.string.sessions_connection
            toggleWifi != null -> R.string.session_wifi_connection
            session.classicNetplay -> R.string.sessions_connection
            plan != null -> R.string.session_netplay_manual_open
            else -> R.string.sessions_connection
        }),
        emulator = emulator.takeIf { it.isNotBlank() },
        note = plan?.let { stringResource(R.string.session_manual_hint, emulator) },
        rows = rows,
        path = timing?.let {
            val rtt = stringResource(R.string.session_player_rtt, it.medianMs, it.p90Ms, it.lost, it.probes)
            val spike = it.spikeMs?.let { ms -> stringResource(R.string.session_player_spike, ms) }
            val risk = it.unstable || spike != null || it.lost > 0
            listOfNotNull(rtt, spike, if (risk) stringResource(R.string.session_player_unstable) else null).joinToString(" ")
        },
        buffers = buffers,
        setup = setup,
        wifi = wifi,
        toggleWifi = toggleWifi,
    )
}

/** The road to the game, in emulator order: open the room from its menu first, then boot the game. */
@Composable
private fun sessionSteps(
    session: Session,
    ui: SessionUiState,
    netplayBusy: Boolean,
    onNetplayStep: () -> Unit,
    onPspSetup: (() -> Unit)?,
    onLaunchStep: () -> Unit,
): List<PanelStep> {
    val ps2Automatic = ui.ps2Automatic
    val readyStep = session.azaharLobby && ui.manualAzaharSetup == null
    val netplayLabel = stringResource(
        when {
            readyStep && ui.netplayPrepared -> R.string.fp_seat_ready
            readyStep -> R.string.fp_ready
            ui.waitingForHost -> R.string.session_netplay_waiting_host
            ui.manualAzaharSetup == ManualAzaharSetup.Join -> R.string.session_azahar_confirm_join
            ui.manualAzaharSetup == ManualAzaharSetup.Rejoin -> R.string.session_azahar_confirm_rejoin
            ui.netplayDone -> R.string.session_netplay_done
            netplayBusy -> R.string.session_netplay_busy
            ui.netplayPrepared -> R.string.session_netplay_again
            else -> R.string.session_netplay_open
        },
        session.backend.emulatorName
    )
    val pspLabel = stringResource(R.string.settings_ppsspp_config_choose)
    val completedLabel = completedLaunchLabel(session.backend)
    val launchedLabel = stringResource(completedLabel ?: R.string.session_ps2_reopen)
    val waits = launchWaits(session, ps2Automatic, ui.waitingForHost)
    val launch = when {
        session.azaharLobby && netplayBusy -> stringResource(R.string.session_netplay_busy, session.backend.emulatorName)
        ui.launchGate == LaunchGate.PlayersNotReady -> stringResource(
            R.string.fp_ready_count, ui.others.count { it.setup == true } + if (ui.netplayPrepared) 1 else 0,
            (ui.others.size + 1).coerceAtLeast(2),
        )
        readyStep && !ui.automationOn && !ui.netplayDone && ui.launchGate == LaunchGate.None ->
            stringResource(R.string.session_azahar_open_manual)
        else -> launchLabel(session = session, directPs2 = ps2Automatic, waitingForHost = waits, gate = ui.launchGate)
    }
    return buildList {
        if (session.backend.hasNetplay && !ps2Automatic) {
            add(
                PanelStep(
                    label = netplayLabel,
                    done = if (readyStep) ui.netplayPrepared else ui.netplayDone,
                    enabled = session.rom != null && (readyStep || !ui.waitingForHost) && !netplayBusy,
                    onPress = onNetplayStep,
                    busy = !readyStep && netplayBusy && !ui.netplayDone,
                    waiting = !readyStep && ui.waitingForHost
                )
            )
        }
        if (onPspSetup != null && !ui.pspConfigured) {
            add(PanelStep(label = pspLabel, done = false, enabled = true, onPress = onPspSetup))
        }
        add(
            PanelStep(
                label = if (ui.launched) launchedLabel else launch,
                done = ui.launched && completedLabel != null,
                busy = session.azaharLobby && netplayBusy,
                enabled = (!session.azaharLobby || !netplayBusy) && ui.manualAzaharSetup == null &&
                    launchEnabled(session, ui.netplayPrepared, ps2Automatic, waits, ui.pspConfigured, ui.launchGate),
                onPress = onLaunchStep,
                waiting = session.rom != null && (ui.launchGate != LaunchGate.None || waits)
            )
        )
    }
}

private const val ARRIVAL_MS = 3200L

/** A party's game drives the session: prepared once offered, ready reported as it changes, started and stopped with the group. */
@Composable
private fun PartyDriver(
    session: Session,
    state: eu.emufii.app.ui.screens.session.SessionScreenState,
    ui: eu.emufii.app.ui.screens.session.SessionUiState,
    netplayBusy: Boolean,
) {
    val context = LocalContext.current
    val partyState by eu.emufii.app.party.PartyController.state.collectAsStateWithLifecycle()
    val partyGame = partyState.party?.games?.firstOrNull { partyState.memberId in it.players && it.sessionCode == session.code }
    var partyApplied by remember(session.code) { mutableStateOf("") }
    var partyPrepared by remember(session.code) { mutableStateOf("") }
    val waitingForRoom = (session.managedAzahar || (session.classicNetplay && !session.azaharLobby)) &&
        (!ui.hostReady || ui.waitingForHost)
    LaunchedEffect(partyGame?.id, partyGame?.generation, session.rom, ui.launched, ui.netplayPrepared, waitingForRoom) {
        if (waitingForRoom) {
            partyPrepared = ""
            partyApplied = ""
            return@LaunchedEffect
        }
        val preparation = "${partyGame?.id}:${partyGame?.generation}"
        if (partyGame != null && session.rom != null && partyPrepared != preparation && !ui.launched && !ui.netplayPrepared && session.backend.hasNetplay) {
            partyPrepared = preparation
            state.onNetplayStep()
        }
    }
    val partyReady = session.rom != null && !netplayBusy && !ui.offline && !waitingForRoom &&
        (session.azaharLobby || !session.classicNetplay || !ui.automationOn || ui.netplayDone) &&
        (!session.backend.hasNetplay || ui.netplayPrepared || ui.ps2Automatic) &&
        (session.backend != Backend.PPSSPP || ui.pspConfigured)
    LaunchedEffect(partyGame?.id, partyReady) {
        val game = partyGame ?: return@LaunchedEffect
        if (game.ready[partyState.memberId] != partyReady) eu.emufii.app.party.PartyController.respond(game.id, true, partyReady)
    }
    LaunchedEffect(partyGame?.id, partyGame?.generation, partyGame?.running, partyReady, ui.launchGate, ui.launched) {
        val game = partyGame ?: return@LaunchedEffect
        val command = "${game.id}:${game.generation}:${game.running}"
        if (command == partyApplied) return@LaunchedEffect
        if (game.running && partyReady && launchEnabled(session, ui.netplayPrepared, ui.ps2Automatic,
                launchWaits(session, ui.ps2Automatic, ui.waitingForHost), ui.pspConfigured, ui.launchGate)) {
            partyApplied = command
            if (!ui.launched) state.onLaunchStep()
        } else if (!game.running) {
            partyApplied = command
            if (game.generation > 0 && ui.launched) {
                val console = session.console
                if (console != null && eu.emufii.app.party.PartyGameStopper.stop(context, console)) state.onPartyStopped()
                else eu.emufii.app.party.PartyController.report(context.getString(R.string.party_stop_manual))
            }
        }
    }
}
