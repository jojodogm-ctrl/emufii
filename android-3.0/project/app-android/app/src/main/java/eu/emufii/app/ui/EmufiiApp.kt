package eu.emufii.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.Manifest
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.LocalEnsureVpnPermission
import eu.emufii.app.R
import eu.emufii.app.artwork.ArtworkPreload
import eu.emufii.app.artwork.LibraryJingles
import eu.emufii.app.azahar.NetplayAutomation
import eu.emufii.app.azahar.PlanStore
import eu.emufii.app.azahar.azaharHostPort
import eu.emufii.app.compat.CompatCheck
import eu.emufii.app.compat.LocalCompatDb
import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console
import eu.emufii.app.library.ConsoleSetup
import eu.emufii.app.library.GameTitles
import eu.emufii.app.library.Rom
import eu.emufii.app.ds.DsCatalog
import eu.emufii.app.ds.DsHostChoice
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.library.RomFileHash
import eu.emufii.app.library.allEmulators
import eu.emufii.app.library.emulatorVersion
import eu.emufii.app.ui.components.VersionMismatchDialog
import eu.emufii.app.ui.components.ConsoleSetupDialog
import eu.emufii.app.ui.components.GhostButton
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.ui.components.PadDialogText
import kotlinx.coroutines.CompletableDeferred
import eu.emufii.app.meta.LocalGameMetaDb
import eu.emufii.app.artwork.ArtDb
import eu.emufii.app.meta.MetaCheck
import eu.emufii.app.network.CoordinatorClient
import eu.emufii.app.network.RelayRegions
import eu.emufii.app.network.RemoteSession
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.CreatedSession
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.notify.FriendEvent
import eu.emufii.app.notify.FriendWatchJob
import eu.emufii.app.notify.FriendWatcher
import eu.emufii.app.notify.Notifications
import eu.emufii.app.notify.TeamBulletin
import eu.emufii.app.profile.Friend
import eu.emufii.app.profile.FriendStore
import eu.emufii.app.profile.Profile
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.ps2.Ps2NetworkProfile
import eu.emufii.app.secondscreen.PadLegendBar
import eu.emufii.app.secondscreen.PanelFriend
import eu.emufii.app.library.compatKeys
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import eu.emufii.app.ui.sky.LocalSky
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.ShellPage
import eu.emufii.app.ui.sky.ShellTab
import eu.emufii.app.ui.sky.SkyHost
import eu.emufii.app.ui.sky.themed
import eu.emufii.app.ui.sky.SkyNavigation
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.sky.shellPadding
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.components.ServerPickerHost
import eu.emufii.app.ui.dual.LocalScreenMode
import eu.emufii.app.ui.dual.ProvidePanelParent
import eu.emufii.app.ui.dual.ScreenMode
import eu.emufii.app.secondscreen.SecondScreen
import eu.emufii.app.secondscreen.SecondScreenModel
import eu.emufii.app.secondscreen.rememberPanelLayout
import eu.emufii.app.session.RomRef
import eu.emufii.app.retro.LinkRoom
import eu.emufii.app.retro.LinkWire
import eu.emufii.app.retro.RetroSeats
import eu.emufii.app.ui.components.LinkHostChoice
import eu.emufii.app.ui.components.LinkRoomPicker
import eu.emufii.app.session.Session
import eu.emufii.app.session.HostedPspRoute
import eu.emufii.app.session.HostedPspStatus
import eu.emufii.app.session.SessionCodes
import eu.emufii.app.session.azaharEndpoint
import eu.emufii.app.session.classicNetplay
import eu.emufii.app.session.usesClassicNetplay
import eu.emufii.app.session.isAzaharEndpoint
import eu.emufii.app.session.isAzaharRelayUnavailable
import eu.emufii.app.session.isRoomCodeCollision
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.tunnel.TunnelHolder
import eu.emufii.app.tunnel.slotIsFree
import eu.emufii.app.tunnel.tunnelHolder
import eu.emufii.app.ui.notify.DiscordInviteNotice
import eu.emufii.app.ui.notify.Notice
import eu.emufii.app.ui.notify.NoticeAction
import eu.emufii.app.ui.notify.NoticeHost
import eu.emufii.app.ui.notify.NoticeKind
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.notify.PartyInviteNotice
import eu.emufii.app.ui.notify.SessionInviteNotice
import eu.emufii.app.ui.notify.StandingNotice
import eu.emufii.app.ui.notify.friendNotice
import eu.emufii.app.ui.notify.socialNotice
import eu.emufii.app.ui.notify.closureMessage
import eu.emufii.app.ui.notify.teamNotice
import eu.emufii.app.ui.components.TunnelConflictDialog
import eu.emufii.app.ui.components.LocalPhysicalLaunchDestination
import eu.emufii.app.ui.components.PhysicalLaunchNavigationState
import eu.emufii.app.ui.components.SessionCartridge
import eu.emufii.app.ui.components.SessionCartridgeHost
import eu.emufii.app.ui.sky.FriendsPopupHost
import eu.emufii.app.ui.sky.StatusBox
import eu.emufii.app.ui.screens.JoinScreen
import eu.emufii.app.ui.screens.LibraryScreen
import eu.emufii.app.ui.screens.DiscordSignInDialog
import eu.emufii.app.ui.screens.onboarding.OnbRear
import eu.emufii.app.ui.screens.onboarding.OnboardingScreen
import eu.emufii.app.ui.screens.PreparingScreen
import eu.emufii.app.ui.screens.PspOnlineScreen
import eu.emufii.app.ui.screens.SessionFinderScreen
import eu.emufii.app.ui.screens.SessionScreen
import eu.emufii.app.ui.screens.SplashScreen
import eu.emufii.app.ui.screens.WfcScreen
import eu.emufii.app.ui.screens.settings.SettingsScreen
import eu.emufii.app.ui.screens.library.rememberLibraryScreenState
import eu.emufii.app.ui.screens.library.jingleBrowseDelay
import eu.emufii.app.wfc.WfcManager
import eu.emufii.app.wfc.WfcState
import eu.emufii.app.wg.EmufiiWgManager
import eu.emufii.app.wg.WgState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

private val Transition.Segment<Screen>.returningFromSettings: Boolean
    get() = initialState == Screen.ProfileAndSettings && targetState == Screen.Library

private val Screen.depth: Int
    get() = when (this) {
        Screen.Library -> 0
        is Screen.Preparing, is Screen.InSession -> 2
        else -> 1
    }

/**
 * Only the destinations carry the navigation; a flow under way (join, session, WFC) has the whole screen, and so
 * do the settings, whose own sidebar already lists their pages: beside the rail their rows were cut mid-word.
 */
private val Screen.tab: ShellTab?
    get() = when (this) {
        Screen.Library -> ShellTab.Library
        Screen.Music -> ShellTab.Music
        Screen.Finder -> ShellTab.Sessions
        Screen.ThemeShop -> ShellTab.Settings
        else -> null
    }

private val Screen.skyWash: Float
    get() = when (this) {
        Screen.Library -> 1f
        Screen.ProfileAndSettings -> 0f
        else -> 0.55f
    }

private sealed interface Screen {
    data object Library : Screen
    data object Music : Screen
    data object Finder : Screen
    data object DsHleSession : Screen
    data class Preparing(val label: String, val usesTunnel: Boolean = true) : Screen
    data class Join(val rom: RomRef) : Screen
    data class InSession(val session: Session) : Screen

    data class Wfc(val rom: Rom) : Screen

    data class PspOnline(val rom: Rom) : Screen

    data object ProfileAndSettings : Screen

    data object ThemeShop : Screen
}

private fun Rom.toRef() =
    RomRef(
        uri = uri,
        displayName = displayName,
        console = console,
        titleIdHex = titleIdHex,
        filename = filename,
        productCode = productCode,
        ps2ElfCrc = ps2ElfCrc,
        videoGameKey = preferenceKey,
    )

/**
 * Process scope: a `rememberSaveable` would come back with the activity. Up once, when the process starts: coming
 * back from a game or from Android's settings lands on the page as it was left.
 */
internal object SplashGate {
    var pending by mutableStateOf(true)
    var visible by mutableStateOf(false)
    val firstPrints = eu.emufii.app.ui.screens.library.FirstShelfPrints()
    /** The loading screen that follows the onboarding: its logo is already up, under the last page dissolving. */
    var fromOnboarding = false
}

private const val DEFAULT_PORT = 24872

private const val ONBOARDING_ACCOUNT_VERSION = 2

private const val TUNNEL_TIMEOUT_MS = 45_000L

private const val CODE_ATTEMPTS = 5

private const val PRESENCE_MS = 45_000L

private const val TEAM_BULLETIN_MS = 60_000L

private object DiscordRooms {
    var current: eu.emufii.discord.DiscordRoomRef? = null
    var incoming: eu.emufii.discord.DiscordRoomRef? = null
    var requested: eu.emufii.discord.DiscordRoomRef? = null
    var permissionRoom: eu.emufii.discord.DiscordRoomRef? = null
}


/** Trailing zero components are padding: Windows reports `2126.0.0.0` where Android says `2126.0`. */
internal fun sameEmulatorVersion(a: String, b: String): Boolean {
    fun norm(v: String) = v.trim().removePrefix("v").split('.', '-', ' ').dropLastWhile { it == "0" || it.isEmpty() }
    return norm(a) == norm(b)
}

private data class VersionGate(
    val console: Console,
    val host: String,
    val ours: String,
    val answer: CompletableDeferred<Boolean>
)

private const val TUNNEL_RELEASE_MS = 6_000L

private suspend fun CoordinatorClient.leaveRoom(session: Session, id: String) {
    val attempt = session.tunnelAttempt
    when {
        session.role == Session.Role.HOST -> deleteSession(session.code, session.token)
        session.hostedPspRoute != null -> EmufiiWgManager.hostedPspPresence.leaveRelaySession(session.code, id)
        session.managedAzahar -> leaveAzaharSession(session.code, id)
        session.classicNetplay && attempt != null -> withContext(NonCancellable) {
            EmufiiWgManager.tunnelGuestPresence.leave(attempt, session.code, id)
        }
        else -> leaveSession(session.code, id, session.token)
    }
}

private suspend fun pollHostEndpoint(
    client: CoordinatorClient,
    initial: RemoteSession,
    waitForPort: Boolean,
): RemoteSession {
    var current = initial
    repeat(20) {
        if (current.hostIp != null && (!waitForPort || current.port != null)) return current
        delay(500.milliseconds)
        client.getSession(initial.code).getOrNull()?.let { current = it }
    }
    return current
}

@Composable
fun EmufiiApp(settings: SettingsStore) {
    SkyHost {
        EmufiiAppContent(settings)
        val required by CoordinatorClient.requiredOnlineVersion.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val uriHandler = LocalUriHandler.current
        val updating = eu.emufii.app.update.showAppUpdateDialog()
        val update = required
        if (!updating && update != null && !update.dismissed) {
            var offerCopy by remember(update) { mutableStateOf(false) }
            val close = { CoordinatorClient.dismissOnlineUpdate(update) }
            PadDialog(
                title = stringResource(R.string.online_update_required_title),
                onDismiss = close,
                actions = {
                    GhostButton(stringResource(R.string.common_close), onClick = close)
                    GhostButton(stringResource(if (offerCopy) R.string.online_update_copy_link else R.string.online_update_download), onClick = {
                        if (offerCopy) copyToClipboard(context, "Emufii", update.downloadUrl)
                        else runCatching { uriHandler.openUri(update.downloadUrl) }.onFailure { offerCopy = true }
                    })
                }
            ) {
                PadDialogText(if (offerCopy) stringResource(R.string.credit_link_unavailable, update.downloadUrl)
                    else stringResource(R.string.online_update_required_message))
            }
        }
    }
}

@Composable
private fun EmufiiAppContent(settings: SettingsStore) {
    SilenceSystemSfx()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var publicLaunchInProgress by remember { mutableStateOf(false) }
    val client = remember { CoordinatorClient() }
    val dsManager = remember(context) { eu.emufii.app.ds.DsSessionManager.get(context) }
    val dsSession by dsManager.session.collectAsStateWithLifecycle()
    var dsCreating by remember { mutableStateOf(false) }
    var dsLeaving by remember { mutableStateOf(false) }
    var dsSetup by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    var linkChoice by remember { mutableStateOf<LinkHostChoice?>(null) }
    var inviteOnHost by remember { mutableStateOf<String?>(null) }
    val profileStore = remember { ProfileStore(context) }
    val friendStore = remember { FriendStore.get(context) }
    val settingsStore = settings
    val romsRepo = remember { RomsRepository.get(context) }
    val profile by profileStore.profile.collectAsStateWithLifecycle()

    var onProfilePage by rememberSaveable { mutableStateOf(false) }
    val screenNavigation = remember {
        PhysicalLaunchNavigationState<Screen>(if (onProfilePage) Screen.ProfileAndSettings else Screen.Library)
    }
    var screen by screenNavigation
    // In composition, before the new screen's cursor lands: see `Sfx.settle`.
    var settledFor by remember { mutableStateOf<Screen?>(null) }
    if (settledFor != screen) {
        settledFor = screen
        Sfx.settle()
    }
    DisposableEffect(Unit) { onDispose { SecondScreen.clear() } }

    var artworkUpgrade by retain { mutableStateOf(settingsStore.showArtworkUpgrade) }
    var firstRun by remember { mutableStateOf(!settingsStore.onboardingDone) }
    val onboarding = firstRun || artworkUpgrade

    val splashing = SplashGate.pending && !onboarding
    // Set before onboarding and the account choice return early: the navigator starts veiled.
    SideEffect { eu.emufii.app.ui.nav.Nav.veiled = splashing }


    val ensureVpn = LocalEnsureVpnPermission.current


    var libraryFolder by remember { mutableStateOf(romsRepo.savedFolderLabel()) }
    var librarySecondFolder by remember { mutableStateOf(romsRepo.secondFolderLabel()) }
    var libraryScanning by remember { mutableStateOf(false) }
    var libraryScanFailed by remember { mutableStateOf(false) }
    var libraryCount by remember { mutableStateOf<Int?>(null) }
    var libraryRevision by remember { mutableIntStateOf(0) }
    var artPrefetch by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun rescanLibrary() {
        if (libraryScanning) return
        libraryScanning = true
        scope.launch {
            // Off the main thread: walking a SAF tree over a large ROM has caused ANRs.
            try {
                val (count, failed) = withContext(Dispatchers.IO) {
                    var unreadable = false
                    val roms = romsRepo.scan(force = true) { unreadable = true }
                    roms.size to unreadable
                }
                libraryCount = count
                libraryScanFailed = failed
                libraryRevision++
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                libraryScanFailed = true
            } finally {
                libraryScanning = false
            }
        }
    }

    // Games copied in while Emufii was away show up on return, and every few minutes while it stays open.
    val appVisible by AppForeground.visible.collectAsStateWithLifecycle()
    LaunchedEffect(appVisible) {
        if (!appVisible) return@LaunchedEffect
        while (true) {
            val changed = !libraryScanning && withContext(Dispatchers.IO) { runCatching { romsRepo.changedOnDisk() }.getOrDefault(false) }
            if (changed) rescanLibrary()
            delay(LIBRARY_WATCH_MS.milliseconds)
        }
    }

    fun changeLibraryFolder(uri: Uri) {
        if (!romsRepo.setFolder(uri)) {
            Notices.error(context.getString(R.string.settings_library_scan_failed))
            return
        }
        libraryFolder = romsRepo.savedFolderLabel()
        libraryCount = null
        rescanLibrary()
    }

    fun changeSecondLibraryFolder(uri: Uri) {
        if (uri == romsRepo.savedFolderUri()) return
        if (!romsRepo.setSecondFolder(uri)) {
            Notices.error(context.getString(R.string.settings_library_scan_failed))
            return
        }
        librarySecondFolder = romsRepo.secondFolderLabel()
        libraryCount = null
        rescanLibrary()
    }

    fun removeSecondLibraryFolder() {
        romsRepo.clearSecondFolder()
        librarySecondFolder = null
        libraryCount = null
        rescanLibrary()
    }

    var prepEpoch by remember { mutableIntStateOf(0) }

    var failure by remember { mutableStateOf<String?>(null) }

    fun fail(message: String, back: Screen = Screen.Library) {
        SessionCartridge.failed()
        failure = message
        screen = back
    }

    var flowJob by remember { mutableStateOf<Job?>(null) }

    // Bump before releasing the tunnel so the in-flight attempt is orphaned first.
    fun abandonPreparing(usesTunnel: Boolean = true) {
        prepEpoch++
        flowJob?.cancel()
        flowJob = null
        if (usesTunnel) EmufiiWgManager.stop(context)
        // Under the media on its way the page never changed: giving up leaves the player where they were.
        if (screen is Screen.Preparing) screen = Screen.Library
    }

    fun fail(message: Int, back: Screen = Screen.Library) =
        fail(context.getString(message), back)

    var conflict by remember { mutableStateOf<Pair<TunnelHolder, () -> Unit>?>(null) }

    var versionGate by remember { mutableStateOf<VersionGate?>(null) }
    var legacyAzaharFallback by remember { mutableStateOf<(() -> Unit)?>(null) }
    var azaharHostJob by remember { mutableStateOf<Job?>(null) }
    var azaharGuestJob by remember { mutableStateOf<Job?>(null) }

    fun withTunnelSlot(want: TunnelHolder, proceed: () -> Unit) {
        val session = EmufiiWgManager.state.value
        val wfc = WfcManager.state.value
        if (slotIsFree(session, wfc, want)) proceed()
        else conflict = tunnelHolder(session, wfc) to proceed
    }

    fun releaseTunnelThen(held: TunnelHolder, proceed: () -> Unit) {
        scope.launch {
            val freed = when (held) {
                TunnelHolder.WFC -> {
                    WfcManager.stop(context)
                    withTimeoutOrNull(TUNNEL_RELEASE_MS.milliseconds) {
                        WfcManager.state.first { it !is WfcState.Active }
                    }
                }
                TunnelHolder.SESSION -> {
                    EmufiiWgManager.stop(context)
                    withTimeoutOrNull(TUNNEL_RELEASE_MS.milliseconds) {
                        EmufiiWgManager.state.first { it is WgState.Idle || it is WgState.Error }
                    }
                }

                TunnelHolder.NONE -> Unit
            }
            if (freed == null) fail(R.string.tunnel_conflict_stuck) else proceed()
        }
    }

    suspend fun awaitTunnel(code: String, address: String, attempt: Long?): WgState.Online? =
        withTimeoutOrNull(TUNNEL_TIMEOUT_MS.milliseconds) {
            if (attempt != null) EmufiiWgManager.awaitRoom(attempt, code, address)
            else EmufiiWgManager.state.first { it is WgState.Error || it is WgState.Online } as? WgState.Online
        }

    suspend fun confirmDsSetup(): Boolean {
        if (ConsoleSetup.done(context, Console.DS)) return true
        if (dsSetup != null) return false
        val answer = CompletableDeferred<Boolean>()
        dsSetup = answer
        return try {
            answer.await()
        } finally {
            if (dsSetup === answer) dsSetup = null
        }
    }

    fun startLegacyHostSession(
        rom: Rom, private: Boolean = false, carouselRom: Rom? = null, link: LinkRoom? = null, partner: Rom? = null,
    ) =
        withTunnelSlot(TunnelHolder.SESSION) {
            val started = prepEpoch
            SessionCartridge.begin(carouselRom ?: rom, { abandonPreparing() }, carousel = carouselRom != null)
            scope.launch {
                var created: CreatedSession? = null
                var code = ""
                var lastError: Throwable? = null
                val region = RelayRegions.pick(client)

                @Suppress("unused")
                for (attempt in 1..CODE_ATTEMPTS) {
                    code = SessionCodes.generate()
                    val outcome = client.createSession(
                        code, link?.id ?: rom.sessionId, link?.title(rom.displayName) ?: rom.displayName, profile.name, profile.id,
                        // Explicit: 3DS and Switch both write titleId, and this picks the VPS room.
                        console = rom.console.wireName,
                        private = private,
                        region = region,
                        emulatorVersion = withContext(Dispatchers.IO) {
                            emulatorVersion(context, rom.console)
                        },
                        romHash = if (rom.console == Console.DS) RomFileHash.of(context, rom.uri) else null
                    )
                    created = outcome.getOrNull()
                    if (created != null) break
                    lastError = outcome.exceptionOrNull()
                    val collision =
                        lastError.let { it is CoordinatorError.Http && it.status == 409 }
                    if (!collision) break
                }
                val session = created ?: run {
                    // 503 is also "too many sessions": only a closure the coordinator still lists is announced as one.
                    val closure = if ((lastError as? CoordinatorError.Http)?.status == 503) {
                        TeamBulletin.refresh(context, client, sayClosures = false)
                        TeamBulletin.refusing(region)
                    } else null
                    if (prepEpoch == started) when {
                        closure != null -> fail(closureMessage(
                            context, closure,
                            if (TeamBulletin.refusing(null) != null) R.string.maintenance_sessions else R.string.maintenance_region
                        ))
                        lastError is CoordinatorError.Unreachable -> fail(R.string.flow_coordinator_unreachable)
                        lastError is CoordinatorError.Offline -> fail(R.string.online_flow_off)
                        else -> fail(R.string.flow_create_failed)
                    }
                    return@launch
                }
                // Given up while the coordinator answered: the session it made would wait for a host forever.
                if (prepEpoch != started) {
                    client.deleteSession(code, session.token)
                    return@launch
                }
                if (session.roomBackend == "aemu" && (rom.console != Console.PSP || session.room?.backend != "aemu")) {
                    client.deleteSession(code, session.token)
                    return@launch fail(R.string.flow_create_failed)
                }

                ensureVpn(
                    onGranted = granted@{
                        // Given up while Android asked for the VPN: the attempt is over.
                        if (prepEpoch != started) {
                            scope.launch { client.deleteSession(code, session.token) }
                            return@granted
                        }
                        val epoch = prepEpoch
                        if (!SessionCartridge.active) screen =
                            Screen.Preparing(context.getString(R.string.flow_connecting_tunnel))
                        flowJob = scope.launch {
                            val hostToken = session.token
                            val info = client.claimAddress(
                                code, EmufiiWgManager.publicKey(context), profile.name, profile.id
                            ).getOrNull() ?: run {
                                client.deleteSession(code, hostToken)
                                return@launch fail(R.string.flow_tunnel_failed)
                            }
                            if (prepEpoch != epoch) {
                                client.deleteSession(code, hostToken)
                                return@launch
                            }
                            // PS2 only: its keyboard has no dot key, so it dials a name.
                            val attempt = EmufiiWgManager.startRoom(
                                context, code, info,
                                announceDns = rom.console.backend == Backend.ARMSX2
                            ).takeIf { rom.console.backend == Backend.AZAHAR || rom.console.backend == Backend.DOLPHIN }
                            if (awaitTunnel(code, info.address, attempt) == null) {
                                client.deleteSession(code, hostToken)
                                EmufiiWgManager.stop(context, attempt)
                                return@launch fail(R.string.flow_tunnel_failed)
                            }
                            val publishedPort = try {
                                val port = if (rom.console.backend == Backend.AZAHAR && session.room == null) {
                                    withContext(Dispatchers.IO) { azaharHostPort(info.address) }
                                } else if (link?.mode?.trade == true) {
                                    LinkWire.PORT
                                } else rom.console.backend.defaultNetplayPort
                                client.patchSession(code, info.address, port, hostToken).map { port }
                            } catch (error: java.io.IOException) {
                                Result.failure(error)
                            }
                            if (prepEpoch != epoch) return@launch
                            val netplayPort = publishedPort.getOrElse { publishError ->
                                EmufiiWgManager.stop(context, attempt)
                                client.deleteSession(code, hostToken)
                                val message = when (publishError) {
                                    is CoordinatorError.Offline -> R.string.online_flow_off
                                    is CoordinatorError.Unreachable -> R.string.flow_coordinator_unreachable
                                    else -> R.string.flow_create_failed
                                }
                                if (prepEpoch == epoch) fail(message)
                                return@launch
                            }
                            SessionCartridge.landing()
                            if (prepEpoch != epoch) return@launch
                            screen = Screen.InSession(
                                Session(
                                    code = code,
                                    hostIp = info.address,
                                    port = netplayPort.toString(),
                                    role = Session.Role.HOST,
                                    rom = rom.toRef(),
                                    token = hostToken,
                                    room = session.room,
                                    region = region,
                                    tunnelAttempt = attempt,
                                    linkRoomId = link?.id,
                                    linkPartner = partner?.toRef(),
                                    linkSubnet = (info.block ?: info.subnet).takeIf { link?.mode?.trade == true },
                                )
                            )
                        }.also { job ->
                            // Given up on the way: nobody will host the session the coordinator holds.
                            job.invokeOnCompletion { cause ->
                                if (cause is CancellationException) scope.launch { client.deleteSession(code, session.token) }
                            }
                        }
                    },
                    onDenied = {
                        scope.launch { client.deleteSession(code, session.token) }
                        if (prepEpoch == started) fail(R.string.flow_no_vpn_host)
                    }
                )
            }
        }

    fun startAzaharHostSession(rom: Rom, private: Boolean, carouselRom: Rom?) {
        if (flowJob?.isActive == true || legacyAzaharFallback != null || screen is Screen.InSession) return
        val started = prepEpoch
        fun offerLegacy() {
            SessionCartridge.failed()
            screen = Screen.Library
            legacyAzaharFallback = { startLegacyHostSession(rom, private, carouselRom) }
        }
        val titleId = rom.titleIdHex?.takeIf { it.matches(Regex("[0-9a-fA-F]{16}")) }
        if (titleId == null) {
            offerLegacy()
            return
        }

        SessionCartridge.begin(carouselRom ?: rom, { abandonPreparing(usesTunnel = false) }, carousel = carouselRom != null)
        if (!SessionCartridge.active) screen = Screen.Preparing(context.getString(R.string.flow_azahar_relay_connecting), usesTunnel = false)
        val job = scope.launch {
            var created: CreatedSession? = null
            var entered = false
            try {
                val preferred = RelayRegions.pick(client)
                var region = preferred
                var code = ""
                var error: Throwable? = null
                val version = withContext(Dispatchers.IO) { emulatorVersion(context, Console.THREE_DS) }
                for (attempt in 1..CODE_ATTEMPTS) {
                    ensureActive()
                    code = SessionCodes.generate()
                    withContext(NonCancellable) {
                        val result = client.createSession(code, titleId, rom.displayName, profile.name, profile.id,
                            console = Console.THREE_DS.wireName, private = private, region = region,
                            emulatorVersion = version, managedAzahar = true)
                        created = result.getOrNull()
                        error = result.exceptionOrNull()
                    }
                    if (created != null) break
                    if (error.isAzaharRelayUnavailable && region != null) region = null
                    else if (!error.isRoomCodeCollision) break
                }
                ensureActive()
                if (prepEpoch != started) return@launch
                val owned = created
                if (owned == null) {
                    when {
                        error.isAzaharRelayUnavailable -> offerLegacy()
                        error is CoordinatorError.Maintenance -> fail(R.string.maintenance_sessions)
                        error is CoordinatorError.Unreachable -> fail(R.string.flow_coordinator_unreachable)
                        error is CoordinatorError.Offline -> fail(R.string.online_flow_off)
                        else -> fail(R.string.flow_create_failed)
                    }
                    return@launch
                }
                val endpoint = owned.azaharEndpoint(code)
                if (endpoint == null) {
                    if (owned.roomBackend == null && owned.code == code && owned.token.isNotBlank()) {
                        val deleted = withContext(NonCancellable) { client.deleteSession(code, owned.token) }
                        if (deleted.isSuccess || deleted.exceptionOrNull() is CoordinatorError.NotFound) {
                            created = null
                            ensureActive()
                            if (prepEpoch == started) offerLegacy()
                            return@launch
                        }
                    }
                    return@launch fail(R.string.flow_create_failed)
                }
                val presence = client.heartbeat(code, profile.id, profile.name)
                if (presence.getOrNull()?.memberHandle.isNullOrBlank() ||
                    client.publishLobby(code, owned.token, ready = true, launched = false).isFailure) {
                    return@launch fail(R.string.flow_create_failed)
                }
                SessionCartridge.landing()
                if (prepEpoch != started) return@launch
                screen = Screen.InSession(Session(code, endpoint.host, endpoint.port.toString(), Session.Role.HOST,
                    rom.toRef(), owned.token, endpoint, region, usesTunnel = false, roomBackend = owned.roomBackend,
                    hostLaunched = false))
                entered = true
            } finally {
                val owned = created
                if (!entered && owned != null && owned.token.isNotBlank()) {
                    withContext(NonCancellable) { client.deleteSession(owned.code, owned.token) }
                }
            }
        }
        azaharHostJob = job
        flowJob = job
    }

    // The library file a join takes, the same choice for every way into a room; [read] reads the copies not read yet.
    suspend fun joinCopy(asked: RomRef?, remote: eu.emufii.app.network.RemoteSession, read: Boolean): RomRef? {
        val expected = LinkRoom.guestId(remote.romTitleId, remote.console, CompatCheck.warmed())
        val host = eu.emufii.app.library.HostCopy(expected, remote.romTitle,
            sha256 = remote.ds?.takeIf { it.guestBoot != "download-play" }?.romSha256,
            crc32 = remote.romHash?.takeIf { remote.ds == null }, console = remote.console,
            partner = eu.emufii.app.ds.DsJoinPolicy.partner(remote.ds))
        val library = romsRepo.cachedOrScan()
        val choice = if (read) eu.emufii.app.library.JoinCopy.resolve(context, library, asked?.uri, host)
            else eu.emufii.app.library.JoinCopy.known(library, asked?.uri, host)
        return choice.rom?.toRef() ?: asked
    }

    fun startLegacyJoinFlow(rom: RomRef?, code: String, remote: eu.emufii.app.network.RemoteSession) {
        if (remote.hostedAzahar && azaharGuestJob?.isCompleted == false) return
        if (remote.console?.twoPlayerRoom == true && remote.members.size >= RetroSeats.maxPlayers(remote.console)) {
            return fail(R.string.flow_session_full, screen)
        }
        val link = LinkRoom.read(remote.romTitleId, remote.console, CompatCheck.warmed())
        val expected = link?.guest?.id ?: LinkRoom.guestId(remote.romTitleId, remote.console, CompatCheck.warmed())
        if (remote.console?.usesGameLink == true || rom?.console?.usesGameLink == true) {
            if (rom == null || rom.console != remote.console || expected == null ||
                !expected.equals(rom.productCode, ignoreCase = true)) {
                return fail(R.string.finder_copy_needed, screen)
            }
        }
        // Gates joining as well as hosting, and is said before the VPN prompt.
        if (rom?.console == Console.PS2 && !Ps2NetworkProfile.isReady(context)) {
            return fail(R.string.launch_ps2_profile_missing, screen)
        }
        val usesTunnel = !remote.hostedAzahar
        val prepare: () -> Unit = {
            val started = prepEpoch
            rom?.let { SessionCartridge.begin(it.toRom(), { abandonPreparing(usesTunnel) }) }
            if (!SessionCartridge.active) screen = Screen.Preparing(context.getString(R.string.flow_finding_session), usesTunnel)
            val job = scope.launch {
                // Can switch below to another copy of the same game in the library.
                @Suppress("NAME_SHADOWING") var rom = rom
                val back = if (rom != null) Screen.Join(rom) else Screen.Finder
                val report = { reason: String -> scope.launch { client.reportJoinFailure(reason, rom?.console?.name?.lowercase(), code) } }
                if (runCatching { eu.emufii.app.ds.DsJoinPolicy.requireLegacy(remote) }.isFailure) {
                    return@launch fail(R.string.ds_hle_incompatible, back)
                }

                // Two regional dumps share a title id, so only different titles are caught.
                if ((remote.console != null && rom != null && rom.console != remote.console) ||
                    (remote.hostedAzahar && rom != null && rom.console != Console.THREE_DS) ||
                    (remote.hostedAemu && rom != null && rom.console != Console.PSP) ||
                    (rom?.titleIdHex != null && expected != null &&
                        !eu.emufii.app.library.JoinCopy.matchesId(rom.console, rom.titleIdHex, rom.productCode, rom.filename, expected))
                ) {
                    return@launch fail(
                        context.getString(
                            R.string.flow_wrong_game,
                            remote.romTitle ?: context.getString(R.string.flow_wrong_game_unnamed)
                        ),
                        back
                    )
                }

                if (rom != null && eu.emufii.app.library.JoinCopy.differentNetplayCopy(rom.console, rom.productCode, expected)) {
                    return@launch fail(R.string.finder_copy_needed, back)
                }

                // The Edition refuses a guest whose ROM differs by one byte, and the game then runs alone.
                if (rom?.console == Console.DS && remote.romHash != null) {
                    // A player who received the host's file often keeps their own copy too: the copies the library
                    // had not read yet are read now, with the cartridge already on screen.
                    val shown = rom
                    rom = withContext(Dispatchers.IO) { joinCopy(shown, remote, read = true) }
                    val ours = rom?.let { RomFileHash.of(context, it.uri) }
                    if (ours != null && ours != remote.romHash) {
                        report("rom_hash")
                        return@launch fail(R.string.flow_ds_rom_differs, back)
                    }
                }

                val dolphin = rom?.console == Console.GAMECUBE || rom?.console == Console.WII
                if (remote.hostedAemu && !remote.readyToJoin) return@launch fail(R.string.flow_host_not_ready, back)

                val mine = rom?.let { withContext(Dispatchers.IO) { emulatorVersion(context, it.console) } }
                val theirs = remote.emulatorVersion
                if (mine != null && theirs != null && !sameEmulatorVersion(mine, theirs)) {
                    val answer = CompletableDeferred<Boolean>()
                    versionGate = VersionGate(rom!!.console, theirs, mine, answer)
                    val goOn = answer.await()
                    versionGate = null
                    if (!goOn) {
                        SessionCartridge.cancelled()
                        screen = back
                        return@launch
                    }
                }

                if (remote.hostedAzahar) {
                    val latest = client.getSession(code).getOrElse { err ->
                        if (prepEpoch == started) fail(if (err is CoordinatorError.NotFound) R.string.flow_session_not_found
                            else R.string.flow_coordinator_unreachable, back)
                        return@launch
                    }
                    if (prepEpoch != started) return@launch
                    val room = latest.room?.takeIf {
                        latest.code == code && latest.hostedAzahar && latest.readyToJoin && it.isAzaharEndpoint(code)
                    } ?: return@launch fail(R.string.flow_host_not_ready, back)
                    if (latest.romTitleId != remote.romTitleId) return@launch fail(R.string.flow_host_not_ready, back)
                    var joined = false
                    var entered = false
                    try {
                        val beat = withContext(NonCancellable) {
                            client.joinAzaharSession(code, profile.id, profile.name).also { joined = it.isSuccess }
                        }
                        if (beat.isFailure) {
                            if (prepEpoch == started) {
                                val why = when (val err = beat.exceptionOrNull()) {
                                    is CoordinatorError.NotFound -> R.string.flow_session_not_found
                                    is CoordinatorError.Http if err.status == 503 -> R.string.flow_session_full
                                    else -> R.string.flow_coordinator_unreachable
                                }
                                fail(why, back)
                            }
                            return@launch
                        }
                        if (prepEpoch != started) return@launch
                        SessionCartridge.landing()
                        if (prepEpoch != started) return@launch
                        screen = Screen.InSession(Session(code, room.host, room.port.toString(), Session.Role.GUEST,
                            rom, room = room, region = latest.region, usesTunnel = false, hostTitle = latest.romTitle,
                            roomBackend = latest.roomBackend, hostLaunched = latest.hostLaunched))
                        entered = true
                    } finally {
                        if (joined && !entered) withContext(NonCancellable) { client.leaveAzaharSession(code, profile.id) }
                    }
                    return@launch
                }
                val tunnelGuest = usesClassicNetplay(rom?.console?.backend, remote.room, remote.roomBackend)
                ensureVpn(
                    onGranted = granted@{
                        if (prepEpoch != started) {
                            if (!remote.hostedAemu && !tunnelGuest) scope.launch { client.leaveSession(code, profile.id, token = null) }
                            return@granted
                        }
                        val epoch = prepEpoch
                        if (!SessionCartridge.active) screen =
                            Screen.Preparing(context.getString(R.string.flow_connecting_tunnel))
                        flowJob = scope.launch {
                            // 503 is full, 429 is asking too fast.
                            val info = client.claimAddress(
                                code, EmufiiWgManager.publicKey(context), profile.name, profile.id
                            ).getOrElse { err ->
                                val why = when (err) {
                                    is CoordinatorError.Http if err.status == 503 ->
                                        R.string.flow_session_full

                                    is CoordinatorError.Http if err.status == 429 ->
                                        R.string.flow_too_many_requests

                                    else -> R.string.flow_tunnel_failed
                                }
                                report("claim_failed")
                                return@launch fail(why)
                            }
                            if (prepEpoch != epoch) {
                                if (!remote.hostedAemu && !tunnelGuest) client.leaveSession(code, profile.id, token = null)
                                return@launch
                            }
                            val hostedPspRoute = if (remote.hostedAemu) {
                                HostedPspRoute.bind(remote, info) ?: return@launch fail(R.string.session_psp_rejoin)
                            } else null
                            val azahar = rom?.console == Console.THREE_DS
                            val attempt = EmufiiWgManager.startRoom(
                                context, code, info,
                                announceDns = rom?.console?.backend == Backend.ARMSX2,
                                hostedPsp = remote.hostedAemu,
                                tunnelGuest = tunnelGuest,
                            ).takeIf { azahar || dolphin }
                            val tunnel = awaitTunnel(code, info.address, attempt)
                            if (tunnel == null) {
                                EmufiiWgManager.stop(context, attempt)
                                report("tunnel_failed")
                                return@launch fail(R.string.flow_tunnel_failed)
                            }
                            if (hostedPspRoute != null) {
                                val latest = client.getSession(code)
                                if (prepEpoch != epoch) return@launch
                                val snapshot = latest.getOrElse {
                                    EmufiiWgManager.stop(context)
                                    return@launch fail(if (it is CoordinatorError.NotFound) R.string.flow_host_closed
                                        else R.string.flow_coordinator_unreachable)
                                }
                                val readiness = hostedPspRoute.status(snapshot, EmufiiWgManager.state.value, present = true)
                                if (readiness != HostedPspStatus.Ready && readiness != HostedPspStatus.WaitingForHost) {
                                    EmufiiWgManager.stop(context)
                                    return@launch fail(if (readiness == HostedPspStatus.RelayUnavailable) R.string.session_psp_relay_unavailable
                                        else R.string.session_psp_rejoin)
                                }
                                val presence = EmufiiWgManager.hostedPspPresence
                                var entered = false
                                try {
                                    val beat = withContext(NonCancellable) {
                                        presence.joinRelaySession(code, profile.id, profile.name)
                                    }
                                    if (prepEpoch != epoch) return@launch
                                    if (beat.getOrNull()?.memberHandle == null) {
                                        return@launch fail(if (beat.exceptionOrNull() is CoordinatorError.NotFound) R.string.flow_host_closed
                                            else R.string.session_psp_presence_unavailable)
                                    }
                                    SessionCartridge.landing()
                                    if (prepEpoch != epoch) return@launch
                                    screen = Screen.InSession(Session(
                                        code = code, hostIp = hostedPspRoute.room.host, port = hostedPspRoute.room.port.toString(),
                                        role = Session.Role.GUEST, rom = rom, room = hostedPspRoute.room,
                                        region = snapshot.region, hostTitle = snapshot.romTitle,
                                        roomBackend = snapshot.roomBackend, hostLaunched = snapshot.hostLaunched,
                                        hostedPspRoute = hostedPspRoute,
                                    ))
                                    entered = true
                                } finally {
                                    if (!entered) {
                                        if (prepEpoch == epoch) EmufiiWgManager.stop(context)
                                        withContext(NonCancellable) { presence.leaveRelaySession(code, profile.id) }
                                    }
                                }
                                return@launch
                            }
                            val endpoint = pollHostEndpoint(
                                client, remote, waitForPort = azahar || dolphin || rom == null
                            )
                            if (prepEpoch != epoch) return@launch
                            val hostIp = endpoint.hostIp
                            if (hostIp == null || (azahar && endpoint.port == null)) {
                                EmufiiWgManager.stop(context, attempt)
                                report("host_not_ready")
                                return@launch fail(R.string.flow_host_not_ready)
                            }
                            var entered = false
                            try {
                                val memberToken = if (tunnelGuest) {
                                    EmufiiWgManager.tunnelGuestPresence.join(requireNotNull(attempt), code, profile.id, profile.name)
                                    ensureActive()
                                    null
                                } else client.heartbeat(code, profile.id, profile.name).getOrNull()?.memberToken
                                if (prepEpoch != epoch) return@launch
                                SessionCartridge.landing()
                                if (prepEpoch != epoch) return@launch
                                if (tunnelGuest && EmufiiWgManager.onlineAttempt != attempt) {
                                    return@launch fail(R.string.flow_tunnel_failed)
                                }
                                screen = Screen.InSession(
                                    Session(
                                        code = code,
                                        hostIp = hostIp,
                                        port = (
                                                endpoint.port
                                                    ?: rom?.console?.backend?.defaultNetplayPort
                                                    ?: DEFAULT_PORT
                                                ).toString(),
                                        role = Session.Role.GUEST,
                                        rom = rom,
                                        token = memberToken,
                                        room = remote.room,
                                        roomBackend = remote.roomBackend,
                                        region = remote.region,
                                        hostTitle = remote.romTitle,
                                        hostLaunched = endpoint.hostLaunched.takeIf { azahar || dolphin },
                                        tunnelAttempt = attempt,
                                        linkRoomId = link?.id,
                                        linkSubnet = (info.block ?: info.subnet).takeIf { link?.mode?.trade == true },
                                    )
                                )
                                entered = true
                            } finally {
                                if (tunnelGuest && !entered && attempt != null) withContext(NonCancellable) {
                                    EmufiiWgManager.tunnelGuestPresence.leave(attempt, code, profile.id)
                                    EmufiiWgManager.stop(context, attempt)
                                }
                            }
                        }.also { job ->
                            job.invokeOnCompletion { cause ->
                                if (cause is CancellationException && !remote.hostedAemu && !tunnelGuest)
                                    scope.launch { client.leaveSession(code, profile.id, token = null) }
                            }
                        }
                    },
                    onDenied = {
                        if (!remote.hostedAemu && !tunnelGuest) scope.launch { client.leaveSession(code, profile.id, token = null) }
                        if (prepEpoch == started) {
                            report("vpn_denied")
                            fail(R.string.flow_no_vpn_guest)
                        }
                    }
                )
            }
            flowJob = job
            if (remote.hostedAzahar) azaharGuestJob = job
        }
        if (usesTunnel) withTunnelSlot(TunnelHolder.SESSION, prepare) else prepare()
    }

    // The game's first version with an HLE profile, the chosen one first: the room runs on it whatever Play launches.
    suspend fun hleDump(rom:Rom):Rom {
        if(rom.versions.isEmpty()||eu.emufii.app.ds.DsCatalog.gameProfiles(context,rom.productCode).isEmpty())return rom
        for(dump in listOf(rom)+rom.versions.filter { it.uri!=rom.uri }) {
            val identity=eu.emufii.app.ds.DsCatalog.hinted(context,dump)?:try { eu.emufii.app.ds.DsCatalog.assess(context,dump.uri) }
                catch(e:CancellationException){throw e} catch(_:Exception){null}
            if(identity?.profile?.availableForLaunch==true)return dump.copy(displayName=rom.displayName, groupPreferenceKey=rom.preferenceKey)
        }
        return rom
    }

    fun startHostSession(asked: Rom, private: Boolean = false, carousel: Boolean = false, nsmbBeta: Boolean = false) {
        if (dsCreating || azaharHostJob?.isCompleted == false || legacyAzaharFallback != null || linkChoice != null) return
        if (asked.console.usesGameLink && !CompatCheck.warmed().isMultiplayerCartridge(asked.console, asked.productCode)) {
            return fail(context.getString(R.string.retro_link_unknown))
        }
        if (asked.console == Console.DS && !ConsoleSetup.done(context, Console.DS)) {
            val invite = inviteOnHost
            scope.launch {
                if (confirmDsSetup()) startHostSession(asked, private, carousel, nsmbBeta)
                else if (inviteOnHost == invite) inviteOnHost = null
            }
            return
        }
        // Any version may be the edition's cartridge; a hack never is.
        val editionRom=asked.dumps.firstOrNull { !it.ownName&&eu.emufii.app.ds.DsEdition.playable(it)!=null }?.copy(displayName=asked.displayName)
        val rom=if(nsmbBeta)editionRom?:asked else asked
        if(nsmbBeta) {
            if(editionRom==null||eu.emufii.app.ds.DsEdition.playable(editionRom)!=eu.emufii.app.ds.DsEdition.MARIO_BROS)
                return fail(context.getString(R.string.ds_hle_incompatible))
        } else {
            // Each edition has its own native lobby.
            val native=editionRom?.let { eu.emufii.app.ds.DsEdition.playable(it) }?.native
            if(native!=null&&editionRom!=null) {
                scope.launch {
                    if (!carousel || (SessionCartridge.playFromCarousel(asked) && screen == Screen.Library)) {
                        eu.emufii.app.nativeds.edition.NativeEditionActivity.start(context, native, editionRom.uri, asked.preferenceKey)
                    }
                }
                return
            }
        }
        TeamBulletin.refusing(null)?.let { return fail(closureMessage(context, it, R.string.maintenance_sessions)) }
        if (rom.console.usesGameLink && CompatCheck.warmed().linkGame(rom.console, rom.productCode) != null) {
            linkChoice = LinkHostChoice(rom, private, asked.takeIf { carousel })
            return
        }
        if (rom.console == Console.THREE_DS) {
            startAzaharHostSession(rom, private, asked.takeIf { carousel })
            return
        }
        val hleOnly = eu.emufii.app.ds.DsEdition.hleOnly(rom)
        if(rom.console!=Console.DS||!eu.emufii.app.ds.DsCatalog.enabled) {
            if (hleOnly) return fail(context.getString(R.string.ds_hle_incompatible))
            startLegacyHostSession(rom, private, asked.takeIf { carousel }); return
        }
        dsCreating = true
        val invite = inviteOnHost
        scope.launch {
            var hosting = false
            try {
                val host = if (nsmbBeta) rom else withContext(Dispatchers.IO) { hleDump(rom) }
                val identity = DsCatalog.assess(context, host.uri)
                if (hleOnly && identity.profiles.none { it.availableForLaunch })
                    return@launch fail(R.string.ds_hle_stock_cartridge_required)
                if (nsmbBeta && !DsCatalog.offersNsmbBeta(identity))
                    return@launch fail(R.string.ds_hle_incompatible)
                when (val selected = identity.defaultHostChoice(hleOnly)) {
                    null -> return@launch fail(R.string.ds_hle_incompatible)
                    DsHostChoice.Emulator -> {
                        startLegacyHostSession(host, private, asked.takeIf { carousel })
                        hosting = true
                    }
                    is DsHostChoice.Room -> {
                        if (carousel && (!SessionCartridge.playFromCarousel(asked) || screen != Screen.Library)) return@launch
                        dsManager.create(host, identity, selected.players, private, profile, selected.guestBoot)
                            .onSuccess { hosting = true; screen = Screen.DsHleSession }
                            .onFailure { error ->
                                if (error is CancellationException) throw error
                                fail(when {
                                    error is CoordinatorError.DeviceInactive -> context.getString(R.string.device_inactive_action)
                                    (error as? CoordinatorError.Http)?.detail?.startsWith("ds_") == true -> context.getString(R.string.ds_hle_refused)
                                    else -> error.message ?: context.getString(R.string.ds_hle_unavailable)
                                })
                            }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                fail(R.string.ds_hle_rom_error)
            } finally {
                dsCreating = false
                if (!hosting && inviteOnHost == invite) inviteOnHost = null
            }
        }
    }

    fun startJoinFlow(rom:RomRef?,code:String) {
        val hleOnly = rom?.let { eu.emufii.app.ds.DsEdition.hleOnly(it.console, it.productCode) } == true
        scope.launch {
            try {
                eu.emufii.app.ds.DsJoinPolicy.dispatch(
                    fetch = {
                        client.getSession(code, userInitiated = true).mapCatching { remote ->
                            require(!hleOnly || remote.ds?.mode == eu.emufii.app.ds.DsTier.GOLD) {
                                context.getString(R.string.ds_hle_incompatible)
                            }
                            remote
                        }
                    },
                    // What the library already read picks the cartridge shown; a DS netplay room reads the rest later.
                    legacy = legacy@{ remote ->
                        val cartridge = withContext(Dispatchers.IO) { joinCopy(rom, remote, read = false) }
                        if ((cartridge?.console == Console.DS || remote.romHash != null) && !confirmDsSetup()) return@legacy
                        startLegacyJoinFlow(cartridge, code, remote)
                    },
                    hle = hle@{ remote ->
                        require(eu.emufii.app.ds.DsCatalog.enabled) { context.getString(R.string.ds_hle_incompatible) }
                        val downloadPlay = remote.ds?.let {
                            it.mode == eu.emufii.app.ds.DsTier.GOLD && it.guestBoot == "download-play"
                        } == true
                        val cartridge = if (downloadPlay) null else withContext(Dispatchers.IO) { joinCopy(rom, remote, read = true) }
                        if (!confirmDsSetup()) return@hle
                        dsManager.join(remote, cartridge, profile).getOrThrow()
                        screen = Screen.DsHleSession
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = when (e) {
                    is CoordinatorError.NotFound -> context.getString(R.string.flow_session_not_found)
                    is CoordinatorError.Offline -> context.getString(R.string.online_flow_off)
                    is CoordinatorError.Unreachable -> context.getString(R.string.flow_coordinator_unreachable)
                    else -> e.message ?: context.getString(R.string.ds_hle_incompatible)
                }
                fail(message)
            }
        }
    }

    // The file is chosen once the session is read, by the host's game id, then its title (JoinCopy).
    fun joinKnownSession(code: String) {
        if (dsSession?.code == code) { screen = Screen.DsHleSession; return }
        startJoinFlow(null, code)
    }

    LaunchedEffect(dsSession?.code) {
        if (dsSession != null) screen = Screen.DsHleSession
        else if (screen == Screen.DsHleSession) screen = Screen.Library
    }
    val inSession = screen is Screen.InSession || dsSession!=null
    val discordPending by eu.emufii.discord.DiscordSocial.pendingJoin.collectAsStateWithLifecycle()
    val deviceLease by eu.emufii.app.profile.DeviceSession.state.collectAsStateWithLifecycle()
    val emufiiOnline by eu.emufii.app.settings.EmufiiOnline.enabled.collectAsStateWithLifecycle()
    LaunchedEffect(emufiiOnline) { if (!emufiiOnline) FriendsPopup.close() }
    val discordStatus by eu.emufii.discord.DiscordSocial.status.collectAsStateWithLifecycle()
    val legacySession = (screen as? Screen.InSession)?.session
    val partyState by eu.emufii.app.party.PartyController.state.collectAsStateWithLifecycle()
    // The party's call starts on entering it: without the microphone it stays silent with nothing said, so it is asked
    // then, once per party, and only with Discord linked to carry the call.
    val partyMicrophone = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) eu.emufii.app.party.PartyController.refreshVoice(context) }
    val partyCode = partyState.party?.code
    LaunchedEffect(partyCode, discordStatus == eu.emufii.discord.DiscordStatus.READY) {
        if (partyCode == null || discordStatus != eu.emufii.discord.DiscordStatus.READY) return@LaunchedEffect
        if (eu.emufii.app.party.PartyController.voiceMode.value != eu.emufii.app.party.VoiceMode.EMUFII) return@LaunchedEffect
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        partyMicrophone.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    val inParty = partyState.party != null
    val requestedPartyGame by eu.emufii.app.party.PartyController.requestedGame.collectAsStateWithLifecycle()
    LaunchedEffect(requestedPartyGame, deviceLease.active) {
        val code = requestedPartyGame ?: return@LaunchedEffect
        if (!deviceLease.active) return@LaunchedEffect
        eu.emufii.app.party.PartyController.consumeGame(code)
        partyState.party?.games?.firstOrNull { it.sessionCode == code && partyState.memberId in it.players }?.let {
            joinKnownSession(it.sessionCode)
        }
    }
    LaunchedEffect(legacySession) { eu.emufii.app.party.PartyController.session(legacySession) }
    val desiredPartyGame = partyState.party?.games?.firstOrNull { partyState.memberId in it.players }
    var managedPartySession by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(desiredPartyGame?.id, legacySession, dsSession?.code, screen) {
        val game = desiredPartyGame
        if (game == null) {
            if (managedPartySession != null && dsSession?.code == managedPartySession) {
                dsManager.leave().onSuccess { screen = Screen.Library }.onFailure { eu.emufii.app.party.PartyController.report(it.message ?: "Action impossible") }
            }
            if (managedPartySession != null && legacySession?.code == managedPartySession) {
                val old = legacySession ?: return@LaunchedEffect
                old.console?.takeIf { eu.emufii.app.party.PartyController.runningSessionCode == old.code }?.let {
                    if (!eu.emufii.app.party.PartyGameStopper.stop(context, it))
                        eu.emufii.app.party.PartyController.report("Fermez le jeu dans l’émulateur avant de changer de partie.")
                }
                scope.launch {
                    client.leaveRoom(old, profile.id)
                    if (old.usesTunnel) EmufiiWgManager.stop(context, old.tunnelAttempt)
                }
                screen = Screen.Library
            }
            managedPartySession = null
        } else if (dsSession?.code == game.sessionCode) {
            managedPartySession = game.sessionCode
        } else if (dsSession != null) {
            eu.emufii.app.party.PartyController.report("Quittez la partie DS actuelle avant d’en rejoindre une autre.")
        } else if (legacySession?.code == game.sessionCode) {
            managedPartySession = game.sessionCode
        } else if (screen !is Screen.Preparing) {
            if (legacySession != null) {
                val old = legacySession
                old.console?.takeIf { eu.emufii.app.party.PartyController.runningSessionCode == old.code }?.let {
                    if (!eu.emufii.app.party.PartyGameStopper.stop(context, it)) {
                        eu.emufii.app.party.PartyController.report("Fermez le jeu dans l’émulateur avant de changer de partie.")
                        return@LaunchedEffect
                    }
                }
                client.leaveRoom(old, profile.id)
                if (old.usesTunnel) EmufiiWgManager.stop(context, old.tunnelAttempt)
            }
            managedPartySession = game.sessionCode
            joinKnownSession(game.sessionCode)
        }
    }
    val activeCode = legacySession?.code
    val activeHost = legacySession?.role == Session.Role.HOST
    val activeTitle = legacySession?.gameTitle ?: "Emufii"
    val maxPlayers = when (legacySession?.backend) {
        Backend.EMUFII -> RetroSeats.maxPlayers(legacySession.console)
        Backend.MELONDS, Backend.DOLPHIN -> 4
        else -> 8
    }
    var discordPlayers by remember(activeCode) { mutableIntStateOf(1) }
    LaunchedEffect(discordPending, screen, inSession, onboarding, splashing, deviceLease.active) {
        if (!deviceLease.active) return@LaunchedEffect
        val partyInvite = discordPending?.takeIf { it.game == "party" && it.voiceKey != null }
        if (partyInvite != null && !onboarding && !splashing) {
            eu.emufii.discord.DiscordSocial.consumeJoin()
            eu.emufii.app.party.PartyController.join(context, partyInvite.code, partyInvite.voiceKey!!)
            return@LaunchedEffect
        }
        if (discordPending == null || inSession || screen is Screen.Preparing || onboarding || splashing) return@LaunchedEffect
        val incoming = eu.emufii.discord.DiscordSocial.consumeJoin() ?: return@LaunchedEffect
        scope.launch {
            DiscordRooms.incoming = incoming
            val epoch = prepEpoch
            screen = Screen.Preparing(context.getString(R.string.flow_finding_session))
            client.getSession(incoming.code, userInitiated = true).getOrElse {
                if (epoch != prepEpoch) return@launch
                DiscordRooms.incoming = null
                fail(R.string.flow_session_not_found)
                return@launch
            }
            if (epoch != prepEpoch) { DiscordRooms.incoming = null; return@launch }
            startJoinFlow(null, incoming.code)
        }
    }
    LaunchedEffect(activeCode, activeHost, screen, inParty) {
        if (inParty) { DiscordRooms.requested = null; return@LaunchedEffect }
        if (activeCode == null) {
            if (DiscordRooms.current != null) {
                DiscordRooms.current = null
                DiscordRooms.requested = null
                eu.emufii.discord.DiscordSocial.leaveRoom()
            }
            if (screen !is Screen.Preparing) DiscordRooms.incoming = null
        } else if (DiscordRooms.current?.code != activeCode) {
            val ref = eu.emufii.discord.DiscordRoomRef("emufii", activeCode)
            DiscordRooms.current = ref
            DiscordRooms.requested = null
            DiscordRooms.incoming = null
        }
    }
    val onlineStatus by remember { eu.emufii.app.profile.StatusChoice.status(context) }.collectAsStateWithLifecycle()
    LaunchedEffect(activeCode, activeTitle, maxPlayers, discordPlayers, inParty, onlineStatus, deviceLease.active) {
        if (!deviceLease.active) {
            eu.emufii.discord.DiscordSocial.setPresence(null)
            return@LaunchedEffect
        }
        if (inParty) return@LaunchedEffect
        val room = DiscordRooms.current
        // Invisible leaves Discord's own status alone, it is the player's whole account: only the menu activity goes.
        eu.emufii.discord.DiscordSocial.setPresence(if (room == null && onlineStatus == eu.emufii.app.profile.OnlineStatus.INVISIBLE) null
        else if (room == null)
            eu.emufii.discord.DiscordPresence(context.getString(R.string.discord_menu))
        else eu.emufii.discord.DiscordPresence(activeTitle, room = room,
            players = discordPlayers, maxPlayers = maxPlayers))
    }
    LaunchedEffect(profile.bannerFile?.path, profile.bannerFile?.lastModified(), emufiiOnline) {
        if (!emufiiOnline) return@LaunchedEffect
        eu.emufii.app.profile.ProfileSync.get(context).syncOwnBanner(client, profile)
    }
    LaunchedEffect(profile.id, profile.name, inSession, onlineStatus, deviceLease.active) {
        if (!deviceLease.active) return@LaunchedEffect
        if (inSession) {
            // The member heartbeat carries presence in a session, but not the status: one changed there is sent here.
            client.announcePresence(profile.id, profile.name, inSession = true, status = onlineStatus)
            return@LaunchedEffect
        }
        while (true) {
            client.announcePresence(profile.id, profile.name, inSession = false, status = onlineStatus)
            // On the heartbeat so a failed upload retries; a picture unchanged costs a stat.
            eu.emufii.app.profile.ProfileSync.get(context).refresh(client, profile)
            eu.emufii.app.profile.AvatarSync.get(context).syncOwn(client, profile)
            eu.emufii.app.profile.ProfileSync.get(context).syncOwnBanner(client, profile)
            delay(PRESENCE_MS.milliseconds)
        }
    }

    var lastLaunched by remember { mutableStateOf<Pair<String, String?>?>(null) }
    fun launched(rom: Rom) { lastLaunched = rom.displayName to rom.compatKeys().firstOrNull() }
    LaunchedEffect(screen) {
        when (val s = screen) {
            is Screen.InSession -> s.session.rom?.let { ref ->
                lastLaunched = ref.displayName to
                    compatKeys(ref.console, ref.productCode, ref.titleIdHex).firstOrNull()
                if (eu.emufii.app.library.GameOverrides.tracksPlaytime(eu.emufii.app.library.GameOverrides.keyOf(ref))) {
                    eu.emufii.app.library.PlayLog.arm(eu.emufii.app.library.PlayLog.keyOf(ref), sticky = true, name = ref.displayName, console = ref.console)
                }
            }
            is Screen.Wfc -> {
                launched(s.rom)
                eu.emufii.app.library.NewGames.seen(s.rom)
                if (eu.emufii.app.library.GameOverrides.tracksPlaytime(s.rom)) {
                    eu.emufii.app.library.PlayLog.arm(eu.emufii.app.library.PlayLog.keyOf(s.rom), sticky = true, name = s.rom.displayName, console = s.rom.console)
                }
            }
            is Screen.PspOnline -> {
                launched(s.rom)
                eu.emufii.app.library.NewGames.seen(s.rom)
                if (eu.emufii.app.library.GameOverrides.tracksPlaytime(s.rom)) {
                    eu.emufii.app.library.PlayLog.arm(eu.emufii.app.library.PlayLog.keyOf(s.rom), sticky = true, name = s.rom.displayName, console = s.rom.console)
                }
            }
            else -> {
                eu.emufii.app.library.PlayLog.release()
            }
        }
    }
    val shareLastGame by settingsStore.shareLastGame.collectAsStateWithLifecycle()
    LaunchedEffect(lastLaunched, shareLastGame, profile.id, emufiiOnline) {
        if (!emufiiOnline) return@LaunchedEffect
        val game = lastLaunched
        when {
            !shareLastGame -> client.announceLastGame(profile.id, null, null)
            game != null -> client.announceLastGame(profile.id, game.first, game.second)
        }
    }

    val friends by friendStore.friends.collectAsStateWithLifecycle()
    val watcher = remember { FriendWatcher(context, client) }
    val friendStatuses by watcher.statuses.collectAsStateWithLifecycle()
    val friendLastGames by watcher.lastGames.collectAsStateWithLifecycle()
    val friendAvatars by remember { eu.emufii.app.profile.AvatarSync.get(context) }.friendFiles
        .collectAsStateWithLifecycle()
    val friendCodes = friends.map { it.code }
    val friendRequests by watcher.requests.collectAsStateWithLifecycle()
    val sessionInvites by watcher.invites.collectAsStateWithLifecycle()
    val arrived by eu.emufii.app.library.NewGames.arrived.collectAsStateWithLifecycle()
    LaunchedEffect(arrived) {
        if (arrived.isEmpty()) return@LaunchedEffect
        val text = context.resources.getQuantityString(R.plurals.library_new_found, arrived.size, arrived.size, arrived.first().displayName)
        eu.emufii.app.library.NewGames.shown()
        Notices.success(text, key = "library-new")
    }
    val answeringRequests = remember { mutableSetOf<String>() }
    val answerRequest: (eu.emufii.app.network.FriendRequest, Boolean) -> Unit = answer@{ r, accept ->
        if (!answeringRequests.add(r.code)) return@answer
        scope.launch {
            try {
                client.answerFriendRequest(profile.id, r.code, accept, profile.name).fold(
                    onSuccess = {
                        watcher.forgetRequest(r.code)
                        if (accept) {
                            val who = r.name?.takeIf { it.isNotBlank() } ?: eu.emufii.app.profile.FriendCode.format(r.code)
                            friendStore.addAgreed(r.code, r.name, profile.id)
                            SecondScreen.friendsFocus.value = eu.emufii.app.secondscreen.FriendsFocus.Friend(r.code)
                            Notices.post(socialNotice(context.getString(R.string.friend_request_mutual, who), who, friendAvatars[r.code], key = "friend:${r.code}"))
                        }
                    },
                    onFailure = { Notices.error(context.getString(R.string.friend_request_failed)) },
                )
            } finally {
                answeringRequests.remove(r.code)
            }
        }
    }
    val acceptRequest: (eu.emufii.app.network.FriendRequest) -> Unit = { answerRequest(it, true) }
    val declineRequest: (eu.emufii.app.network.FriendRequest) -> Unit = { answerRequest(it, false) }
    LaunchedEffect(watcher) {
        watcher.agreed.collect { a ->
            val who = a.name?.takeIf { it.isNotBlank() } ?: eu.emufii.app.profile.FriendCode.format(a.code)
            Notices.post(socialNotice(context.getString(R.string.friend_request_accepted, who), who, friendAvatars[a.code], key = "friend:${a.code}"))
        }
    }
    LaunchedEffect(friendCodes, profile.id, emufiiOnline) { if (emufiiOnline) watcher.run(friendCodes, profile.id) }
    fun partyBusy() = screen is Screen.InSession || screen is Screen.Preparing || dsSession != null
    LaunchedEffect(watcher) {
        val seen = mutableSetOf<String>()
        watcher.partyInvites.collect { list ->
            list.filter { seen.add(it.code) && it.code != eu.emufii.app.party.PartyController.state.value.party?.code }.forEach { invite ->
                val who = invite.name?.takeIf { it.isNotBlank() } ?: eu.emufii.app.profile.FriendCode.format(invite.from)
                // The invitation asks on its own when it can be answered here; while busy it only says it came.
                val asks = !partyBusy() && eu.emufii.app.party.PartyController.state.value.party == null && !FriendsPopup.open
                if (eu.emufii.app.notify.AppForeground.visible.value) {
                    if (!asks) Notices.post(socialNotice(context.getString(R.string.notify_party_invite, who), who, friendAvatars[invite.from], key = "pinv:${invite.code}"))
                }
                else eu.emufii.app.notify.Notifications.partyInvite(context, invite.code, who)
            }
        }
    }

    // "Play together" on the Friends page: the invitation leaves once the hosted session exists.
    LaunchedEffect(screen) {
        val friend = inviteOnHost ?: return@LaunchedEffect
        when (val s = screen) {
            is Screen.Preparing -> Unit
            is Screen.InSession -> {
                inviteOnHost = null
                if (s.session.role == Session.Role.HOST && emufiiOnline) client.inviteFriend(profile.id, friend, s.session.code, profile.name)
            }
            Screen.DsHleSession -> {
                val active=dsSession
                if(active?.host==true&&emufiiOnline)client.inviteFriend(profile.id,friend,active.code,profile.name)
                inviteOnHost=null
            }
            else -> if (!FriendsPopup.open && !dsCreating && legacyAzaharFallback == null && linkChoice == null) inviteOnHost = null
        }
    }

    val friendPlayingUnknown = stringResource(R.string.friends_playing_unknown)
    val friendUnnamed = stringResource(R.string.profile_default_name)
    val friendOnline = stringResource(R.string.friends_online)
    val friendOffline = stringResource(R.string.friends_offline)

    var gameMeta by remember { mutableStateOf(MetaCheck.warmed()) }
    LaunchedEffect(Unit) {
        gameMeta = MetaCheck.ready(context)
        gameMeta = MetaCheck.refresh(context)
    }
    LaunchedEffect(Unit) { ArtDb.refresh(context) }
    LaunchedEffect(screen) {
        SecondScreen.publish(
            (screen as? Screen.InSession)?.session?.let { active ->
                SecondScreenModel.InSession(
                    code = active.code,
                    role = active.role,
                    console = active.console,
                    gameTitle = active.gameTitle,
                    hostAddress = active.shownAddress,
                    port = active.shownPort,
                )
            } ?: SecondScreenModel.Idle
        )
    }

    if (eu.emufii.app.BuildConfig.DEBUG) {
        DisposableEffect(watcher) {
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                    android.util.Log.d("FriendAlertDebug", "received ${i.extras?.keySet()}")
                    val name = i.getStringExtra("name")
                    val code = "DEBUG-" + (name ?: "x")
                    watcher.debugEmit(
                        when (i.getStringExtra("type")) {
                            "playing" -> FriendEvent.StartedPlaying(code, name, i.getStringExtra("game"))
                            "ingame" -> FriendEvent.StartedPlaying(code, name, null)
                            else -> FriendEvent.CameOnline(code, name)
                        }
                    )
                }
            }
            androidx.core.content.ContextCompat.registerReceiver(
                context, receiver,
                android.content.IntentFilter("eu.emufii.app.DEBUG_FRIEND_EVENT"),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED
            )
            onDispose { runCatching { context.unregisterReceiver(receiver) } }
        }
    }

    LaunchedEffect(watcher) {
        watcher.alerts.collect { event ->
            if (eu.emufii.app.BuildConfig.DEBUG) android.util.Log.d("FriendAlertDebug", "collected $event")
            if (eu.emufii.app.settings.EmufiiOnline.enabled.value) Notices.post(friendNotice(context, event, friendAvatars[event.code]))
        }
    }

    val pendingOpen by Notifications.PendingOpen.target.collectAsStateWithLifecycle()
    LaunchedEffect(pendingOpen) {
        if (Notifications.PendingOpen.consume() == Notifications.OPEN_FRIENDS) {
            FriendsPopup.show()
        }
    }

    val notifyFriends by settingsStore.notifyFriends.collectAsStateWithLifecycle()
    // A key, not a decoration: the notification permission is granted outside the app.
    val foreground by AppForeground.visible.collectAsStateWithLifecycle()
    LaunchedEffect(notifyFriends, friends.size, foreground, emufiiOnline) {
        if (!foreground) return@LaunchedEffect
        // A call into the system each: 60 ms of the main thread while the library was coming in.
        withContext(Dispatchers.IO) {
            Notifications.ensureChannels(context)
            eu.emufii.app.update.UpdateCheckJob.sync(context)
        }
        FriendWatchJob.sync(context, notifyFriends)
    }
    val launcherVisible by AppForeground.launcherVisible.collectAsStateWithLifecycle()
    LaunchedEffect(launcherVisible, emufiiOnline) {
        val ra = withContext(Dispatchers.IO) { eu.emufii.app.retroachievements.RetroAchievements.get(context) }
        ra.account.collectLatest { account ->
            withContext(Dispatchers.IO) { eu.emufii.app.retroachievements.UnlockWatchJob.sync(context) }
            if (launcherVisible && emufiiOnline && account.ready) {
                eu.emufii.app.retroachievements.UnlockWatchJob.sweep(context)
            }
        }
    }
    LaunchedEffect(Unit) { TeamBulletin.fresh.collect { Notices.post(teamNotice(context, it)) } }
    LaunchedEffect(foreground, emufiiOnline) {
        if (!foreground || !emufiiOnline) return@LaunchedEffect
        while (true) {
            TeamBulletin.refresh(context, client)
            delay(TEAM_BULLETIN_MS)
        }
    }

    val panelWanted by settings.secondScreen.collectAsStateWithLifecycle()
    val panelLayout by rememberPanelLayout()
    val panelLive = panelWanted && panelLayout
    val onlineOnlyAsked by settingsStore.onboardingOnlineOnlyRequested.collectAsStateWithLifecycle()
    if (onboarding || onlineOnlyAsked) {
        LaunchedEffect(Unit) { SplashGate.pending = false }
        // The library's art is fetched while the player is still in the onboarding, on the app's scope so finishing
        // does not cut it: after a first install, the shelf otherwise waited half a minute for its first covers.
        LaunchedEffect(libraryRevision) {
            if (libraryRevision == 0) return@LaunchedEffect
            artPrefetch?.cancel()
            artPrefetch = scope.launch(Dispatchers.IO) {
                val roms = runCatching { romsRepo.cachedOrScan() }.getOrDefault(emptyList())
                if (roms.isEmpty()) return@launch
                // The catalogue in one pass, then the four boxes the artwork page shows, before the whole library's.
                runCatching { eu.emufii.app.artwork.PhysicalMediaCatalogue.prefetch(context, roms) }
                runCatching { eu.emufii.app.ui.screens.onboarding.ShowcaseBoxes.prepare(context, roms) }
                runCatching { GameTitles.refresh(context, roms) }
                runCatching { ArtworkPreload.prepare(context, roms) }
            }
        }
        // Provided here too: the onboarding returns before the app's own providers, and its panel checklist needs both.
        CompositionLocalProvider(LocalScreenMode provides if (panelLive) ScreenMode.Dual else ScreenMode.Single) {
            ProvidePanelParent()
            OnboardingScreen(
                profileStore = profileStore,
                friendStore = friendStore,
                folderLabel = libraryFolder,
                secondFolderLabel = librarySecondFolder,
                scanning = libraryScanning,
                gameCount = libraryCount,
                onPickFolder = { uri -> changeLibraryFolder(uri) },
                onPickSecondFolder = { uri -> changeSecondLibraryFolder(uri) },
                onlineOnly = !onboarding,
                artworkOnly = artworkUpgrade,
                onDone = {
                    if (onboarding) {
                        SplashGate.pending = true
                        SplashGate.fromOnboarding = firstRun
                        if (firstRun) settingsStore.onboardingDone = true
                        artworkUpgrade = false
                        firstRun = false
                    }
                },
            )
            NoticeHost()
        }
        return
    }

    val discord = remember { eu.emufii.app.profile.DiscordAccount.get(context) }
    LaunchedEffect(discord) {
        discord.signedIn.collect { linked ->
            Notices.success(context.getString(R.string.account_signed_in, linked.name))
            // A sign-in is how Spark+ is read: asked at once rather than on the next heartbeat.
            eu.emufii.app.profile.ProfileSync.get(context).refresh(client, profileStore.profile.value, force = true)
            // Sent again under the verdict just read: the heartbeat's pass may have run on the state from before the sign-in.
            eu.emufii.app.profile.AvatarSync.get(context).syncOwn(client, profileStore.profile.value)
            eu.emufii.app.profile.ProfileSync.get(context).syncOwnBanner(client, profileStore.profile.value)
        }
    }
    val accountChoice by discord.choice.collectAsStateWithLifecycle()
    // Only installs whose first run predates the account page: the onboarding asks it now, and offline asks nothing.
    if (accountChoice == null && emufiiOnline && settingsStore.onboardingVersion < ONBOARDING_ACCOUNT_VERSION) {
        LaunchedEffect(Unit) { SplashGate.pending = false }
        if (panelLive) {
            CompositionLocalProvider(LocalScreenMode provides ScreenMode.Dual) {
                ProvidePanelParent()
                OnbRear(accountOnly = true)
            }
        }
        eu.emufii.app.ui.screens.AccountScreen(profileStore = profileStore, friendStore = friendStore)
        NoticeHost()
        return
    }

    eu.emufii.app.meet.MeetHost(
        client, profile, romsRepo, emufiiOnline, deviceLease.active, launcherVisible && !splashing,
        screen == Screen.Finder, inSession || screen is Screen.Preparing,
        dsSession?.takeIf { it.host && !it.launching && !it.runtimeActive && it.members.size <= 1 }?.code
            ?: activeCode?.takeIf { activeHost && discordPlayers <= 1 },
        onJoin = { joinKnownSession(it) },
        onHost = { startHostSession(it) }
    )

    DisposableEffect(Unit) {
        SplashGate.firstPrints.enterLibrary(settingsStore.shelfPrintSeen) { settingsStore.shelfPrintSeen = true }
        onDispose { ArtworkPreload.clearOpeningShelf() }
    }
    var libraryReady by remember { mutableStateOf(false) }
    // The library is built once the logo has come in: its first composition and Filament's engine hold the main
    // thread close to a second, and under the logo's entrance they chopped it.
    val entrancePlays = rememberAnimationsEnabled()
    var entranceHeld by remember { mutableStateOf(SplashGate.pending && settingsStore.onboardingDone && !SplashGate.fromOnboarding && entrancePlays) }
    val libraryState = if (entranceHeld) null else rememberLibraryScreenState(libraryRevision)
    LaunchedEffect(libraryState, splashing) {
        if (libraryState != null && !splashing) LibraryJingles.follow(context, libraryState.roms) { jingleBrowseDelay() }
    }
    LaunchedEffect(Unit) {
        if (entranceHeld) {
            delay(SPLASH_ENTRANCE_MS.milliseconds)
            entranceHeld = false
        }
    }
    LaunchedEffect(Unit) {
        val first = SplashGate.fromOnboarding
        // Coming out of the onboarding, the heavy work waits for the last page to finish dissolving: started at once,
        // its decoding took the frames the fade needed.
        if (first) delay(FIRST_WARM_DELAY_MS.milliseconds)
        val roms = if (first && libraryState != null) libraryState.roms.filterNotNull().first() else withContext(Dispatchers.IO) {
            runCatching { romsRepo.cachedOrScan() }.getOrDefault(emptyList())
        }
        val faces = kotlinx.coroutines.CompletableDeferred<Unit>()
        // The onboarding's own pass over the same art stops here: what it fetched is on the disk, and this pass skips
        // it; left running, the two raced for the network.
        artPrefetch?.cancel()
        launch(Dispatchers.IO) {
            try {
                ArtworkPreload.prepare(context, roms, wholeLibrary = first) { faces.complete(Unit) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                android.util.Log.w("ArtworkPreload", "Library preparation interrupted", error)
            } finally {
                faces.complete(Unit)
            }
            runCatching { GameTitles.refresh(context, roms) }
            if (eu.emufii.app.settings.EmufiiOnline.enabled.value) runCatching { CompatCheck.refresh(context) }
            runCatching { allEmulators(context) }
        }
        androidx.compose.runtime.snapshotFlow { entranceHeld }.first { !it }
        runCatching { eu.emufii.app.ui.screens.library.prewarmShelf(context, roms) }
        // Offline or a dead host, the library opens with what is there and the pass carries on behind it.
        ArtworkPreload.whileMoving(PRELOAD_STALL_MS) { faces.isCompleted }
        // The stage's hero decoded and drawn under the splash, not faded in after it lifts.
        withTimeoutOrNull(STAGE_WAIT_MS.milliseconds) { ArtworkPreload.stageDrawn.first { it } }
        val carousel = panelLive || settingsStore.libraryLayout.value == eu.emufii.app.library.LibraryLayout.CAROUSEL
        if (screen == Screen.Library && carousel && roms.isNotEmpty()) {
            withTimeoutOrNull(SHELF_WAIT_MS.milliseconds) {
                do {
                    androidx.compose.runtime.withFrameNanos { }
                } while (screen == Screen.Library && eu.emufii.app.ui.screens.library.CaseZoom.row?.readyToReveal() != true)
            }
        }
        ArtworkPreload.mark("library-ready")
        libraryReady = true
    }

    fun openTab(tab: ShellTab) {
        // Friends is a panel over the current page, not a page.
        if (tab == ShellTab.Friends) {
            FriendsPopup.show()
            return
        }
        FriendsPopup.close()
        if (tab == ShellTab.Library && screen == Screen.Library) libraryState?.homeAsked = true
        onProfilePage = tab == ShellTab.Settings
        screen = when (tab) {
            ShellTab.Library -> Screen.Library
            ShellTab.Music -> Screen.Music
            ShellTab.Sessions -> Screen.Finder
            ShellTab.Friends, ShellTab.Settings -> Screen.ProfileAndSettings
        }
    }

    val acceptAction = acceptRequest
    val declineAction = declineRequest
    val friendsHost = androidx.compose.runtime.rememberUpdatedState(object : eu.emufii.app.social.FriendsHub.Host {
        override fun joinedParty() = FriendsPopup.close()

        override fun join(code: String, romTitleId: String?, romTitle: String?) {
            FriendsPopup.close()
            joinKnownSession(code)
        }

        override fun hostFor(rom: Rom, friendCode: String) {
            FriendsPopup.close()
            inviteOnHost = friendCode
            startHostSession(rom)
        }

        override fun acceptRequest(request: eu.emufii.app.network.FriendRequest) = acceptAction(request)

        override fun declineRequest(request: eu.emufii.app.network.FriendRequest) = declineAction(request)

        override fun linkDiscordAccount() = discord.start(profileStore, friendStore)
    })
    val friendsHub = remember {
        eu.emufii.app.social.FriendsHub(
            context,
            watcher,
            client,
            kotlinx.coroutines.flow.MutableStateFlow(profile.id).also { code -> scope.launch { profileStore.profile.collect { code.value = it.id } } },
            object : eu.emufii.app.social.FriendsHub.Host {
                override fun joinedParty() = friendsHost.value.joinedParty()
                override fun join(code: String, romTitleId: String?, romTitle: String?) = friendsHost.value.join(code, romTitleId, romTitle)
                override fun hostFor(rom: Rom, friendCode: String) = friendsHost.value.hostFor(rom, friendCode)
                override fun acceptRequest(request: eu.emufii.app.network.FriendRequest) = friendsHost.value.acceptRequest(request)
                override fun declineRequest(request: eu.emufii.app.network.FriendRequest) = friendsHost.value.declineRequest(request)
                override fun linkDiscordAccount() = friendsHost.value.linkDiscordAccount()
            },
            scope,
            profileStore.profile.map { it.avatarFile }.distinctUntilChanged(),
        )
    }
    // Kept warm while the app is in front: the popup opens on the people already sorted, never on an empty list.
    LaunchedEffect(friendsHub) { friendsHub.state.collect {} }
    val friendsData = remember(friendsHub, profile) { FriendsData(friendsHub, profile, friendStore, client, romsRepo) }

    val goBack: (() -> Unit)? = when (screen) {
        Screen.Library -> null
        is Screen.Preparing -> null
        Screen.DsHleSession -> null
        is Screen.InSession -> null
        Screen.ProfileAndSettings -> ({ onProfilePage = false; screen = Screen.Library })
        Screen.ThemeShop -> ({ screen = Screen.ProfileAndSettings })
        else -> ({ screen = Screen.Library })
    }
    BackHandler(enabled = screen != Screen.Library) { goBack?.invoke() }
    val shopAsked = eu.emufii.app.ui.screens.settings.ThemeShopNav.requested
    LaunchedEffect(shopAsked) {
        if (!shopAsked) return@LaunchedEffect
        eu.emufii.app.ui.screens.settings.ThemeShopNav.requested = false
        screen = Screen.ThemeShop
    }

    var compat by remember { mutableStateOf(CompatCheck.warmed()) }
    LaunchedEffect(emufiiOnline) {
        if (!emufiiOnline) return@LaunchedEffect
        compat = CompatCheck.ready(context)
        compat = CompatCheck.refresh(context)
    }


    val page = if (screen == Screen.Music) Screen.Library else screen
    val pages = updateTransition(page, label = "screen")
    val shellLayout = LocalSkyLayout.current.themed(panelLive)
    val friendsClock = if (!shellLayout.hasRail || screen.tab == null) rememberPopupClock(FriendsPopup.open) else null
    val friendsVisible by remember(friendsClock) { derivedStateOf { friendsClock != null && (FriendsPopup.open || !friendsClock.gone) } }
    val skyGlass = LocalGlassPane.current
    val railVisible = shellLayout.hasRail && (pages.currentState.tab != null || screen.tab != null)
    // Whatever lies over the pages frosts them: recorded for the rail and the friends alone where nothing else is glass.
    val pageGlass = if (railVisible || friendsVisible || !eu.emufii.app.ui.sky.oledInk()) rememberLayerBackdrop() else null
    val railGlass = if (skyGlass != null && pageGlass != null) rememberCombinedBackdrop(skyGlass, pageGlass) else pageGlass
    CompositionLocalProvider(
        LocalReturningFromSettings provides (pages.currentState != pages.targetState && pages.segment.returningFromSettings),
        // The verdicts are about playing together: offline, a "broken" badge would read as "does not run".
        LocalCompatDb provides if (emufiiOnline) compat else eu.emufii.app.compat.CompatDb.EMPTY,
        LocalGameMetaDb provides gameMeta,
        LocalScreenMode provides if (panelLive) ScreenMode.Dual else ScreenMode.Single,
        LocalSkyLayout provides shellLayout,
        LocalGlassPane provides railGlass,
        LocalOverPane provides railGlass,
        LocalFriendsData provides friendsData,
    ) {
        ProvidePanelParent()
        val profileMenu = eu.emufii.app.ui.sky.rememberProfileMenu(
            profileStore,
            onSettings = { openTab(ShellTab.Settings) },
            onRelink = { discord.start(profileStore, friendStore) },
        )
        val sky = LocalSky.current
        LaunchedEffect(page, sky) {
            sky?.artAlpha = page.skyWash
            sky?.pictured = page != Screen.Library
        }
        LaunchedEffect(page) {
            eu.emufii.app.ui.theme.SurfacePage.current = when (page) {
                Screen.Library -> eu.emufii.app.ui.theme.SurfaceNames.PAGE_LIBRARY
                Screen.Finder -> eu.emufii.app.ui.theme.SurfaceNames.PAGE_SESSIONS
                Screen.ProfileAndSettings -> eu.emufii.app.ui.theme.SurfaceNames.PAGE_SETTINGS
                Screen.ThemeShop -> eu.emufii.app.ui.theme.SurfaceNames.PAGE_STORE
                else -> eu.emufii.app.ui.theme.SurfaceNames.PAGE
            }
        }
        // `--horizon: 74vh` until the library pins it to its tabs; the planet rises only behind the library.
        val skyHeight = eu.emufii.app.ui.sky.LocalSkyLayout.current.height.value
        LaunchedEffect(page, sky, skyHeight) {
            if (sky == null) return@LaunchedEffect
            if (page == Screen.Library) {
                sky.horizon = skyHeight * 0.74f
            } else {
                // The library still composes while it fades out and may set it again: held down for the whole page.
                snapshotFlow { sky.horizon }.collect { if (it != null) sky.horizon = null }
            }
        }

        NavLanding(page)
        // Released as soon as the settings start leaving, not once they are gone: the notch came back a page late.
        SideEffect {
            eu.emufii.app.ui.sky.StatusSpot.hidden = screen == Screen.ProfileAndSettings || screen == Screen.Music || FriendsPopup.open || profileMenu.open ||
                screen is Screen.InSession || screen == Screen.DsHleSession
        }
        LaunchedEffect(screen) { SessionCartridge.route(screen is Screen.InSession) }
        // The desktop's splash hands over without a cut: the sky stays, the home blooms in as the logo leaves.
        val homeIn by animateFloatAsState(if (splashing) 0f else 1f, beat(HOME_BLOOM_MS, Ease.Glide), label = "home-in")
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                // Under the opaque splash only: the popups' ghosts reach the GPU through this layer, and its half-alpha
                // frames compile the bloom's offscreen programs, 100 ms in the first home frame after an install.
                alpha = if (eu.emufii.app.ui.sky.PopupGhosts.drawing > 0 && splashing) {
                    if (eu.emufii.app.ui.sky.PopupGhosts.fading) 0.5f else 1f
                } else homeIn
                val s = 0.98f + 0.02f * homeIn
                scaleX = s
                scaleY = s
            }
        ) {
        // `transitionSpec` is not a composable scope, so the flag is read here.
        val moving = rememberAnimationsEnabled()
        val musicGames = libraryState?.scannedRoms?.collectAsStateWithLifecycle()?.value.orEmpty()
        val musicEntries = libraryState?.roms?.collectAsStateWithLifecycle()?.value
        val musicFaces = remember(musicGames, musicEntries) { eu.emufii.app.ui.screens.music.musicGameFaces(musicGames, musicEntries.orEmpty()) }
        val albumIndex = eu.emufii.app.ui.screens.music.rememberAlbumIndex(musicGames.takeIf { musicEntries != null })
        val jukebox = eu.emufii.app.ui.screens.music.rememberJukebox(albumIndex)
        eu.emufii.app.ui.screens.music.SoundtrackHost(musicGames, albumIndex, inLibrary = screen == Screen.Library, inPlayer = screen == Screen.Music)
        eu.emufii.app.ui.screens.music.NowPlayingNotice(musicFaces, visible = screen == Screen.Library && libraryState?.adding?.value != true)
        val keptPlaces = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        CompositionLocalProvider(LocalKeptPlaces provides keptPlaces) {
        pages.AnimatedContent(
            modifier = pageGlass?.let { Modifier.layerBackdrop(it) } ?: Modifier,
            transitionSpec = { screenSwap(moving, returningFromSettings).using(null) },
        ) { s ->
        val launchDestination = remember(s, screenNavigation.revision) { screenNavigation.ticketFor(s) }
        val openedAt = remember { SystemClock.uptimeMillis() }
        // The pages people come back to keep their place: open folder, cursor, scroll.
        val keep = when (s) {
            Screen.Library -> "library"
            Screen.ProfileAndSettings -> "settings"
            Screen.Finder -> "finder"
            else -> null
        }
        KeptPlace(keep) {
        CompositionLocalProvider(
            LocalScreenOpenedAt provides openedAt,
            LocalPhysicalLaunchDestination provides launchDestination,
        ) {
        // No blur on the way in: a full-screen blur clearing held the Thor at 30 fps for the whole entrance.
        Box(Modifier.fillMaxSize()) {
        ShellPage(withNav = s.tab != null) {
        // A page is recorded into the pane the rail frosts: its own plates frost the sky under it, never that pane.
        PageGlass(skyGlass) {
        when (s) {
            Screen.Library, Screen.Music -> if (libraryState != null) LibraryScreen(
                state = libraryState,
                profile = profile,
                onlineFriends = if (emufiiOnline) friendStatuses.values.count { it.online } else 0,
                pendingRequests = friendRequests.size,
                onOpenFriends = { FriendsPopup.show() },
                onOpenFinder = { screen = Screen.Finder },
                onCreate = { rom, private -> startHostSession(rom, private, carousel = true) },
                onCreateNsmbBeta = { rom -> startHostSession(rom, private = true, carousel = true, nsmbBeta = true) },
                onJoinWith = { rom -> if (emufiiOnline) screen = Screen.Join(rom.toRef()) },
                onPlayPublic = { rom ->
                    if (rom.console == Console.DS) {
                        if (SessionCartridge.playFromCarousel(rom) && screen == Screen.Library) screen = Screen.Wfc(rom)
                        false
                    } else if (rom.console == Console.PS2) {
                        if (publicLaunchInProgress) false else try {
                            publicLaunchInProgress = true
                            val dns = eu.emufii.app.ps2.Ps2Revival.chosenDns ?: eu.emufii.app.ps2.Ps2Revival.DEFAULT_DNS
                            val result = eu.emufii.app.ps2.Ps2Launcher(context).launchOnlineGame(rom.toRef(), dns)
                            when (result) {
                                eu.emufii.app.azahar.LaunchResult.Success -> launched(rom)
                                eu.emufii.app.azahar.LaunchResult.NotInstalled ->
                                    fail(context.getString(R.string.err_not_installed, "ARMSX2"))
                                is eu.emufii.app.azahar.LaunchResult.Error ->
                                    fail(context.getString(R.string.err_generic, result.message))
                                else -> Unit
                            }
                            result == eu.emufii.app.azahar.LaunchResult.Success
                        } finally {
                            publicLaunchInProgress = false
                        }
                    } else {
                        val result = eu.emufii.app.psp.PpssppLauncher(context).launchAutoPublic(rom)
                        when (result) {
                            null -> screen = Screen.PspOnline(rom)
                            eu.emufii.app.azahar.LaunchResult.Success -> launched(rom)
                            eu.emufii.app.azahar.LaunchResult.NotInstalled ->
                                fail(context.getString(R.string.err_not_installed, "PPSSPP"))
                            is eu.emufii.app.azahar.LaunchResult.Error ->
                                fail(context.getString(R.string.err_generic, result.message))
                            else -> Unit
                        }
                        result == eu.emufii.app.azahar.LaunchResult.Success
                    }
                },
                onTab = ::openTab,
                onFolderPicked = ::changeLibraryFolder,
                active = screen == Screen.Library,
                musicReturnVisit = screenNavigation.visitFrom(Screen.Music, Screen.Library),
                friends = if (!emufiiOnline) emptyList() else friends.map { f ->
                    eu.emufii.app.ui.screens.library.LibraryFriend(
                        code = f.code,
                        name = f.name ?: f.displayCode,
                        avatar = friendAvatars[f.code],
                        lastTitleId = friendLastGames[f.code]?.titleId,
                        playingTitleId = friendStatuses[f.code]?.romTitleId,
                    )
                }
            )

            is Screen.PspOnline -> PspOnlineScreen(
                rom = s.rom,
                onBack = { screen = Screen.Library }
            )

            Screen.DsHleSession -> {
                // Leaving clears the room before the page has faded out: it keeps the room it showed, or both screens cut to bare.
                val last = remember { arrayOfNulls<eu.emufii.app.ds.DsSessionView>(1) }
                (dsSession ?: last[0]?.takeIf { screen != Screen.DsHleSession })?.also { last[0] = it }?.let { current ->
                val launchDs: () -> Unit = {
                    if (current.silverEnded && current.host) {
                        scope.launch {
                            dsLeaving = true
                            try {
                                dsManager.rematch(current.code).onFailure {
                                    val target = if (dsManager.session.value == null) Screen.Library else Screen.DsHleSession
                                    fail(it.message ?: context.getString(R.string.ds_hle_incompatible), target)
                                }
                            } finally { dsLeaving = false }
                        }
                    } else if(current.runtimeActive) {
                        if(!eu.emufii.dshle.DsHleRuntime.resume(context))fail(context.getString(R.string.ds_hle_incompatible),Screen.DsHleSession)
                    }else {
                        val start = { scope.launch {dsManager.launchGame(current.code).onFailure {fail(it.message?:context.getString(R.string.ds_hle_incompatible),Screen.DsHleSession)}} }
                        // SILVER reaches its relay through the Emufii tunnel: the same single VPN consent as every other game.
                        if (current.spec.mode == eu.emufii.app.ds.DsTier.SILVER) ensureVpn(
                            onGranted = { start() },
                            onDenied = { fail(context.getString(R.string.ds_hle_incompatible), Screen.DsHleSession) })
                        else start()
                    }
                }
                var prepared by androidx.compose.runtime.saveable.rememberSaveable(current.code) { mutableStateOf(false) }
                val prepare = current.hasHleLobby && !prepared && !current.runtimeActive && !current.launching &&
                    current.error == null && screen == Screen.DsHleSession
                if (prepare) LaunchedEffect(current.code) {
                    prepared = true
                    launchDs()
                }
                eu.emufii.app.ds.DsSessionScreen(current, profile, dsLeaving, onLaunch = launchDs, preparing = prepare, onLeave = { scope.launch {
                    dsLeaving=true
                    try {
                        desiredPartyGame?.takeIf { it.sessionCode == current.code }?.let { game ->
                            eu.emufii.app.party.PartyController.respond(game.id, false).join()
                            check(eu.emufii.app.party.PartyController.state.value.party?.games?.none {
                                it.id == game.id && eu.emufii.app.party.PartyController.state.value.memberId in it.players
                            } != false) { "Impossible de quitter la partie du salon. Réessayez." }
                        }
                        dsManager.leave().onSuccess {screen=Screen.Library}.onFailure {fail(it.message?:context.getString(R.string.ds_hle_incompatible),Screen.DsHleSession)}
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { fail(e.message ?: context.getString(R.string.ds_hle_incompatible), Screen.DsHleSession) }
                    finally {dsLeaving=false}
                }})
            }}

            Screen.Finder -> SessionFinderScreen(
                client = client,
                romsRepo = romsRepo,
                libraryRevision = libraryRevision,
                onBack = { screen = Screen.Library },
                onJoin = { open -> joinKnownSession(open.code) }
            )


            // The media on its way to the server says the same thing, over the whole screen.
            is Screen.Preparing -> if (SessionCartridge.connecting) Box(Modifier.fillMaxSize()) else PreparingScreen(
                label = s.label,
                onGiveUp = { abandonPreparing(s.usesTunnel) }
            )

            is Screen.Join -> JoinScreen(
                rom = s.rom,
                client = client,
                onBack = { screen = Screen.Library },
                onSubmitCode = { code -> startJoinFlow(s.rom, code) }
            )

            Screen.ProfileAndSettings -> SettingsScreen(
                returningToLibrary = screen == Screen.Library,
                profile = profile,
                profileStore = profileStore,
                friendStore = friendStore,
                settingsStore = settingsStore,
                romsRepo = romsRepo,
                libraryFolder = libraryFolder,
                librarySecondFolder = librarySecondFolder,
                libraryScanning = libraryScanning,
                libraryScanFailed = libraryScanFailed,
                libraryCount = libraryCount,
                onFolderPicked = { uri -> changeLibraryFolder(uri) },
                onSecondFolderPicked = { uri -> changeSecondLibraryFolder(uri) },
                onSecondFolderRemoved = { removeSecondLibraryFolder() },
                onRescan = { rescanLibrary() },
                onHiddenRestored = { libraryRevision++ },
                onBack = {
                    onProfilePage = false
                    screen = Screen.Library
                }
            )

            Screen.ThemeShop -> eu.emufii.app.ui.screens.settings.ThemeShopScreen(profile.id, onBack = { screen = Screen.ProfileAndSettings })

            is Screen.Wfc -> WfcScreen(
                rom = s.rom,
                onRequestTunnelSlot = { proceed -> withTunnelSlot(TunnelHolder.WFC, proceed) },
                onBack = { screen = Screen.Library }
            )

            is Screen.InSession -> SessionScreen(
                session = s.session,
                profile = profile,
                client = client,
                onPlayersChanged = { discordPlayers = it },
                onSessionEnded = {
                    desiredPartyGame?.let { eu.emufii.app.party.PartyController.respond(it.id, false) }
                    if (s.session.usesTunnel) scope.launch {
                        EmufiiWgManager.stop(context, s.session.tunnelAttempt)
                    }
                    fail(R.string.flow_host_closed)
                },
                onLeave = {
                    desiredPartyGame?.let { eu.emufii.app.party.PartyController.respond(it.id, false) }
                    NetplayAutomation.clear(PlanStore(context))
                    scope.launch {
                        client.leaveRoom(s.session, profile.id)
                        if (s.session.usesTunnel) EmufiiWgManager.stop(context, s.session.tunnelAttempt)
                    }
                    scope.launch {
                        SessionCartridge.departing()
                        if (screen is Screen.InSession) screen = Screen.Library
                    }
                }
            )
        }
        }
                }
        }
        }
        }
}
        }

        SkyNavigation(
            visible = screen.tab != null,
            selected = screen.tab,
            onSelect = ::openTab,
            profile = profile,
            profileMenu = profileMenu,
            onlineFriends = if (emufiiOnline) friendStatuses.values.count { it.online } else 0,
            friendRequests = if (emufiiOnline) friendRequests.size else 0,
            requestFrom = friendRequests.firstOrNull()?.takeIf { emufiiOnline }?.let { it.name?.takeIf(String::isNotBlank) ?: it.code },
            gameCount = libraryCount,
            music = { active, close, opacity ->
                eu.emufii.app.ui.screens.music.MusicIndex(jukebox.value, musicFaces, active, close, opacity)
            },
        )
        // The page's cursor: over the page and the rail, under the status box, the popups and the notices.
        eu.emufii.app.ui.nav.NavCursorPlane(Modifier.fillMaxSize())
        StatusBox()
        if (friendsClock != null) FriendsPopupHost(railShown = screen.tab != null, popupClock = friendsClock)
        SessionCartridgeHost()
        if (!shellLayout.hasRail) eu.emufii.app.ui.sky.ProfilePopupHost(profileMenu)
        ScreenOverlay.shown?.invoke()
        DiscordSignInDialog(discord) { discord.start(profileStore, friendStore) }
        }
    }

    // Last in source order, so it covers everything.
    AnimatedVisibility(
        visible = splashing,
        enter = EnterTransition.None,
        exit = fadeOut(beat(SPLASH_OUT_MS, Ease.Out)) + scaleOut(beat(SPLASH_OUT_MS, Ease.Out), targetScale = 1.04f),
    ) {
        DisposableEffect(Unit) {
            SplashGate.visible = true
            onDispose { SplashGate.visible = false }
        }
        SplashScreen(
            ready = libraryReady,
            onDone = {
                ArtworkPreload.clearOpeningShelf()
                ArtworkPreload.mark("splash-done")
                SplashGate.pending = false
                SplashGate.fromOnboarding = false
            },
            settled = SplashGate.fromOnboarding,
            minMs = if (SplashGate.fromOnboarding) FIRST_MIN_MS else null,
        )
    }

    // The friends popup carries its own key hints on each plate.
    if (!panelLive && screen != Screen.Music) FriendsClosed {
        val legendModel by SecondScreen.model.collectAsStateWithLifecycle()
        ShellPage(withNav = screen.tab != null) {
            Box(
                modifier = Modifier.fillMaxSize().shellPadding(),
                contentAlignment = Alignment.BottomCenter
            ) {
                GlassPane(railGlass) {
                    PadLegendBar(
                        legend = legendModel.legend,
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .padding(top = 12.dp, bottom = 10.dp)
                    )
                }
            }
        }
    }

    linkChoice?.let { choice ->
        LinkRoomPicker(choice.rom, romsRepo, onHost = { room, partner ->
            linkChoice = null
            startLegacyHostSession(choice.rom, choice.private, choice.carousel, room, partner)
        }, onDismiss = {
            linkChoice = null
            inviteOnHost = null
        })
    }

    dsSetup?.let { answer ->
        ConsoleSetupDialog(
            Console.DS, stringResource(R.string.console_setup_save),
            onDone = { answer.complete(true) }, onDismiss = { answer.complete(false) },
        )
    }

    // Only invitations interrupt; friend requests wait in the Friends page's sidebar.
    val busyForSocial = screen is Screen.InSession || screen is Screen.Preparing || dsSession!=null
    val roomInvites by watcher.partyInvites.collectAsStateWithLifecycle()
    var joiningRoomInvite by remember { mutableStateOf<String?>(null) }
    val shownRoomInvite = roomInvites.firstOrNull { it.code != partyState.party?.code }
        ?.takeIf { !busyForSocial && emufiiOnline && partyState.party == null }
    if (shownRoomInvite != null) FriendsClosed {
        PartyInviteNotice(shownRoomInvite, friendAvatars[shownRoomInvite.from],
            joiningRoomInvite == shownRoomInvite.code, partyState.error,
            onJoin = {
                if (joiningRoomInvite == null) {
                    joiningRoomInvite = shownRoomInvite.code
                    scope.launch {
                        try {
                            eu.emufii.app.party.PartyController.join(context, shownRoomInvite.code, shownRoomInvite.secret).join()
                            if (eu.emufii.app.party.PartyController.state.value.party?.code == shownRoomInvite.code) {
                                watcher.forgetPartyInvite(shownRoomInvite.code)
                            }
                        } finally { joiningRoomInvite = null }
                    }
                }
            }, onIgnore = {
                scope.launch { client.dismissPartyInvite(profile.id, shownRoomInvite.code)
                    .onSuccess { watcher.forgetPartyInvite(shownRoomInvite.code) }
                    .onFailure { eu.emufii.app.party.PartyController.report(it.message ?: "Action impossible") } }
            })
    }
    // With the popup open the invitation is a row of "For you": a question over it would take the cursor away.
    val shownInvite = sessionInvites.firstOrNull()?.takeIf { !busyForSocial && emufiiOnline }
    if (shownInvite != null) FriendsClosed { shownInvite.let { i ->
        val dismiss = {
            watcher.forgetInvite(i)
            scope.launch { client.dismissInvite(profile.id, i.from, i.code) }
            Unit
        }
        SessionInviteNotice(
            invite = i,
            picture = friendAvatars[i.from],
            onJoin = {
                dismiss()
                joinKnownSession(i.code)
            },
            onIgnore = dismiss
        )
    } }
    val discordInvites by eu.emufii.discord.DiscordSocial.invites.collectAsStateWithLifecycle()
    val discordPictures by remember { eu.emufii.app.social.DiscordAvatars.get(context) }.files.collectAsStateWithLifecycle()
    discordInvites.firstOrNull()?.takeIf { !busyForSocial && emufiiOnline && shownRoomInvite == null && shownInvite == null }?.let { d ->
        FriendsClosed {
            DiscordInviteNotice(d, discordPictures[d.senderId],
                onAccept = { eu.emufii.discord.DiscordSocial.accept(d) },
                onLater = { eu.emufii.discord.DiscordSocial.dismiss(d) })
        }
    }

    if (!splashing && screen == Screen.Library && versionGate == null && conflict == null) {
        eu.emufii.app.ui.components.crashlogs.CrashPrompt()
    }

    versionGate?.let { (console, theirs, mine, answer) ->
        VersionMismatchDialog(
            console = console,
            hostVersion = theirs,
            ourVersion = mine,
            onContinue = { answer.complete(true) },
            onLeave = { answer.complete(false) }
        )
    }

    ServerPickerHost()

    legacyAzaharFallback?.let { continueHosting ->
        StandingNotice(Notice(
            title = stringResource(R.string.flow_azahar_relay_unavailable),
            text = stringResource(R.string.flow_azahar_legacy_body),
            kind = NoticeKind.WARNING,
            key = "azahar-legacy-fallback",
            actions = listOf(
                NoticeAction(stringResource(R.string.common_cancel)) {
                    legacyAzaharFallback = null
                    inviteOnHost = null
                },
                NoticeAction(stringResource(R.string.flow_azahar_legacy_action), primary = true) {
                    legacyAzaharFallback = null
                    continueHosting()
                }
            ),
            onBack = {
                legacyAzaharFallback = null
                inviteOnHost = null
            }
        ))
    }

    // A question with one answer, not a passing note: the player has to have read why it stopped.
    failure?.let { message ->
        StandingNotice(
            Notice(
                title = stringResource(R.string.flow_failed_title),
                text = message,
                kind = NoticeKind.ERROR,
                key = "failure",
                actions = listOf(NoticeAction(stringResource(R.string.flow_failed_ok), primary = true) { failure = null }),
                onBack = { failure = null },
            )
        )
    }

    eu.emufii.app.ui.components.Leaving(conflict) { (held, proceed) ->
        TunnelConflictDialog(
            held = held,
            onConfirm = {
                conflict = null
                releaseTunnelThen(held, proceed)
            },
            onDismiss = { conflict = null }
        )
    }

    // Over the page, the rail and its popups; a dialog's own window stays above it.
    CompositionLocalProvider(
        LocalScreenMode provides if (panelLive) ScreenMode.Dual else ScreenMode.Single,
        eu.emufii.app.ui.sky.LocalSkyLayout provides eu.emufii.app.ui.sky.LocalSkyLayout.current.themed(panelLive),
        LocalGlassPane provides railGlass,
    ) {
        NoticeHost(enabled = !splashing)
    }
}

/** Long enough for a first launch to fetch most of a library's art; a later one only checks and is done in a second. */
private const val PRELOAD_STALL_MS = 45_000L
private const val STAGE_WAIT_MS = 1_500L
private const val SHELF_WAIT_MS = 4_000L

/** The splash's last piece lands 260 + 640 ms in (`SplashScreen`'s line). */
private const val SPLASH_ENTRANCE_MS = 900L
// The first loading screen holds this long whatever happens: the shelf's faces, heroes and logos keep arriving under it.
private const val FIRST_MIN_MS = 20_000L
private const val FIRST_WARM_DELAY_MS = 700L
private const val LIBRARY_WATCH_MS = 120_000L
private const val HOME_BLOOM_MS = 560
private const val SPLASH_OUT_MS = 380

/** Shown only while the friends popup is closed; the popup's switch is read here, not by the whole app. */
@Composable
private fun FriendsClosed(content: @Composable () -> Unit) {
    if (!FriendsPopup.open) content()
}

/** The pages people come back to are kept aside while another one shows; null keeps nothing. */
@Composable
private fun KeptPlace(key: String?, content: @Composable () -> Unit) {
    val holder = LocalKeptPlaces.current
    if (key == null || holder == null) content() else holder.SaveableStateProvider(key, content)
}

private val LocalKeptPlaces = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.saveable.SaveableStateHolder?> { null }
