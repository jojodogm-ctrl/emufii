package eu.emufii.app.ui.screens.session

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import eu.emufii.app.R
import eu.emufii.app.azahar.AzaharCartridge
import eu.emufii.app.azahar.AzaharLaunch
import eu.emufii.app.azahar.AzaharLauncher
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.azahar.NetplayAutomation
import eu.emufii.app.azahar.NetplayProgress
import eu.emufii.app.azahar.PlanStore
import eu.emufii.app.dolphin.DolphinAttempt
import eu.emufii.app.dolphin.DolphinLauncher
import eu.emufii.app.dolphin.DolphinReading
import eu.emufii.app.eden.EdenLauncher
import eu.emufii.app.library.Backend
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.Member
import eu.emufii.app.network.RemoteSession
import eu.emufii.app.network.RoomRef
import eu.emufii.app.profile.Profile
import eu.emufii.app.ps2.Ps2GameSettings
import eu.emufii.app.ps2.Ps2Launcher
import eu.emufii.app.ps2.Ps2NetworkProfile
import eu.emufii.app.ps2.Ps2ProvisioningPlan
import eu.emufii.app.psp.PpssppConfigStore
import eu.emufii.app.psp.PpssppLauncher
import eu.emufii.app.retro.RetroSeats
import eu.emufii.app.session.Session
import eu.emufii.app.session.RoomWifi
import eu.emufii.app.session.RoomWifiState
import eu.emufii.app.session.RoomTiming
import eu.emufii.app.session.activeRoomTunnel
import eu.emufii.app.session.measure
import eu.emufii.app.session.withRoomWifi
import eu.emufii.app.session.HostedPspStatus
import eu.emufii.app.wg.EmufiiWgManager
import eu.emufii.app.session.netplayPlan
import eu.emufii.app.session.AzaharReadyCheck
import eu.emufii.app.session.AzaharRelayEndpoint
import eu.emufii.app.session.azaharLobby
import eu.emufii.app.session.isAzaharEndpoint
import eu.emufii.app.session.ManualAzaharSetup
import eu.emufii.app.session.LobbyPublisher
import eu.emufii.app.session.LobbyHandoff
import eu.emufii.app.session.classicNetplay
import eu.emufii.app.session.manualAzaharSetupAfterLaunch
import eu.emufii.app.wg.WgState
import eu.emufii.app.ui.copyToClipboard
import eu.emufii.app.util.combineAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

private const val PRESENCE_MS = 5000L
private const val MAX_PRESENCE_MISSES = 3

/** WatermelonDS netplay handshake: a guest booting alongside the host misses it. */
private const val DS_GUEST_DELAY_MS = 5000L

internal data class SessionUiState(
    val status: SessionNotice? = null,
    val members: List<Member> = emptyList(),
    val myHandle: String? = null,
    val netplayPrepared: Boolean = false,
    val netplayDone: Boolean = false,
    val pspConfigured: Boolean = false,
    val offline: Boolean = false,
    val hostReady: Boolean = true,
    val azaharRoom: RoomRef? = null,
    val manualAzaharSetup: ManualAzaharSetup? = null,
    val automationOn: Boolean = false,
    val launched: Boolean = false,
    val sessionArt: Rom? = null,
    val confirmingLeave: Boolean = false,
    val ps2Automatic: Boolean = false,
    val others: List<Member> = emptyList(),
    val waitingForHost: Boolean = false,
    val launchGate: LaunchGate = LaunchGate.None,
)

internal enum class LaunchGate {
    None, PlayersNotReady, GuestsSettingUp, HostNotLaunched, RelayUnavailable, PspRelayUnavailable, PspRejoin, PspPresenceUnavailable, PspClosed,
}

private fun HostedPspStatus.launchGate(): LaunchGate = when (this) {
    HostedPspStatus.Ready -> LaunchGate.None
    HostedPspStatus.WaitingForHost -> LaunchGate.HostNotLaunched
    HostedPspStatus.RelayUnavailable -> LaunchGate.PspRelayUnavailable
    HostedPspStatus.Rejoin -> LaunchGate.PspRejoin
    HostedPspStatus.PresenceUnavailable -> LaunchGate.PspPresenceUnavailable
    HostedPspStatus.Closed -> LaunchGate.PspClosed
}

internal fun sessionLaunchGate(
    role: Session.Role,
    managedAzahar: Boolean,
    hostReady: Boolean,
    hostLaunched: Boolean?,
    guestsSettingUp: Boolean,
    azaharReady: Boolean? = null,
): LaunchGate = when {
    managedAzahar && !hostReady -> LaunchGate.RelayUnavailable
    azaharReady == false -> LaunchGate.PlayersNotReady
    managedAzahar -> LaunchGate.None
    azaharReady == true && !hostReady -> LaunchGate.HostNotLaunched
    azaharReady == true -> LaunchGate.None
    role == Session.Role.HOST && guestsSettingUp -> LaunchGate.GuestsSettingUp
    role == Session.Role.GUEST && hostLaunched == false -> LaunchGate.HostNotLaunched
    else -> LaunchGate.None
}

@Suppress("LongParameterList")
private const val TUNNEL_RELAY = "10.67.0.1"
private const val TUNNEL_RTT_PORT = 26069
private const val TUNNEL_RTT_TIMEOUT_MS = 1000
private const val TUNNEL_RTT_WINDOW = 60
private const val TUNNEL_PING_SAMPLES = 5

internal class SessionScreenState(
    private val context: Context,
    private val session: Session,
    private val client: CoordinatorClient,
    private val profile: Profile,
    private val roms: RomsRepository,
    private val azahar: AzaharLauncher,
    private val eden: EdenLauncher,
    private val ppsspp: PpssppLauncher,
    private val scope: CoroutineScope,
    private val onSessionEnded: () -> Unit,
) {

    val pspConfig by lazy { PpssppConfigStore(context) }
    val pspDiscIdentified = MutableStateFlow<Boolean?>(null)

    private val azaharCartridge = session.rom?.takeIf { session.backend == Backend.AZAHAR }?.let { rom ->
        val filename = rom.filename ?: rom.uri.lastPathSegment?.substringAfterLast('/')?.substringAfter(':')
        AzaharCartridge.forGame(rom.titleIdHex, filename)
    }
    private val azaharReady = if (session.azaharLobby) AzaharReadyCheck() else null
    private val _allReady = MutableStateFlow(azaharReady?.let { false })
    private val presenceChanged = Channel<Unit>(Channel.CONFLATED)
    private val azaharPoll = Mutex()
    private var azaharLaunch: AzaharLaunch? = null
    private var waitingForRoom = false
    private var dolphinAttempt: DolphinAttempt? = null
    private var setupTimeout: Job? = null

    private val hasHostStep = session.backend.hasNetplay
    private val weHostTheRoom = hasHostStep && session.role == Session.Role.HOST && !session.managedAzahar
    private val classicRoom = session.classicNetplay
    private val trackRoom = classicRoom || session.managedAzahar
    private val guestAttempt = session.tunnelAttempt?.takeIf { classicRoom && session.role == Session.Role.GUEST }
    private val managedGuest = session.managedAzahar && session.role == Session.Role.GUEST
    private val handoff = LobbyHandoff(session.backend == Backend.AZAHAR)
    val dolphinCheck = if (classicRoom && weHostTheRoom && session.backend == Backend.DOLPHIN) DolphinRoomCheck() else null
    private val roomTunnel = (EmufiiWgManager.state.value as? WgState.Online)?.takeIf {
        it.code == session.code && if (weHostTheRoom) it.ip == session.hostIp else it.ip != session.hostIp
    }
    private val publisher = if (classicRoom && weHostTheRoom) LobbyPublisher() else null

    private fun currentTunnel() = scope.isActive && roomTunnel != null &&
        EmufiiWgManager.state.value === roomTunnel && EmufiiWgManager.active(session.tunnelAttempt)

    private val dsGuestGated = session.backend == Backend.MELONDS && session.role == Session.Role.GUEST
    private var dsGateJob: Job? = null

    init {
        session.console?.let { console ->
            eu.emufii.app.telemetry.SessionTelemetry.active = eu.emufii.app.telemetry.SessionTelemetry.Active(
                session.code, console.wireName, if (session.role == Session.Role.HOST) "host" else "guest"
            )
        }
    }

    private fun relayRttMs(): Int? = tunnelRtt ?: session.region?.let { region ->
        eu.emufii.app.network.RelayRegions.options.value
            .firstOrNull { it.region.id == region }?.rttMs?.toInt()
    }

    // Round trip to the relay through the tunnel, once a second over the last minute.
    @Volatile private var tunnelRtt: Int? = null
    private val tunnelSamples = ArrayDeque<Int>()

    private val _ping = MutableStateFlow<Int?>(null)
    /** Round trip to the session's relay as the player feels it now: median of the last few probes. */
    val ping: StateFlow<Int?> = _ping

    private suspend fun sampleTunnelRtt() = withContext(Dispatchers.IO) {
        val start = System.nanoTime()
        // A refused connection answers in one round trip too: the relay need not listen.
        val answered = runCatching {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(TUNNEL_RELAY, TUNNEL_RTT_PORT), TUNNEL_RTT_TIMEOUT_MS) }
        }.fold({ true }, { it is java.net.ConnectException })
        val ms = ((System.nanoTime() - start) / 1_000_000).toInt()
        // Before the tunnel is up nothing answers: no figure. Once it is, a timeout is a spike.
        if (!answered && tunnelSamples.isEmpty()) return@withContext
        tunnelSamples.addLast(if (answered) ms else TUNNEL_RTT_TIMEOUT_MS)
        while (tunnelSamples.size > TUNNEL_RTT_WINDOW) tunnelSamples.removeFirst()
        val sorted = tunnelSamples.sorted()
        tunnelRtt = sorted.first()
        _ping.value = tunnelSamples.takeLast(TUNNEL_PING_SAMPLES).sorted().let { it[it.size / 2] }
    }

    private val _status = MutableStateFlow<SessionNotice?>(null)
    private val _members = MutableStateFlow<List<Member>>(emptyList())
    val roomWifi = RoomWifi(context, session, scope) { _members.value.map { it.id }.toSet() }
    private val _roomTiming = MutableStateFlow<RoomTiming?>(null)
    @Volatile private var dolphinReading: DolphinReading? = null
    val roomTiming: StateFlow<RoomTiming?> = _roomTiming
    private val _myHandle = MutableStateFlow<String?>(null)
    private val _netplayPrepared = MutableStateFlow(false)
    private val _netplayDone = MutableStateFlow(false)
    private val _pspConfigured = MutableStateFlow(false)
    private val _offline = MutableStateFlow(false)
    private val _hostReady = MutableStateFlow(!dsGuestGated && !(classicRoom && !weHostTheRoom))
    private val azaharRelay = session.room?.takeIf { session.managedAzahar }?.let(::AzaharRelayEndpoint)
    private val _azaharRoom = MutableStateFlow(azaharRelay?.confirmed)
    private val _manualAzaharSetup = MutableStateFlow<ManualAzaharSetup?>(null)
    private var forceAzaharRejoin = false
    private val _automationOn = MutableStateFlow(azahar.isNetplayAutomationEnabled())
    private val _launched = MutableStateFlow(false)
    private val _sessionArt = MutableStateFlow<Rom?>(null)
    private val _confirmingLeave = MutableStateFlow(false)
    private val _ps2Automatic = MutableStateFlow(
        session.rom != null && session.backend == Backend.ARMSX2 &&
            Ps2GameSettings.canConfigure(context, session.rom)
    )
    private val _returns = MutableStateFlow(0)
    private val _hostLaunched = MutableStateFlow(session.hostLaunched)
    private val hostedPsp = session.hostedPspRoute
    private val _hostedPspGate = MutableStateFlow(hostedPsp?.let { LaunchGate.PspPresenceUnavailable })

    private fun updateHostedPspGate(status: HostedPspStatus) {
        if (_hostedPspGate.value != LaunchGate.PspRejoin)
            _hostedPspGate.value = status.launchGate()
    }
    private var launchAnnounced = false
    private var launchInProgress = false

    private fun setupDone(): Boolean = when {
        azaharReady != null -> _netplayPrepared.value
        session.backend.hasNetplay && !_ps2Automatic.value -> _netplayPrepared.value
        session.backend == Backend.PPSSPP -> _pspConfigured.value
        else -> true
    }

    private val _netplayBusy = MutableStateFlow(false)
    val netplayBusy: StateFlow<Boolean> = _netplayBusy

    val uiState: StateFlow<SessionUiState> = combineAll(
        _status,
        combine(_members, _hostLaunched, _hostedPspGate, ::Triple),
        _myHandle,
        combine(_netplayPrepared, _allReady, ::Pair),
        _netplayDone,
        _pspConfigured,
        _offline,
        combine(_hostReady, _azaharRoom, _manualAzaharSetup, ::Triple),
        _automationOn,
        _launched,
        _sessionArt,
        _confirmingLeave,
        _ps2Automatic,
    ) { status, (members, hostLaunched, hostedPspGate), myHandle, (netplayPrepared, allReady), netplayDone,
        pspConfigured, offline, (hostReady, azaharRoom, manualAzaharSetup), automationOn, launched,
        sessionArt, confirmingLeave, ps2Automatic ->
        SessionUiState(
            status = status,
            members = members,
            myHandle = myHandle,
            netplayPrepared = netplayPrepared,
            netplayDone = netplayDone,
            pspConfigured = pspConfigured,
            offline = offline,
            hostReady = hostReady,
            azaharRoom = azaharRoom,
            manualAzaharSetup = manualAzaharSetup,
            automationOn = automationOn,
            launched = launched,
            sessionArt = sessionArt,
            confirmingLeave = confirmingLeave,
            ps2Automatic = ps2Automatic,
            others = members.filter { it.id != myHandle && it.id != profile.id },
            waitingForHost = (hasHostStep || dsGuestGated) &&
                session.role == Session.Role.GUEST && !hostReady,
            launchGate = hostedPspGate ?: sessionLaunchGate(session.role, session.managedAzahar, hostReady, hostLaunched,
                members.any { !it.host && it.id != myHandle && it.setup == false }, allReady),
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = SessionUiState(
            pspConfigured = _pspConfigured.value,
            hostReady = _hostReady.value,
            azaharRoom = _azaharRoom.value,
            automationOn = _automationOn.value,
            ps2Automatic = _ps2Automatic.value,
            waitingForHost = (hasHostStep || dsGuestGated) && session.role == Session.Role.GUEST,
            launchGate = _hostedPspGate.value ?: sessionLaunchGate(session.role, session.managedAzahar, _hostReady.value,
                _hostLaunched.value, guestsSettingUp = false, azaharReady = _allReady.value),
        ),
    )

    init {
        scope.launch {
            NetplayAutomation.progress.collect { p ->
                if (trackRoom && !waitingForRoom) return@collect
                if (p is NetplayProgress.Done || p is NetplayProgress.Failed) {
                    if (session.backend == Backend.DOLPHIN && dolphinAttempt?.result !== p) return@collect
                    if (azaharReady != null && azaharLaunch?.result !== p) return@collect
                    setupTimeout?.cancel()
                }
                if (p is NetplayProgress.Done) {
                    if (waitingForRoom) {
                        _netplayPrepared.value = true
                        forceAzaharRejoin = false
                    }
                    waitingForRoom = false
                    _netplayDone.value = true
                    if (azaharLaunch != null) {
                        azaharLaunch = null
                        markLaunched()
                        _status.value = null
                        presenceChanged.trySend(Unit)
                    }
                }
                // The reason was worked out and shown nowhere: a setup that failed only read as not done.
                if (p is NetplayProgress.Failed) setupFailed(p)
                _netplayBusy.value = when (p) {
                    NetplayProgress.OpeningMenu, NetplayProgress.PreparingCartridge, NetplayProgress.ChoosingMode,
                    NetplayProgress.FillingForm, NetplayProgress.Confirming -> true
                    else -> false
                }
            }
        }

        if (publisher != null) {
            scope.launch {
                publisher.publish(::currentTunnel) {
                    client.publishLobby(session.code, session.token, it.ready, it.launched)
                }
            }
            scope.launch {
                combine(_netplayDone, _launched) { ready, launched -> ready to launched }
                    .collect { (ready, launched) -> publisher.update(ready, launched) }
            }
        } else if (weHostTheRoom) {
            scope.launch {
                combine(_netplayDone, _returns) { done, ret -> done to ret }
                    .collect { (done, ret) ->
                        if (done || (_netplayPrepared.value && ret > 0)) {
                            client.setHostReady(session.code, true, session.token)
                        }
                    }
            }
        }

        if (classicRoom) watchRoom()
        if (session.usesTunnel) scope.launch {
            while (true) {
                sampleTunnelRtt()
                delay(1000)
            }
        }
        scope.launch {
            var gone = 0
            var mute = 0
            while (true) {
                val beat = heartbeat()
                val snapshot = if (azaharReady != null) pollAzahar(beat.getOrNull()?.memberHandle) else client.getSession(session.code)
                hostedPsp?.let { updateHostedPspGate(it.status(snapshot, EmufiiWgManager.state.value, beat.getOrNull()?.memberHandle)) }
                snapshot
                    .onSuccess {
                        if (azaharReady == null) {
                            _members.value = it.members
                            _hostLaunched.value = it.hostLaunched
                        }
                        roomWifi.refresh()
                        if (session.role == Session.Role.HOST) {
                            if (session.managedAzahar) {
                                val launched = _launched.value
                                if (_hostReady.value && it.hostLaunched != launched) {
                                    client.setHostLaunched(session.code, launched, session.token)
                                }
                            } else if (publisher != null) {
                                publisher.observe(it.hostReady, it.hostLaunched)
                            } else if (it.hostLaunched == null && !launchAnnounced) {
                                launchAnnounced = true
                                client.setHostLaunched(session.code, false, session.token)
                            }
                        }
                        eu.emufii.app.profile.AvatarSync.get(context).syncMembers(client, session.code, it.members)
                        if (azaharReady == null) {
                            if (classicRoom && !weHostTheRoom) {
                                observeClassicHost(it.matchesClassicRoom() && it.hostReady)
                            } else if (classicRoom) _hostReady.value = true
                            else if (!session.usesTunnel || session.room?.backend == "aemu") _hostReady.value = it.readyToJoin && it.room == session.room
                            else if (!dsGuestGated) _hostReady.value = it.hostReady
                            else if (it.hostReady && dsGateJob == null) dsGateJob = scope.launch {
                                delay(DS_GUEST_DELAY_MS.milliseconds)
                                _hostReady.value = true
                            }
                        }
                        gone = 0; mute = 0; _offline.value = false
                    }
                    .onFailure { err ->
                        if (err is CoordinatorError.NotFound) gone++ else mute++
                    }

                // Only an actual 404 proves the room is gone, not silence.
                if (gone >= MAX_PRESENCE_MISSES && (session.role == Session.Role.GUEST || session.managedAzahar)) {
                    if (guestAttempt != null) EmufiiWgManager.tunnelGuestPresence.forget(guestAttempt, session.code, profile.id)
                    if (managedGuest) client.forgetAzaharSession(session.code, profile.id)
                    if (hostedPsp != null) EmufiiWgManager.hostedPspPresence.forgetRelaySession(session.code, profile.id)
                    stopLobby()
                    onSessionEnded()
                    return@launch
                }
                if (mute >= MAX_PRESENCE_MISSES) _offline.value = true
                withTimeoutOrNull(PRESENCE_MS) { presenceChanged.receive() }
            }
        }

        scope.launch {
            val uri = session.rom?.uri ?: return@launch
            _sessionArt.value = withContext(Dispatchers.IO) {
                runCatching { roms.cachedOrScan() }
                    .getOrDefault(emptyList())
                    .firstOrNull { it.uri == uri }
            }
        }

        scope.launch {
            _ps2Automatic.value = session.rom != null && session.backend == Backend.ARMSX2 &&
                Ps2GameSettings.canConfigureNow(context, session.rom)
        }
    }

    private suspend fun heartbeat() = when {
        hostedPsp != null -> EmufiiWgManager.hostedPspPresence.pulseRelaySession(
            session.code, profile.id, profile.name, relayRttMs(), setupDone())
        guestAttempt != null -> EmufiiWgManager.tunnelGuestPresence.pulse(
            guestAttempt, session.code, profile.id, profile.name, relayRttMs(), setupDone())
        managedGuest -> client.pulseAzaharSession(session.code, profile.id, profile.name, relayRttMs(), setupDone())
        else -> client.heartbeat(session.code, profile.id, profile.name, relayRttMs(), setupDone())
    }.onSuccess { result -> result.memberHandle?.let { _myHandle.value = it } }

    private fun RemoteSession.matchesClassicRoom(): Boolean =
        code == session.code && hostIp == session.hostIp && roomBackend == null && room == null &&
            (port ?: session.backend.defaultNetplayPort).toString() == session.port

    private suspend fun pollAzahar(handle: String?): Result<RemoteSession> = azaharPoll.withLock {
        val snapshot = client.getSession(session.code)
        val room = snapshot.getOrNull()?.takeIf { it.code == session.code }
        if (session.managedAzahar) {
            val endpoint = room?.room?.takeIf { room.hostedAzahar && it.isAzaharEndpoint(session.code) }
            observeAzaharRelay(endpoint, room?.readyToJoin == true)
        }
        if (room == null) {
            _allReady.value = false
            return@withLock snapshot
        }
        _members.value = room.members
        _hostLaunched.value = room.hostLaunched
        if (classicRoom) {
            val same = room.matchesClassicRoom()
            if (weHostTheRoom) _hostReady.value = same else observeClassicHost(same && room.hostReady)
        }
        _allReady.value = _netplayPrepared.value && azaharReady?.observe(
            room.members, handle, session.role == Session.Role.HOST, room.hostLaunched, SystemClock.elapsedRealtime(),
        ) == true
        snapshot
    }

    private fun watchRoom() = scope.launch(Dispatchers.IO) {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return@launch
        combine(_members, roomWifi.state, _launched) { members, wifi, playing ->
            if (playing || wifi is RoomWifiState.Ready || wifi == RoomWifiState.Checking) emptySet()
            else members.mapTo(mutableSetOf()) { it.id }
        }.distinctUntilChanged().collectLatest { ids ->
            dolphinReading = null
            _roomTiming.value = null
            if (ids.size !in 2..8) return@collectLatest
            while (isActive && currentTunnel()) {
                try {
                    session.activeRoomTunnel(manager)?.measure(session, ids.size - 1) { timing ->
                        val attempt = session.tunnelAttempt
                        if (weHostTheRoom && session.backend == Backend.DOLPHIN && attempt != null) {
                            dolphinReading = timing?.let {
                                DolphinReading(ids, attempt, it, SystemClock.elapsedRealtime(), System.nanoTime() / 1_000_000L)
                            }
                        }
                        _roomTiming.value = timing
                    }
                } catch (_: java.io.IOException) {
                } catch (_: SecurityException) {
                    return@collectLatest
                } catch (_: IllegalArgumentException) {
                    return@collectLatest
                } finally {
                    dolphinReading = null
                    _roomTiming.value = null
                }
                delay(2000)
            }
        }
    }

    fun bufferedSetup(timing: RoomTiming?, members: List<Member>): ((Int) -> Unit)? {
        val reading = dolphinReading ?: return null
        if (!reading.matches(members.mapTo(mutableSetOf()) { it.id }, session.tunnelAttempt, timing)) return null
        return { value -> onBufferedSetup(reading, value) }
    }

    private fun onBufferedSetup(displayed: DolphinReading, buffer: Int) {
        if (!classicRoom || !weHostTheRoom || session.backend != Backend.DOLPHIN || session.tunnelAttempt == null ||
            _netplayBusy.value || _netplayPrepared.value || _launched.value || _offline.value || !_automationOn.value ||
            roomWifi.state.value == RoomWifiState.Checking ||
            roomWifi.state.value is RoomWifiState.Ready || !azahar.isNetplayAutomationEnabled() ||
            dolphinReading?.accepts(
                displayed, _members.value.mapTo(mutableSetOf()) { it.id }, session.tunnelAttempt,
                _roomTiming.value, session.console, buffer,
                SystemClock.elapsedRealtime(),
            ) != true) {
            _status.value = warning(context.getString(R.string.session_dolphin_buffer_changed))
            return
        }
        prepareNetplay(buffer)
    }

    fun onNetplayStep() {
        if (azaharReady == null || _manualAzaharSetup.value != null) {
            prepareNetplay(null)
            return
        }
        if (session.rom == null || launchInProgress || _netplayBusy.value) return
        val ready = !_netplayPrepared.value
        if (ready && classicRoom && !currentTunnel()) {
            _status.value = warning(context.getString(R.string.session_tunnel_rejoin))
            return
        }
        handoff.reset()
        _automationOn.value = azahar.isNetplayAutomationEnabled()
        _netplayPrepared.value = ready
        _netplayDone.value = false
        _launched.value = false
        _status.value = null
        resetAzaharReady()
    }

    private fun resetAzaharReady() {
        azaharReady?.reset() ?: return
        _allReady.value = false
        presenceChanged.trySend(Unit)
    }

    private fun prepareNetplay(buffer: Int?) {
        if (roomWifi.state.value == RoomWifiState.Checking) return
        roomWifi.refresh()
        if (!canUseRoom()) return
        if (session.managedAzahar && !_hostReady.value) {
            _status.value = warning(context.getString(R.string.flow_azahar_relay_unavailable))
            return
        }
        if (_manualAzaharSetup.value != null) {
            NetplayAutomation.clear(PlanStore(context))
            _manualAzaharSetup.value = null
            forceAzaharRejoin = false
            _netplayPrepared.value = true
            _netplayDone.value = true
            _status.value = null
            return
        }
        if (trackRoom) _automationOn.value = !handoff.retryManually && azahar.isNetplayAutomationEnabled()
        val manualRoom = trackRoom && !_automationOn.value
        if (trackRoom) _launched.value = false
        if (session.backend == Backend.ARMSX2 && !_ps2Automatic.value) {
            val receipt = Ps2NetworkProfile.receipt(context)
            if (receipt != null && !receipt.assigned) {
                if (!_automationOn.value) {
                    _status.value = warning(context.getString(R.string.session_ps2_fallback_accessibility))
                    return
                }
                val result = Ps2Launcher(context).openForProvisioning(
                    Ps2ProvisioningPlan(
                        receipt.cardName,
                        receipt.cardSha256,
                        receipt.sourceCardForSlot2,
                    )
                )
                val text = when (result) {
                    LaunchResult.Success -> context.getString(R.string.session_ps2_fallback_assigning)
                    LaunchResult.NotInstalled -> context.getString(
                        R.string.err_not_installed,
                        "ARMSX2"
                    )

                    is LaunchResult.Error -> context.getString(R.string.err_generic, result.message)
                    is LaunchResult.NoNetplayUi -> context.getString(
                        R.string.err_not_installed,
                        "ARMSX2"
                    )
                }
                _status.value = if (result == LaunchResult.Success) info(text) else failure(text)
                return
            }
        }
        setupTimeout?.cancel()
        dolphinCheck?.reset()
        dolphinAttempt = null
        _netplayDone.value = false
        if (!classicRoom && weHostTheRoom && _netplayPrepared.value) {
            scope.launch { client.setHostReady(session.code, false, session.token) }
        }
        waitingForRoom = trackRoom && _automationOn.value
        if (trackRoom) handoff.open(_automationOn.value)
        val cartridge = azaharCartridge?.takeIf { waitingForRoom }
        if (trackRoom && azaharReady == null) _netplayPrepared.value = false
        val msg = runPrepareNetplay(profile.name, cartridge, manualRoom && session.backend == Backend.AZAHAR, buffer)
        _status.value = msg?.let(::failure)
        val manualSetup = manualAzaharSetupAfterLaunch(
            azaharReady != null && manualRoom, forceAzaharRejoin, launched = msg == null
        )
        if (msg != null) {
            waitingForRoom = false
            azaharLaunch = null
        } else if (manualSetup != null) {
            _manualAzaharSetup.value = manualSetup
            val message = when {
                classicRoom -> context.getString(R.string.hint_azahar_manual).replace("*", "")
                forceAzaharRejoin -> context.getString(R.string.session_azahar_rejoin_needed)
                else -> context.getString(R.string.session_azahar_manual_join)
            }
            _status.value = warning(message)
        } else if (!waitingForRoom) {
            if (dolphinCheck != null) dolphinCheck.opened() else _netplayPrepared.value = true
        }
        if (msg == null && _automationOn.value) {
            _netplayBusy.value = true
            val armed = NetplayAutomation.plan.value?.dolphinAttempt
            if (session.backend == Backend.DOLPHIN) dolphinAttempt = armed
            setupTimeout = scope.launch {
                delay(BUSY_GIVE_UP_MS)
                if (session.backend == Backend.DOLPHIN && dolphinAttempt !== armed) return@launch
                if (waitingForRoom && trackRoom) fallbackToManual()
                if (!_netplayDone.value) _netplayBusy.value = false
            }
        }
    }

    suspend fun onLaunchStep(): Boolean {
        if (!canUseRoom() || (classicRoom && !_netplayPrepared.value)) return false
        if (launchInProgress || (azaharReady != null && _netplayBusy.value)) return false
        launchInProgress = true
        try {
            if (azaharReady != null) {
                if (_allReady.value != true || _manualAzaharSetup.value != null || session.rom == null) return false
                val handle = heartbeat().getOrNull()?.memberHandle
                if (pollAzahar(handle).isFailure || handle == null) {
                    _status.value = warning(context.getString(R.string.session_offline_title))
                    return false
                }
                if (_allReady.value != true || !_hostReady.value || !canUseRoom() || !scope.isActive) return false
                if (!_netplayDone.value || _launched.value) {
                    prepareNetplay(null)
                    return waitingForRoom || _manualAzaharSetup.value != null
                }
            }
            session.rom?.let { _status.value = SessionNotice(context.getString(R.string.session_launching, it.displayName), SessionNotice.Kind.PROGRESS) }
            var started = false
            val text = runLaunch(
                onPs2Started = {
                    if (_ps2Automatic.value) {
                        _netplayPrepared.value = true
                        _netplayDone.value = true
                    }
                },
                onLaunched = {
                    started = true
                    markLaunched()
                }
            )
            _status.value = if (started) info(text) else failure(text)
            return started
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            _status.value = null
            throw cancelled
        } finally {
            launchInProgress = false
        }
    }

    private fun markLaunched() {
        _launched.value = true
        if (eu.emufii.app.party.PartyController.active) eu.emufii.app.party.PartyController.runningSessionCode = session.code
        if (session.role == Session.Role.HOST && !trackRoom) {
            launchAnnounced = true
            scope.launch { client.setHostLaunched(session.code, true, session.token) }
        }
    }

    fun refreshPspSetup() {
        val rom = session.rom ?: return
        if (session.backend == Backend.PPSSPP) scope.launch {
            val (identified, ready) = withContext(Dispatchers.IO) {
                val known = pspConfig.profileId(rom.uri, rom.productCode, rom.filename, rom.displayName) != null
                known to (known && pspConfig.isReady())
            }
            pspDiscIdentified.value = identified
            _pspConfigured.value = ready
        }
    }

    /** Friends with whether each is online now, online first. */
    suspend fun invitableFriends(): List<Pair<eu.emufii.app.profile.Friend, Boolean>> = invitableFriends(context, client, profile.id)

    fun inviteFriend(code: String, shownName: String) {
        scope.launch {
            _status.value = client.inviteFriend(profile.id, code, session.code, profile.name).fold(
                onSuccess = { info(context.getString(R.string.session_invite_sent, shownName)) },
                onFailure = { failure(context.getString(R.string.session_invite_failed)) }
            )
        }
    }

    fun onCopyCode() {
        copyToClipboard(context, "Emufii", session.code)
        _status.value = info(context.getString(R.string.common_copied, session.code))
    }

    fun confirmLeave() {
        _confirmingLeave.value = true
    }

    fun dismissLeave() {
        _confirmingLeave.value = false
    }

    fun clearStatus() {
        _status.value = null
    }

    fun onResumed() {
        roomWifi.refresh()
        refreshPspSetup()
        _automationOn.value = !handoff.retryManually && azahar.isNetplayAutomationEnabled()
        if (azaharReady != null) {
            if (_returns.value > 0) presenceChanged.trySend(Unit)
            if (waitingForRoom && ownsSetup()) fallbackToManual()
        }
        if (session.backend == Backend.DOLPHIN && waitingForRoom && dolphinAttempt?.result == null &&
            !ownsSetup()) fallbackToManual()
        else if (NetplayAutomation.neverStarted() && ownsSetup()) fallbackToManual()
        if (classicRoom && azaharReady == null && handoff.returned() && _netplayPrepared.value) _netplayDone.value = true
        dolphinCheck?.returned()
        _returns.value += 1
    }

    fun confirmDolphin(request: DolphinRoomCheck.Request, ready: Boolean) {
        val check = dolphinCheck ?: return
        if (request !== check.prompt) return
        if (check.accept(request, ready, canUseRoom())) {
            _netplayPrepared.value = true
            _netplayDone.value = true
            _status.value = null
        }
    }

    private fun ownsSetup(): Boolean = when {
        azaharReady != null -> azaharLaunch != null && azaharLaunch === NetplayAutomation.plan.value?.azaharLaunch
        session.backend == Backend.DOLPHIN -> dolphinAttempt != null && dolphinAttempt === NetplayAutomation.plan.value?.dolphinAttempt
        else -> true
    }

    private fun clearSetup() {
        if (ownsSetup()) NetplayAutomation.clear(PlanStore(context))
        azaharLaunch = null
        dolphinAttempt = null
    }

    private fun setupFailed(p: NetplayProgress.Failed) {
        waitingForRoom = false
        _netplayBusy.value = false
        if (azaharReady != null) {
            azaharLaunch = null
            _netplayDone.value = false
            forceAzaharRejoin = true
            if (p.retryManually) {
                handoff.failed(true)
                _automationOn.value = false
            }
        } else if (trackRoom) {
            val back = handoff.failed(p.retryManually)
            if (p.retryManually && session.backend == Backend.DOLPHIN) {
                _automationOn.value = false
            } else if (dolphinCheck != null) {
                dolphinCheck.opened()
                if (back) dolphinCheck.returned()
            }
            _netplayPrepared.value = classicRoom && !handoff.retryManually && dolphinCheck == null
            _netplayDone.value = _netplayPrepared.value && back
        }
        _status.value = failure(p.reason)
    }

    private fun fallbackToManual() {
        val error = NetplayProgress.Failed(
            context.getString(R.string.netplay_automation_silent), retryManually = trackRoom,
        )
        if (!ownsSetup()) {
            setupFailed(error)
            return
        }
        if (trackRoom) PlanStore(context).clear()
        NetplayAutomation.report(error)
    }

    fun cancelAzaharLaunch() {
        if (azaharLaunch == null) return
        setupTimeout?.cancel()
        waitingForRoom = false
        _netplayBusy.value = false
        clearSetup()
    }

    fun stopLobby() {
        if (!trackRoom) return
        dolphinCheck?.reset()
        scope.cancel()
        waitingForRoom = false
        dolphinReading = null
        _roomTiming.value = null
        clearSetup()
    }

    fun onPartyStopped() {
        dolphinCheck?.reset()
        handoff.reset()
        _launched.value = false
        eu.emufii.app.party.PartyController.runningSessionCode = null
        _netplayPrepared.value = false
        _netplayDone.value = false
        _netplayBusy.value = false
        setupTimeout?.cancel()
        if (trackRoom) clearSetup()
        waitingForRoom = false
        _manualAzaharSetup.value = null
        resetAzaharReady()
        launchAnnounced = false
        if (session.role == Session.Role.HOST && !trackRoom) scope.launch {
            client.setHostLaunched(session.code, false, session.token)
            if (weHostTheRoom) client.setHostReady(session.code, false, session.token)
        }
    }

    private fun canUseRoom(): Boolean {
        if (!classicRoom) return true
        if (!currentTunnel()) {
            _status.value = warning(context.getString(R.string.session_tunnel_rejoin))
            return false
        }
        return weHostTheRoom || _hostReady.value
    }

    private fun observeClassicHost(ready: Boolean) {
        if (_hostReady.value && !ready) {
            handoff.reset()
            if (session.backend == Backend.AZAHAR) forceAzaharRejoin = true
            _manualAzaharSetup.value = null
            _netplayPrepared.value = false
            _netplayDone.value = false
            _netplayBusy.value = false
            waitingForRoom = false
            _launched.value = false
            resetAzaharReady()
            clearSetup()
        }
        _hostReady.value = ready
    }

    private suspend fun runLaunch(
        onPs2Started: () -> Unit,
        onLaunched: () -> Unit,
    ): String {
        val rom = session.rom ?: return context.getString(R.string.session_no_rom_attached)
        // An armed plan left over makes the automation fight the player in-game.
        if (session.backend.hasNetplay) clearSetup()
        val (result, emulator) = when (session.backend) {
            Backend.AZAHAR -> azahar.launchGame(rom.uri, plan = null) to "Azahar"
            Backend.EDEN -> eden.launchGame(
                rom.uri,
                plan = null,
                automationOn = azahar.isNetplayAutomationEnabled()
            ) to "Eden"

            Backend.PPSSPP -> {
                if (hostedPsp != null) {
                    if (_hostedPspGate.value == LaunchGate.PspRejoin) return context.getString(R.string.session_psp_rejoin)
                    val readiness = hostedPsp.preflight(
                        heartbeat = {
                            EmufiiWgManager.hostedPspPresence.pulseRelaySession(session.code, profile.id, profile.name)
                                .getOrNull()?.memberHandle
                        },
                        readRoom = { client.getSession(session.code) },
                        tunnel = { EmufiiWgManager.state.value },
                    )
                    updateHostedPspGate(readiness)
                    val blocked = _hostedPspGate.value?.let(::hostedPspLaunchMessage)
                    if (blocked != null) return context.getString(blocked)
                }
                ppsspp.launchPrivateGame(rom, (hostedPsp?.room ?: session.room)?.host).also {
                    if (it is LaunchResult.Error) refreshPspSetup()
                } to "PPSSPP"
            }
            // Resume the existing task, no armed plan: it would refill the form over a running game.
            Backend.DOLPHIN -> {
                val result = DolphinLauncher(context, rom.console).launch()
                return if (result == LaunchResult.Success) {
                    onLaunched()
                    context.getString(R.string.session_dolphin_lobby_opened)
                } else {
                    context.getString(R.string.err_not_installed, "Dolphin")
                }
            }
            Backend.ARMSX2 -> {
                // No fallback launch: skipping the per-game layer boots with the previous session's room and role.
                val plan = session.netplayPlan(profileName = null)
                    ?: return context.getString(R.string.session_netplay_no_address)
                val result = Ps2Launcher(context).launchPrivateGame(rom, plan)
                if (result == LaunchResult.Success) onPs2Started()
                result to "ARMSX2"
            }

            Backend.MELONDS -> {
                if (session.hostIp.isBlank()) return context.getString(R.string.session_netplay_no_address)
                // Any other DS emulator ignores the netplay extras and runs the game alone, silently.
                val ds = eu.emufii.app.library.EmulatorPick.packageFor(context, eu.emufii.app.library.Console.DS)
                if (ds == null) {
                    eu.emufii.app.telemetry.SessionTelemetry.report("edition_missing", emu = "none")
                    return context.getString(R.string.launch_ds_edition_missing) + ". " +
                        context.getString(R.string.launch_ds_edition_hint)
                }
                eu.emufii.app.wfc.MelonDs(context).launchNetplay(
                    rom.uri,
                    isHost = session.role == Session.Role.HOST,
                    hostAddress = session.hostIp,
                    players = _members.value.size
                ).also {
                    if (it == LaunchResult.Success && session.role == Session.Role.HOST) {
                        scope.launch { client.setHostReady(session.code, true, session.token) }
                    }
                } to "WatermelonDS"
            }

            Backend.EMUFII -> {
                val host = session.role == Session.Role.HOST
                val seating = RetroSeats.of(rom.console, _members.value, _myHandle.value, host)
                    ?: return context.getString(when {
                        rom.console.twoPlayerRoom -> R.string.retro_two_players
                        host -> R.string.retro_need_players
                        else -> R.string.retro_no_seat
                    })
                eu.emufii.app.retro.RetroLaunch.start(
                    context,
                    eu.emufii.app.retro.RetroActivity.launchIntent(
                        context, rom.uri, rom.console,
                        if (host) eu.emufii.app.retro.RetroActivity.MODE_HOST
                        else eu.emufii.app.retro.RetroActivity.MODE_GUEST,
                        code = session.code, seat = seating.seat, seats = seating.seats, productCode = rom.productCode,
                        filename = rom.filename, linkRoomId = session.linkRoomId, partner = session.linkPartner,
                        linkSubnet = session.linkSubnet,
                        videoGame = rom.videoGameKey ?: eu.emufii.app.library.GameOverrides.keyOf(rom),
                    )
                ) to "Emufii"
            }

            Backend.NONE -> return context.getString(R.string.session_unsupported_console)
        }
        val emu = "$emulator " + (rom.console.let { eu.emufii.app.library.emulatorVersion(context, it) } ?: "?")
        eu.emufii.app.telemetry.SessionTelemetry.report(
            if (result == LaunchResult.Success) "launch_ok" else "launch_failed",
            detail = if (result == LaunchResult.Success) null else result::class.simpleName,
            emu = emu
        )
        return when (result) {
            LaunchResult.Success -> {
                onLaunched()
                context.getString(
                    if (session.backend == Backend.ARMSX2) R.string.session_ps2_launch_requested
                    else R.string.session_launching,
                    rom.displayName,
                )
            }

            LaunchResult.NotInstalled -> context.getString(R.string.err_not_installed, emulator)
            is LaunchResult.NoNetplayUi -> context.getString(
                R.string.err_no_netplay_ui,
                emulator,
                result.versionName ?: "?"
            )

            is LaunchResult.Error -> context.getString(R.string.err_generic, result.message)
        }
    }

    private fun runPrepareNetplay(
        profileName: String?, cartridge: AzaharCartridge?, manualAzahar: Boolean, buffer: Int?,
    ): String? {
        val source = if (session.managedAzahar) session.copy(room = _azaharRoom.value, hostIp = "")
            else session.withRoomWifi(roomWifi.state.value)
        val plan = source.netplayPlan(profileName)?.copy(forceAzaharRejoin = forceAzaharRejoin)
            ?: return context.getString(R.string.session_netplay_no_address)
        val (result, emulator) = when (session.backend) {
            Backend.AZAHAR -> {
                val result = if (manualAzahar) {
                    NetplayAutomation.clear(PlanStore(context))
                    azahar.launch()
                } else {
                    val game = if (azaharReady != null) session.rom?.let {
                        AzaharLaunch(it.uri, eu.emufii.app.library.EmulatorLaunchGuard.displayId())
                    } else null
                    azaharLaunch = game
                    azahar.openForNetplay(plan.copy(azaharLaunch = game), cartridge)
                }
                result to "Azahar"
            }
            Backend.EDEN -> eden.openForNetplay(plan) to "Eden"
            Backend.DOLPHIN -> DolphinLauncher(context, session.console ?: eu.emufii.app.library.Console.GAMECUBE).openForNetplay(
                plan.copy(dolphinBuffer = buffer, dolphinTunnel = session.tunnelAttempt),
                automationOn = _automationOn.value,
            ) to "Dolphin"
            // DEV9 initialises at boot, so the port must be set before the game starts.
            Backend.ARMSX2 -> Ps2Launcher(context).openForLocalLink(
                plan,
                automationOn = azahar.isNetplayAutomationEnabled()
            ) to "ARMSX2"

            else -> return null
        }
        return when (result) {
            LaunchResult.Success -> null
            LaunchResult.NotInstalled -> context.getString(R.string.err_not_installed, emulator)
            is LaunchResult.NoNetplayUi -> context.getString(
                R.string.err_no_netplay_ui, emulator, result.versionName ?: "?"
            )

            is LaunchResult.Error -> context.getString(R.string.err_generic, result.message)
        }
    }

    private fun observeAzaharRelay(endpoint: RoomRef?, ready: Boolean) {
        val relay = azaharRelay ?: return
        if (relay.observe(endpoint, SystemClock.elapsedRealtime())) {
            handoff.reset()
            waitingForRoom = false
            forceAzaharRejoin = true
            _manualAzaharSetup.value = null
            _netplayPrepared.value = false
            _netplayDone.value = false
            _netplayBusy.value = false
            _launched.value = false
            resetAzaharReady()
            clearSetup()
            _status.value = warning(context.getString(R.string.session_azahar_rejoin_needed))
        }
        _azaharRoom.value = relay.confirmed
        _hostReady.value = ready && relay.confirmed != null
    }
}

@Composable
internal fun rememberSessionScreenState(
    session: Session,
    client: CoordinatorClient,
    profile: Profile,
    onSessionEnded: () -> Unit,
): SessionScreenState {
    val context = LocalContext.current
    val room = if (session.classicNetplay || session.managedAzahar) session else null
    return key(room) {
        val scope = rememberCoroutineScope()
        remember(session.code) {
            SessionScreenState(
                context = context.applicationContext,
                session = session,
                client = client,
                profile = profile,
                roms = RomsRepository.get(context),
                azahar = AzaharLauncher(context),
                eden = EdenLauncher(context),
                ppsspp = PpssppLauncher(context),
                scope = scope,
                onSessionEnded = onSessionEnded,
            )
        }
    }
}

private const val BUSY_GIVE_UP_MS = 60_000L

/** What the session has to say: the kind picks the icon, the colour and whether it fades by itself. */
internal data class SessionNotice(val text: String, val kind: Kind) {
    enum class Kind { INFO, PROGRESS, WARNING, ERROR }
}

private fun info(text: String) = SessionNotice(text, SessionNotice.Kind.INFO)
private fun warning(text: String) = SessionNotice(text, SessionNotice.Kind.WARNING)
private fun failure(text: String) = SessionNotice(text, SessionNotice.Kind.ERROR)

/** Your friends with whether each is online, online ones first, then by name. */
internal suspend fun invitableFriends(context: Context, client: CoordinatorClient, profileId: String): List<Pair<eu.emufii.app.profile.Friend, Boolean>> {
    val friends = eu.emufii.app.profile.FriendStore.get(context).friends.value
    val online = client.friendStatuses(friends.map { it.code }, profileId).getOrNull()?.present?.keys.orEmpty()
    return friends.map { it to (it.code in online) }
        .sortedWith(compareByDescending<Pair<eu.emufii.app.profile.Friend, Boolean>> { it.second }
            .thenBy { (it.first.name ?: it.first.displayCode).lowercase() })
}
