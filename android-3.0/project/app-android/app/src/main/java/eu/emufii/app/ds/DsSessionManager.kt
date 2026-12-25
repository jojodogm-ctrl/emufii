package eu.emufii.app.ds

import android.content.Context
import android.net.Network
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.library.ConsoleSetup
import eu.emufii.app.library.Rom
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.Member
import eu.emufii.app.network.RemoteSession
import eu.emufii.app.profile.Profile
import eu.emufii.app.secondscreen.panelDisplayId
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.library.GameOverrides
import eu.emufii.app.session.RomRef
import eu.emufii.app.session.SessionCodes
import eu.emufii.dshle.DsHleRuntime
import eu.emufii.dsnemul.DsNemulRuntime
import eu.emufii.dsnemul.NemulRoundRequest
import eu.emufii.app.wg.EmufiiWgManager
import eu.emufii.app.wg.WgTunnelInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

data class DsSessionView(
    val code: String,
    val title: String,
    val spec: DsSessionSpec,
    val host: Boolean,
    val members: List<Member> = emptyList(),
    val launching: Boolean = false,
    val runtimeActive: Boolean = false,
    val error: String? = null,
    /** The game as the library holds it, for the room's art; null when this device lacks it. */
    val rom: RomRef? = null,
    /** This device's member handle, to tell its own seat from the others. */
    val me: String? = null,
    val silverAdmissionUsed: Boolean = false,
) {
    val hasHleLobby: Boolean get() = spec.mode == DsTier.GOLD
    val silverEnded: Boolean get() = !hasHleLobby && silverAdmissionUsed && !runtimeActive && !launching
}

/** Owns the control-plane lease while either internal game Activity is visible.
 * Native capabilities remain memory-only and are fetched anew at each launch. */
class DsSessionManager private constructor(private val context: Context) {
    private val client = CoordinatorClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private val state = MutableStateFlow<DsSessionView?>(null)
    val session: StateFlow<DsSessionView?> = state.asStateFlow()
    private var lease: Lease? = null
    private var heartbeat: Job? = null
    private val releaseTunnel = AtomicReference<(() -> Unit)?>()
    private class SilverHost(val rom: Rom, val identity: DsGameIdentity, val private: Boolean)
    private class Lease(val profile: Profile, val identityKey: String, val rom: RomRef?,
        val ownerToken: String?, var memberToken: String, val silverHost: SilverHost? = null)

    init {
        scope.launch { DsHleRuntime.active.collect { updateRuntime() } }
        scope.launch { DsNemulRuntime.active.collect { active ->
            updateRuntime()
            // SILVER borrowed the Emufii tunnel for its relay: give it back when the round's engine is gone.
            if (!active) closeSilverTunnel()
        } }
        scope.launch { eu.emufii.app.profile.DeviceSession.state.collect { device->
            if(!device.active&&state.value!=null)failLease("Cette session HLE nécessite un appareil Emufii actif.")
        } }
        scope.launch { eu.emufii.app.settings.EmufiiOnline.enabled.collect { online->
            if(!online&&state.value!=null)failLease("Emufii Online est désactivé.")
        } }
    }
    private fun updateRuntime() {
        state.value = state.value?.copy(runtimeActive = DsHleRuntime.active.value || DsNemulRuntime.active.value)
    }

    suspend fun create(rom: Rom, identity: DsGameIdentity, players: Int, private: Boolean, profile: Profile,
        guestBoot: String? = null): Result<Unit> = operation {
        lock.withLock {
            require(DsCatalog.enabled) { "Le multijoueur DS est indisponible sur cette version." }
            checkIdle()
            val intendedParty = eu.emufii.app.party.PartyController.state.value.party?.code
            val identityKey = DsSessionPolicy.identityKey(CoordinatorClient.identityKey)
            val assessed = DsCatalog.assess(context, rom.uri)
            val actual = if (DsHleRuntime.testEnvironment && identity.profiles.isEmpty()) assessed.original() else assessed
            require(actual == identity) { "La ROM a changé depuis sa vérification." }
            val spec = DsCatalog.choose(actual, players, guestBoot)
            if (spec.mode == DsTier.SILVER) {
                require(assessed.acceptsSilver(spec, DsEdition.hleOnly(rom), DsHleRuntime.testEnvironment)) {
                    context.getString(R.string.ds_hle_incompatible)
                }
            }
            var last: Throwable? = null
            var created: eu.emufii.app.network.CreatedSession? = null
            var requestedCode: String? = null
            repeat(4) {
                if (created != null) return@repeat
                val candidate = SessionCodes.generate()
                requestedCode = candidate
                val result = client.createSession(candidate, rom.sessionId, rom.displayName,
                    profile.name, profile.id, console = "nds", private = private,
                    emulatorVersion = spec.runtimeVersion, ds = spec)
                created = result.getOrNull(); last = result.exceptionOrNull()
                if (created == null && (last as? CoordinatorError.Http)?.status != 409) throw requireNotNull(last)
            }
            val reply = created ?: throw (last ?: IllegalStateException("Impossible de créer la session DS."))
            try {
                DsSessionPolicy.requireDescriptor(requireNotNull(requestedCode), spec, reply.code, reply.ds)
                val ownerToken = DsSessionPolicy.bearer(reply.token)
                val member = client.heartbeat(reply.code, profile.id, profile.name).getOrThrow()
                val memberToken = DsSessionPolicy.bearer(member.memberToken ?: reply.memberToken)
                require(CoordinatorClient.identityKey == identityKey) { "Le profil a changé pendant la création." }
                if (intendedParty != null) eu.emufii.app.party.PartyController.offerHostedSession(intendedParty, reply.code,
                    rom.displayName, rom.sessionId, "nds", ownerToken).getOrThrow()
                lease = Lease(profile, identityKey, RomRef(rom.uri, rom.displayName, rom.console,
                    rom.titleIdHex, rom.filename, rom.productCode, rom.ps2ElfCrc, videoGameKey = GameOverrides.keyOf(rom)),
                    ownerToken, memberToken,
                    if (spec.mode == DsTier.SILVER) SilverHost(rom, actual, private) else null)
                state.value = DsSessionView(reply.code, rom.displayName, spec, host = true, rom = lease?.rom, me = member.memberHandle)
                keepAlive()
            } catch (e: Throwable) {
                withContext(NonCancellable) { client.deleteSession(reply.code, reply.token) }
                throw e
            }
        }
    }

    suspend fun join(remote: RemoteSession, rom: RomRef?, profile: Profile): Result<Unit> = operation {
        lock.withLock {
            require(DsCatalog.enabled) { "Le multijoueur DS est indisponible sur cette version." }
            checkIdle()
            val identityKey = DsSessionPolicy.identityKey(CoordinatorClient.identityKey)
            val spec = requireNotNull(remote.ds) { "Cette session ne possède pas de moteur DS intégré." }
            DsSessionPolicy.requireDescriptor(remote.code, spec, remote.code, remote.ds)
            require(DsJoinPolicy.route(remote) == SessionJoinRoute.HLE)
            val cartridge = if (spec.mode == DsTier.SILVER) {
                // SILVER: the unmodified game, each player on their own cartridge with the host's exact bytes.
                require(DsCatalog.validate(context, spec)) { context.getString(R.string.ds_hle_incompatible) }
                require(DsJoinPolicy.configured(spec, remote.dsRuntime, true)) { context.getString(R.string.ds_relay_unavailable) }
                require(rom?.console == Console.DS) { context.getString(R.string.ds_player_local_required) }
                val assessed = DsCatalog.assess(context, rom!!.uri)
                require(assessed.sha256 == spec.romSha256) {
                    context.getString(R.string.flow_ds_rom_differs)
                }
                require(!assessed.encryptedSecureArea) { context.getString(R.string.ds_hle_encrypted_dump) }
                require(assessed.acceptsSilver(spec, DsEdition.hleOnly(rom.console, rom.productCode), DsHleRuntime.testEnvironment)) {
                    context.getString(R.string.ds_hle_incompatible)
                }
                rom
            } else {
                val localProfile = requireNotNull(DsCatalog.profile(context, spec)) { context.getString(R.string.ds_hle_incompatible) }
                require(DsJoinPolicy.configured(spec, remote.dsRuntime, true)) { "Le relais HLE est indisponible." }
                DsJoinPolicy.guestCartridge(localProfile, spec, rom,
                    isDs = { it.console == Console.DS }, sha256 = { DsCatalog.assess(context, it.uri).sha256 },
                    message = context::getString)
            }
            val member = client.heartbeat(remote.code, profile.id, profile.name).getOrThrow()
            val token = DsSessionPolicy.bearer(member.memberToken)
            require(CoordinatorClient.identityKey == identityKey) { "Le profil a changé pendant la connexion." }
            lease = Lease(profile, identityKey, cartridge, null, token)
            state.value = DsSessionView(remote.code, remote.romTitle ?: "Nintendo DS", spec,
                host = false, members = remote.members, rom = rom, me = member.memberHandle)
            keepAlive()
        }
    }

    private fun keepAlive() {
        heartbeat?.cancel()
        val current = requireNotNull(state.value)
        val credentials = requireNotNull(lease)
        heartbeat = scope.launch {
            maintainMembership(current.spec.mode, renew = { renew(current, credentials) },
                refresh = { refresh(current, credentials) })
        }
    }

    private suspend fun renew(current: DsSessionView, credentials: Lease): Renewal {
        if (lease !== credentials) return Renewal.STOP
        if (CoordinatorClient.identityKey != credentials.identityKey) {
            failLease("Le profil a changé. Quitte cette session avant d’en ouvrir une autre.")
            return Renewal.STOP
        }
        val pulse = client.heartbeat(current.code, credentials.profile.id, credentials.profile.name)
        if (lease !== credentials) return Renewal.STOP
        terminalPollError(DsSessionPolicy.Poll.HEARTBEAT, pulse.exceptionOrNull())?.let {
            failLease(it)
            return Renewal.STOP
        }
        pulse.getOrNull()?.memberToken?.let {
            try { credentials.memberToken = DsSessionPolicy.bearer(it) }
            catch (_: IllegalArgumentException) {
                failLease("L’admission de la session DS est invalide.")
                return Renewal.STOP
            }
        }
        return if (pulse.exceptionOrNull() is CoordinatorError.Unreachable) Renewal.RETRY else Renewal.NORMAL
    }

    private suspend fun refresh(current: DsSessionView, credentials: Lease): Boolean {
        if (lease !== credentials) return false
        if (CoordinatorClient.identityKey != credentials.identityKey) {
            failLease("Le profil a changé. Quitte cette session avant d’en ouvrir une autre.")
            return false
        }
        client.announcePresence(credentials.profile.id, credentials.profile.name, inSession = true)
        if (DsHleRuntime.active.value) eu.emufii.app.party.PartyController.gameActivity(current.code)
        val remote = client.getSession(current.code)
        if (lease !== credentials) return false
        terminalPollError(DsSessionPolicy.Poll.SNAPSHOT, remote.exceptionOrNull())?.let {
            failLease(it)
            return false
        }
        remote.getOrNull()?.let {
            try { DsSessionPolicy.requireDescriptor(current.code, current.spec, it.code, it.ds) }
            catch (_: IllegalArgumentException) {
                failLease("Le protocole de la session a changé.")
                return false
            }
            state.value = state.value?.copy(members = it.members)
        }
        return true
    }

    suspend fun launchGame(expectedCode: String? = null, activityOptions: android.os.Bundle? = null): Result<Unit> =
        launchGame(expectedCode, activityOptions, null)

    internal suspend fun launchGame(expectedCode: String?, activityOptions: android.os.Bundle?,
                                    verifySharedTunnel: ((WgTunnelInfo) -> Unit)?): Result<Unit> = operation {
        lock.withLock {
            val round = requireNotNull(state.value)
            require(expectedCode == null || round.code == expectedCode)
            val credentials = requireNotNull(lease)
            require(!round.runtimeActive && !round.launching &&
                !DsHleRuntime.active.value && !DsNemulRuntime.active.value) { "Une partie est déjà active." }
            require(round.error == null) { round.error.orEmpty() }
            if (verifySharedTunnel != null) {
                require(eu.emufii.app.BuildConfig.DEBUG && DsCatalog.enabled && !round.host &&
                    expectedCode != null && activityOptions != null && round.spec.mode == DsTier.SILVER)
            }
            require(!round.silverAdmissionUsed) { "Start a new room for the rematch." }
            require(if (round.spec.mode == DsTier.SILVER) DsNemulRuntime.supported else DsHleRuntime.supported) {
                "The DS engine requires Android 13 or later on an ARM64 device."
            }
            require(CoordinatorClient.identityKey == credentials.identityKey) { "Le profil de cette session a changé." }
            val key = credentials.identityKey
            val memberBearer = credentials.memberToken
            state.value = round.copy(launching = true, error = null)
            try {
                // Re-check the immutable descriptor immediately before a new admission.
                // A missing/malformed DS response must never enter the legacy WG path.
                val remote = client.getSession(round.code).getOrThrow()
                DsSessionPolicy.requireDescriptor(round.code, round.spec, remote.code, remote.ds)
                if (round.spec.mode == DsTier.SILVER) {
                    launchSilver(round, credentials, key, memberBearer, activityOptions, verifySharedTunnel,
                        SilverTunnel(round.code, remote.dsRuntime?.optJSONObject("service")))
                } else run {
                    val service = requireNotNull(remote.dsRuntime?.optJSONObject("service")) { "Le relais HLE est indisponible." }
                    require(DsHleRuntime.acceptsEndpoints(service.getString("directoryUrl"), service.getString("gatewayUrl"))) {
                        "Le relais HLE configuré ne correspond pas à cet APK."
                    }
                    val transport: DsHleSignedTransport = { path, method, body, bearer, max ->
                        client.dsRequest(path, method, body, bearer, max)
                    }
                    if (round.host) {
                        val rom = requireNotNull(credentials.rom)
                        require(DsCatalog.assess(context, rom.uri).sha256 == round.spec.romSha256) { "La ROM a changé." }
                        requireCurrentLease(credentials, round)
                        val access = DsHleHostAccess(context, round.code, requireNotNull(credentials.ownerToken),
                            credentials.profile, key, transport)
                        val request = DsHleRuntime.HostRequest(round.code, nativeName(credentials.profile.name, round.spec),
                            rom.uri, round.spec.gameId, round.spec.players,
                            requireNotNull(DsCatalog.profile(context, round.spec)).guestBoot,
                            requireNotNull(DsCatalog.profile(context, round.spec)).sdkAdapter, round.title)
                        val videoGame = rom.videoGameKey ?: GameOverrides.keyOf(rom)
                        if (DsHleRuntime.openHost(context, request, access, activityOptions, videoGame) !=
                            DsHleRuntime.LaunchResult.Started) {
                            withContext(NonCancellable + Dispatchers.IO) { runCatching { access.close() } }
                            error("Impossible d’ouvrir le moteur HLE.")
                        }
                    } else {
                        val localProfile = requireNotNull(DsCatalog.profile(context, round.spec)) {
                            context.getString(R.string.ds_hle_incompatible)
                        }
                        val access = DsHleGuestAccess(context, round.code, memberBearer, credentials.profile, key, localProfile, transport)
                        try {
                            val admission = withContext(Dispatchers.IO) { access.admission() }
                            require(admission.seat in 2..round.spec.players) { "Siège HLE incompatible avec cette session." }
                            requireCurrentLease(credentials, round)
                            val rom = DsJoinPolicy.guestCartridge(localProfile, round.spec, credentials.rom,
                                isDs = { it.console == Console.DS },
                                sha256 = { DsCatalog.assess(context, it.uri).sha256 },
                                message = context::getString)
                            requireCurrentLease(credentials, round)
                            val videoGame = (rom ?: credentials.rom)?.let { it.videoGameKey ?: GameOverrides.keyOf(it) }
                            check(DsHleRuntime.openGuest(context, admission.code,
                                nativeName(credentials.profile.name, round.spec), access, rom?.uri,
                                round.title, round.code, round.spec.players, activityOptions, videoGame) == DsHleRuntime.LaunchResult.Started) {
                                "Impossible d’ouvrir le moteur HLE."
                            }
                        } catch (e: Throwable) {
                            access.close()
                            throw e
                        }
                    }
                }
                updateRuntime()
            } finally { state.value = state.value?.copy(launching = false) }
        }
    }

    internal fun leaveHleRoom(code: String, onFailure: (Throwable) -> Unit) {
        scope.launch {
            if (state.value?.takeIf { it.hasHleLobby }?.code != code) return@launch
            leaveAfterStop(code) {
                eu.emufii.app.party.PartyController.withdrawSession(code)
            }.onFailure(onFailure)
        }
    }

    suspend fun rematch(expectedCode: String): Result<Unit> = operation {
        val round = requireNotNull(state.value)
        val credentials = requireNotNull(lease)
        val host = requireNotNull(credentials.silverHost)
        require(round.code == expectedCode && round.host && round.silverEnded)
        var withdrawn = false
        leaveAfterStop(expectedCode) {
            require(lease === credentials && credentials.identityKey == CoordinatorClient.identityKey)
            eu.emufii.app.party.PartyController.withdrawSession(expectedCode)
            withdrawn = true
        }.getOrThrow()
        check(withdrawn)
        create(host.rom, host.identity, round.spec.players, host.private, credentials.profile).getOrThrow()
    }

    suspend fun leave(expectedCode: String? = null): Result<Unit> = leaveAfterStop(expectedCode) {}

    private suspend fun leaveAfterStop(expectedCode: String?, withdraw: suspend () -> Unit): Result<Unit> = operation {
        lock.withLock {
            val round = state.value ?: return@withLock
            if (expectedCode != null && round.code != expectedCode) return@withLock
            val credentials = requireNotNull(lease)
            stopRuntime()
            // Keep the lease until each native process confirms retirement.
            while (DsHleRuntime.active.value || DsNemulRuntime.active.value) delay(100)
            withdraw()
            // Finish the last in-flight pulse before removal; it must not re-add
            // a guest or announce the old session after the final DELETE.
            heartbeat?.cancelAndJoin(); heartbeat = null
            try {
                val released = if (round.host) client.deleteSession(round.code, credentials.ownerToken)
                    else client.leaveSession(round.code, credentials.profile.id, credentials.memberToken)
                val failure = released.exceptionOrNull()
                if (failure != null && failure !is CoordinatorError.NotFound && failure !is CoordinatorError.Offline &&
                    !(failure is CoordinatorError.Http&&failure.status in setOf(401,403,409)))throw failure
            } catch (e: Throwable) {
                keepAlive()
                throw e
            }
            client.announcePresence(credentials.profile.id, credentials.profile.name, inSession = false)
            lease = null; state.value = null
        }
    }
    private fun terminalPollError(poll: DsSessionPolicy.Poll, error: Throwable?): String? {
        val failure = DsSessionPolicy.terminalFailure(error) ?: return null
        if (DsHleRuntime.testEnvironment) android.util.Log.w("EmufiiDsSession", failure.receipt(poll))
        return failure.message
    }
    private fun failLease(message: String) {
        stopRuntime()
        state.value = state.value?.copy(error = message)
    }
    private fun requireCurrentLease(credentials: Lease, round: DsSessionView) {
        val current = state.value
        require(lease === credentials && current != null && current.code == round.code && current.spec == round.spec &&
            current.error == null && CoordinatorClient.identityKey == credentials.identityKey) {
            "L’admission de la session a été retirée pendant le lancement."
        }
    }
    /** SILVER: N emulators on this device, linked through the authenticated UDP relay on the Emufii tunnel's
     * relay address (no public port, no firewall rule). The VPN consent is the ordinary one, asked by the UI. */
    private suspend fun launchSilver(round: DsSessionView, credentials: Lease, key: String, memberBearer: String,
                                     activityOptions: android.os.Bundle?, verifySharedTunnel: ((WgTunnelInfo) -> Unit)?,
                                     route: SilverTunnel) {
        val rom = requireNotNull(credentials.rom) { context.getString(R.string.ds_player_local_required) }
        require(DsCatalog.assess(context, rom.uri).sha256 == round.spec.romSha256) { "La ROM a changé." }
        if (verifySharedTunnel == null) {
            require(EmufiiWgManager.prepare(context) == null) { "Emufii a besoin de l’autorisation VPN pour cette partie." }
        }
        val tunnel = client.claimAddress(round.code, EmufiiWgManager.publicKey(context),
            credentials.profile.name, credentials.profile.id).getOrThrow()
        requireCurrentLease(credentials, round)
        route.requireClaim(tunnel)
        val owner = route.Owner<Network>(tunnel)
        if (verifySharedTunnel == null) {
            route.awaitIdle(EmufiiWgManager.state)
            requireCurrentLease(credentials, round)
            EmufiiWgManager.start(context, round.code, tunnel)
            releaseTunnel.set {
                if (owner.canStop(EmufiiWgManager.state.value) { route.network(context, tunnel) }) {
                    EmufiiWgManager.stop(context)
                }
            }
        } else {
            verifySharedTunnel(tunnel)
        }
        try {
            val network = if (verifySharedTunnel == null) {
                route.awaitOnline(EmufiiWgManager.state, tunnel) { route.network(context, tunnel) }
                    .also { owner.network = it }
            } else null
            requireCurrentLease(credentials, round)
            state.value = state.value?.copy(silverAdmissionUsed = true)
            val bytes = client.dsRequest("/sessions/${round.code}/ds/admission", "POST",
                JSONObject().put("id", credentials.profile.id).put("key", key)
                    .put("protocol", NemulRoundRequest.WIRE_PROTOCOL)
                    .put("runtimeSha256", NemulRoundRequest.ENGINE_SHA256)
                    .put("runtimeVersion", round.spec.runtimeVersion), memberBearer, 4096).getOrThrow()
            val admission = try { DsSilverAdmission.parse(JSONObject(bytes.toString(Charsets.UTF_8)), round.spec.players) }
                finally { bytes.fill(0) }
            val request = try {
                route.requireEndpoint(admission.address, admission.port)
                if (verifySharedTunnel != null) verifySharedTunnel(tunnel)
                else route.requireCurrent(EmufiiWgManager.state, tunnel, checkNotNull(network)) {
                    route.network(context, tunnel)
                }
                requireCurrentLease(credentials, round)
                require(round.host == (admission.seat == 1))
                NemulRoundRequest(rom.uri, round.spec.romSha256, admission.room,
                    admission.seat, round.spec.players, admission.inputDelay, admission.address, admission.port,
                    admission.sessionId, admission.capability, playerName(credentials.profile, round.spec),
                    NemulRoundRequest.WIRE_PROTOCOL, round.spec.runtimeVersion)
            } finally { admission.erase() }
            val lower = if (activityOptions == null && SettingsStore.get(context).secondScreen.value)
                panelDisplayId(context) else null
            val videoGame = rom.videoGameKey ?: GameOverrides.keyOf(rom)
            check(DsNemulRuntime.open(context, request, activityOptions, lower, videoGame) ==
                DsNemulRuntime.LaunchResult.Started) {
                "Impossible d’ouvrir le moteur argent."
            }
        } catch (e: Throwable) {
            if (!DsNemulRuntime.active.value) closeSilverTunnel()
            throw e
        }
    }
    // Silver only: the coordinator admits an HLE guest only under its profile name.
    private fun playerName(profile: Profile, spec: DsSessionSpec): String {
        val name = if (ConsoleSetup.done(context, Console.DS)) ConsoleSetup.load(context, Console.DS, profile.name).name
            else profile.name
        return nativeName(name.ifBlank { profile.name }, spec)
    }

    private fun closeSilverTunnel() {
        releaseTunnel.getAndSet(null)?.invoke()
    }
    private fun stopRuntime() {
        DsHleRuntime.requestClose(); DsNemulRuntime.requestClose()
        if (!DsNemulRuntime.active.value) closeSilverTunnel()
    }
    private fun checkIdle() {
        require(state.value == null && !DsHleRuntime.active.value && !DsNemulRuntime.active.value) {
            "Quitte la session DS en cours avant d’en ouvrir une autre."
        }
    }
    private suspend fun <T> operation(block: suspend () -> T): Result<T> = try { Result.success(block()) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }
    companion object {
        @Volatile private var instance: DsSessionManager? = null
        fun get(context: Context): DsSessionManager = instance ?: synchronized(this) {
            instance ?: DsSessionManager(context.applicationContext).also { instance = it }
        }
        internal fun nativeName(name: String, spec: DsSessionSpec): String {
            val clean = if (spec.mode == DsTier.SILVER) name.filter { it.code in 32..126 }
                else name.filterNot { Character.isISOControl(it) || it.isSurrogate() ||
                    Character.getType(it) == Character.FORMAT.toInt() ||
                    it in '\u2028'..'\u202e' || it in '\u2066'..'\u2069' || it in "\u061c\u200e\u200f" }
            return clean.trim().take(if (spec.gameId == "mpds") 8 else 10).ifBlank { "Joueur" }
        }
    }
}

/** Protocol checks shared by polling and launch so a changed or malformed
 * public descriptor cannot silently select another transport or native layout. */
internal object DsSessionPolicy {
    private val CODE = Regex("[A-Z0-9-]{3,16}")
    private val IDENTITY = Regex("[0-9a-f]{64}")
    fun identityKey(value: String?): String = requireNotNull(value) {
        "L’identité Emufii doit être disponible avant de rejoindre une session DS."
    }.also { require(IDENTITY.matches(it)) { "Identité Emufii invalide." } }

    fun bearer(value: String?): String = requireNotNull(value) {
        "L’admission privée de la session DS est absente."
    }.also { require(it.length in 32..128 && it.all { c -> c.code in 33..126 }) {
        "L’admission privée de la session DS est invalide."
    } }

    fun requireDescriptor(expectedCode: String, expected: DsSessionSpec,
        actualCode: String, actual: DsSessionSpec?) {
        require(CODE.matches(expectedCode) && actualCode == expectedCode && actual == expected &&
            DsSessionSpec.parse(expected.transport, expected.toJson()) == expected) {
            "Le protocole de la session DS a changé."
        }
    }

    enum class Poll { HEARTBEAT, SNAPSHOT }
    enum class Reason { HOST_CLOSED, DEVICE_INACTIVE_LOCAL, DEVICE_INACTIVE_REMOTE, ADMISSION_REFUSED, INVALID_RESPONSE }
    data class TerminalFailure(val message: String, val reason: Reason, val status: Int? = null) {
        // Deliberately excludes room, player, URL, identity, exception text and server detail.
        fun receipt(poll: Poll): String = "poll=${poll.name} reason=${reason.name} status=${status ?: "none"}"
    }
    private const val INACTIVE = "Cet appareil n’est plus actif pour Emufii Online. Active-le dans ton profil avant de rejoindre une session."

    fun terminalError(error: Throwable?): String? = terminalFailure(error)?.message

    fun terminalFailure(error: Throwable?): TerminalFailure? = when (error) {
        null -> null
        is CoordinatorError.NotFound -> TerminalFailure("L’hôte a fermé cette session.", Reason.HOST_CLOSED)
        is CoordinatorError.Unreachable -> null
        is CoordinatorError.DeviceInactive -> TerminalFailure(INACTIVE, Reason.DEVICE_INACTIVE_LOCAL, 409)
        is CoordinatorError.Http -> if (error.status in setOf(400, 401, 403, 409)) {
            if (error.status == 403 && error.detail == "device_inactive")
                TerminalFailure(INACTIVE, Reason.DEVICE_INACTIVE_REMOTE, 403)
            else TerminalFailure("L’admission privée de cette session DS n’est plus valide.", Reason.ADMISSION_REFUSED, error.status)
        } else null
        else -> TerminalFailure("La réponse de la session DS est invalide.", Reason.INVALID_RESPONSE)
    }
}

internal class DsSilverAdmission(val room: String, val seat: Int, val inputDelay: Int,
    val address: String, val port: Int, val sessionId: ByteArray, val capability: ByteArray) {
    fun erase() { sessionId.fill(0); capability.fill(0) }
    override fun toString() = "DsSilverAdmission(redacted)"
    companion object {
        fun parse(json: JSONObject, players: Int): DsSilverAdmission {
            require(json.keys().asSequence().toSet() == setOf("protocol", "runtimeVersion", "runtimeSha256", "sessionId", "room",
                "seat", "capability", "relayAddress", "relayPort", "inputDelay"))
            require(players in 2..4 && json.get("protocol") == NemulRoundRequest.WIRE_PROTOCOL &&
                json.get("runtimeVersion") == NemulRoundRequest.RUNTIME_VERSION &&
                json.get("runtimeSha256") == NemulRoundRequest.ENGINE_SHA256)
            fun integer(key: String): Int = requireNotNull(json.get(key) as? Int) { "Admission DS invalide." }
            val room = requireNotNull(json.get("room") as? String).also { require(it.matches(Regex("[A-F0-9]{15}"))) }
            val seat = integer("seat").also { require(it in 1..players) }
            val delay = integer("inputDelay").also { require(it == 4) }
            val port = integer("relayPort").also { require(it in 1..65535) }
            val address = requireNotNull(json.get("relayAddress") as? String)
            val parts = address.split('.')
            require(parts.size == 4 && parts.all { it.matches(Regex("0|[1-9][0-9]{0,2}")) && it.toInt() in 0..255 } &&
                parts.first().toInt() in 1..223 && address != "255.255.255.255")
            fun hex(key: String, count: Int): ByteArray = requireNotNull(json.get(key) as? String).also {
                require(it.matches(Regex("[0-9a-f]{$count}")) && it.any { digit -> digit != '0' })
            }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val sessionId = hex("sessionId", 32)
            require((0..7).any { sessionId[it] != 0.toByte() })
            return DsSilverAdmission(room, seat, delay, address, port, sessionId, hex("capability", 64))
        }
    }
}
