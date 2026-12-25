package com.mpds.online

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.KeyEvent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.AudioManager
import android.media.AudioFocusRequest
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.PowerManager
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import eu.emufii.dshle.DsHleRuntime
import eu.emufii.dshle.DsMicState
import eu.emufii.dshle.GuestRequest
import eu.emufii.dshle.DsCartridgeSave
import eu.emufii.dshle.DsRuntimeAction
import eu.emufii.dshle.DsRuntimeControls
import eu.emufii.dshle.DsRuntimePlayer
import eu.emufii.dshle.DsRuntimeUiStore

/**
 * Emufii's internal GOLD guest screen. The pinned single-owner engine runs in
 * :round; this activity owns display, controls, audio and the authenticated lobby.
 */
class HleGameActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(DsHleRuntime.localeContext(newBase))
    }

    private lateinit var dsView: DsView
    private val gameUi = DsRuntimeUiStore()
    private var micJob: Job? = null
    private var micRequested = false
    private var micResumed = false
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (micRequested) {
            if (granted) startMicrophone() else stopMicrophone(DsMicState.Denied)
        }
    }
    private lateinit var controls: DsRuntimeControls
    private var playerName = ""
    private var roomCode = ""
    private val updateNotices = object : Runnable {
        override fun run() {
            if (isDestroyed) return
            gameUi.update { state -> state.copy(notice = GameLink.notices.text().takeIf { !state.lobbyVisible }) }
            ui.postDelayed(this, 150)
        }
    }
    private var wantDualScreen = false     // set once a game starts; drives the second-panel launch + landscape
    private var dualScreenActive = false   // the bottom-panel activity has been launched
    private var joining = false            // JOIN pressed; the lobby poll loop is running
    private var singleOwnerSeat = 0
    private var roomSession: RoomGuestSession? = null
    @Volatile private var hostSession: RoomHostSession? = null
    private var hostStarting = false
    private var guestAccess:DsHleRuntime.GuestAccess?=null
    private var roomRetiring=false
    private var applicationCloseRequested=false
    private val retirementLock=Any()
    private var retirementReported=false
    @Volatile private var appCloser: (() -> Unit)? = null
    @Volatile private var roomConnection: RoomGuestConnection? = null
    private var savePromptGeneration = -1L
    private var savePromptConnection:RoomGuestConnection?=null
    private var audioThread: Thread? = null
    @Volatile private var audioRunning = false
    @Volatile private var audioGain = 0f
    private var audioFocus: AudioFocusRequest? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())

    // Second (bottom) display appears/changes ASYNCHRONOUSLY on AYN Thor-class clamshells (the panel powers on when
    // the game starts; that is the "open & close Settings to make the external screen work" quirk seen in the wild).
    // A one-shot check at launch misses it -> re-run the attach on every display event AND in onStart. (Pattern +
    // selector taken from the rafaelvcaetano/melonDS-android fork, the reference dual-screen DS emulator for the Thor.)
    private val displayListener = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int)   { runOnUiThread { applyDisplayMode() } }
        override fun onDisplayRemoved(displayId: Int) { runOnUiThread { applyDisplayMode() } }
        override fun onDisplayChanged(displayId: Int) { runOnUiThread { applyDisplayMode() } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val host=DsHleRuntime.takeHost(intent.getStringExtra(DsHleRuntime.EXTRA_HOST))
        val guest = DsHleRuntime.takeGuest(intent.getStringExtra(DsHleRuntime.EXTRA_GUEST))
        guestAccess = guest?.access
        if (intent.hasExtra(DsHleRuntime.EXTRA_HOST)&&host==null ||
            intent.hasExtra(DsHleRuntime.EXTRA_GUEST)&&guestAccess==null ||
            host!=null&&guestAccess!=null || host==null&&
            GuestRequest.parse(intent?.getStringExtra(DsHleRuntime.EXTRA_ROOM),
                intent?.getStringExtra(DsHleRuntime.EXTRA_NAME)) == null) {
            reportRuntimeRetirement()
            finish()
            return
        }
        DsHleRuntime.opened()
        volumeControlStream = AudioManager.STREAM_MUSIC

        // Hold a SUSTAINABLE SoC clock from the start (no boost-then-throttle) so locked-60 survives a long session,
        // not just the first minutes -- directly targets the post-warmup thermal cliff. No-op if the SoC lacks it.
        getSystemService(PowerManager::class.java)?.let { if (it.isSustainedPerformanceModeSupported) window.setSustainedPerformanceMode(true) }

        val video = eu.emufii.video.VideoPreferences(this).read("DS", intent.getStringExtra(eu.emufii.video.EXTRA_VIDEO_GAME))
        dsView = DsView(this, video = video)
        playerName = host?.request?.playerName ?: intent.getStringExtra(DsHleRuntime.EXTRA_NAME).orEmpty()
        roomCode = intent.getStringExtra(DsHleRuntime.EXTRA_ROOM).orEmpty()
        gameUi.update { it.copy(
            title = host?.request?.title ?: guest?.title ?: "Nintendo DS",
            roomCode = host?.request?.roomCode ?: guest?.sessionCode ?: roomCode,
            playerName = playerName, host = host != null,
            playerSeat = 1.takeIf { host != null },
            expectedPlayers = host?.request?.players ?: guest?.players ?: 2,
            players = if (host != null) listOf(DsRuntimePlayer(1, playerName)) else emptyList(),
        ) }
        controls = DsRuntimeControls(dsView, gameUi.state, action = ::performAction, button = ::pressButton,
            navigationKey = { event -> DsHleRuntime.dispatchUiKey(this, event) || window.superDispatchKeyEvent(event) },
            navigationMotion = { event -> window.decorView.dispatchGenericMotionEvent(event) },
            navigationBack = { onBackPressedDispatcher.onBackPressed() }, stylus = GameLink::setTouch, video = video)
        GameLink.runtimeUi = controls
        lifecycleScope.launch {
            gameUi.state.collect { state ->
                if ((state.lobbyVisible || state.awaitingFrame) && (micRequested || micJob != null)) {
                    stopMicrophone()
                }
            }
        }
        lifecycleScope.launch {
            controls.lobbyPanel.collect { panel ->
                dsView.dualMode = panel != null
                gameUi.update { it.copy(dualScreen = panel != null) }
            }
        }
        setContentView(DsHleRuntime.createUi(this, controls))
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (gameUi.state.value.awaitingFrame) closeFromApplication()
                else if (gameUi.state.value.menuOpen) performAction(DsRuntimeAction.Menu)
            }
        })
        ui.post(updateNotices)
        dsView.onFps = { f -> runOnUiThread {
            val seat = if (BuildConfig.SINGLE_OWNER) singleOwnerSeat else NativeBridge.nativeMySeat()
            gameUi.performance = "P$seat · %.0f fps".format(f)
        } }
        dsView.onError = { runOnUiThread {
            if(BuildConfig.SINGLE_OWNER) {
                if(hostSession!=null)retireHost(R.string.hle_room_connection_lost)
                else retireSingleOwner("La partie s’est interrompue. Rejoignez le salon pour réessayer.")
            }
        } }

        applyDisplayMode()

        // The host app provides only a validated room code and display name.
        if(host!=null)startHost(host)
        else if(intent.hasExtra(DsHleRuntime.EXTRA_HOST))finish()
        else handleGuestIntent(intent)
        val closer: () -> Unit = { ui.post { closeFromApplication() } }
        appCloser=closer
        DsHleRuntime.attachCloser(closer)

    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (!intent.hasExtra(DsHleRuntime.EXTRA_ROOM)) return
        // A current owner is immutable; no later Intent replaces its credentials.
        if(roomSession!=null||hostSession!=null||joining)return
        if(intent.hasExtra(DsHleRuntime.EXTRA_HOST)){finish();return}
        val next=DsHleRuntime.takeGuest(intent.getStringExtra(DsHleRuntime.EXTRA_GUEST))
        if(intent.hasExtra(DsHleRuntime.EXTRA_GUEST)&&next==null){finish();return}
        runCatching {guestAccess?.close()};guestAccess=next?.access
        setIntent(intent);handleGuestIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        getSystemService(DisplayManager::class.java)?.registerDisplayListener(displayListener, null)
        applyDisplayMode()   // re-apply orientation + re-attach the bottom panel on return-from-background
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        GameLink.releaseControls()
        applyDisplayMode()
    }
    override fun onResume() {
        super.onResume()
        micResumed = true
        if (micRequested && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startMicrophone()
        }
    }

    override fun onPause() {
        micResumed = false
        if (micJob != null) stopMicrophone()
        super.onPause()
    }

    override fun onStop()    {
        stopMicrophone()
        GameLink.releaseControls()
        super.onStop();getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(displayListener);android.util.Log.i("MPDS-life", "onStop")
    }
    override fun onDestroy() {
        ui.removeCallbacks(updateNotices)
        if (::controls.isInitialized && GameLink.runtimeUi === controls) {
            GameLink.runtimeUi = null
            GameLink.releaseControls()
            GameLink.bottomShouldRun = false
        }
        val retiring = roomSession
        val accessRetiring=guestAccess;guestAccess=null
        roomSession=null;roomConnection=null
        val hostRetiring=hostSession;hostSession=null
        if(hostRetiring!=null)hostRetiring.closeAsync().whenComplete {_,error->if(error==null)reportRuntimeRetirement()}
        else if (retiring == null) {runCatching {accessRetiring?.close()};reportRuntimeRetirement()}
        else retiring.closeAsync().whenComplete { _, error ->
            runCatching {accessRetiring?.close()}
            // A failed retirement keeps the native reservation unavailable.
            if (error == null) reportRuntimeRetirement() else awaitLostSave(retiring)
        }
        super.onDestroy(); audioRunning=false
        setRoomWifi(false)
    }

    private fun localCartridge(root:File): (() -> InputStream)? {
        val uri=intent?.getStringExtra(DsHleRuntime.EXTRA_ROM)?.let(android.net.Uri::parse) ?: return null
        // Older guests left a second copy outside the round's assets.
        Files.deleteIfExists(File(root,"local-rom.nds").toPath())
        return { checkNotNull(contentResolver.openInputStream(uri)) { "asset-local-rom-required" } }
    }

    private fun handleGuestIntent(intent: android.content.Intent?) {
        if (joining || roomSession != null || hostSession != null) return
        val request = GuestRequest.parse(intent?.getStringExtra(DsHleRuntime.EXTRA_ROOM),
            intent?.getStringExtra(DsHleRuntime.EXTRA_NAME)) ?: return
        playerName=request.playerName
        roomCode=request.roomCode
        gameUi.preparing(getString(R.string.hle_room_joining))
        ui.post { if (!isFinishing && !isDestroyed) onJoinPressed() }
    }

    private fun onJoinPressed() {
        if (joining) return
        val name = playerName.trim()
        val code = RoomCode.parse(roomCode)
        if (name.isEmpty()) { gameUi.message = "Entrez votre nom."; return }
        if (code == null) { gameUi.message = "Entrez le code de quatre caractères partagé par l’hôte."; return }
        joinRoom(name, code)
    }

    private fun joinRoom(name: String, code: String) = joinSingleOwner(name, code)

    private fun reportRuntimeRetirement():Boolean = synchronized(retirementLock) {
        // finish() schedules onDestroy later. Once this Activity released its
        // owner, that later callback must not clear a newly opened round.
        if(!retirementReported)retirementReported=DsHleRuntime.retired(appCloser)
        retirementReported
    }

    private fun closeFromApplication() {
        if(isFinishing||isDestroyed)return
        applicationCloseRequested=true
        gameUi.update { it.copy(choosingSave = false) }
        if(hostSession!=null){retireHost(R.string.hle_room_closing);return}
        if(roomSession==null){finish();return}
        retireSingleOwner(getString(R.string.hle_room_closing))
    }

    private fun startHost(registration:DsHleRuntime.HostRegistration) {
        val request=registration.request
        playerName=request.playerName;roomCode=request.roomCode
        gameUi.actionEnabled=false
        val root=File(cacheDir.canonicalFile,"gold-hle-rounds").apply {mkdirs()}
        lateinit var session:RoomHostSession
        session=RoomHostSession(this,registration,root,onStatus={text,ready,preparing->runOnUiThread {
            if(hostSession===session&&!isDestroyed){
                gameUi.update { it.copy(message = text, preparing = preparing, actionEnabled = ready && !hostStarting && !roomRetiring) }
            }
        }},onReady={seat,abort->
            val attached=java.util.concurrent.CompletableFuture<Unit>()
            runOnUiThread {
                try {
                    check(hostSession===session&&!isDestroyed&&!attached.isCancelled)
                    dsView.onError={runOnUiThread {if(hostSession===session)retireHost(R.string.hle_room_connection_lost)}}
                    singleOwnerSeat=seat;gameUi.lobbyVisible=false
                    gameUi.performance="P$seat";startRoomOutput(session.usesMpdsCartridge());wantDualScreen=true;applyDisplayMode()
                    attached.complete(Unit)
                }catch(e:Exception){attached.completeExceptionally(e)}
            }
            try{attached.get(10,java.util.concurrent.TimeUnit.SECONDS)}
            catch(e:Exception){attached.cancel(false);runCatching {abort()};stopRoomOutput();throw e}
            java.io.Closeable {
                stopRoomOutput()
                runOnUiThread {if(hostSession===session&&!isDestroyed){wantDualScreen=false;applyDisplayMode();gameUi.lobbyVisible=true}}
            }
        }, onPlayers = { players -> runOnUiThread {
            if (!isDestroyed) gameUi.update { it.copy(players = players) }
        } })
        hostSession=session
        // Internal prepare/network/game failures retire the host themselves.
        // Observe their result as well as an explicit Quit, before work starts.
        session.onTermination {error->runOnUiThread {
            if(hostSession===session&&!isDestroyed) {
                roomRetiring=true;gameUi.actionEnabled=false
                if(error==null&&reportRuntimeRetirement()) {
                    hostSession=null
                    finish()
                } else {
                    gameUi.lobbyVisible=true
                    gameUi.message=getString(R.string.hle_room_close_failed)
                }
            }
        }}
        session.open()
    }
    private fun retireHost(message: Int) {
        val retiring=hostSession ?: return
        if(roomRetiring)return
        roomRetiring=true
        dsView.stopEmu();audioRunning=false
        gameUi.update { it.copy(actionEnabled = false, choosingSave = false, lobbyVisible = true, awaitingFrame = false, preparing = false, message = getString(message)) }
        retiring.closeAsync()
    }

    private fun joinSingleOwner(name:String,code:String) {
        try { RoomDirectory.name(name) } catch(_:Exception) {
            gameUi.message="Nom invalide : utilisez 1 à 10 caractères.";return
        }
        GameLink.notices.reset()
        joining=true;gameUi.actionEnabled=false;
        gameUi.preparing(getString(R.string.hle_room_joining))
        // Android may expose its own app storage through a user-directory
        // alias in the app's mount namespace. Resolve ONLY this trusted
        // Context-owned base, before creating any incoming files. Native
        // admission still rejects links in the round and its asset paths.
        val root=File(cacheDir.canonicalFile,"gold-hle-rounds").apply { mkdirs() }
        lateinit var session:RoomGuestSession
        fun show(message:String) { runOnUiThread {
            if(roomSession===session && !isDestroyed) {
                gameUi.preparing(message)
            }
        } }
        fun disconnected(player:RoomDirectory.Player) { runOnUiThread {
            if(roomSession===session && !isDestroyed) {
                GameLink.notices.disconnected(player)
            }
        } }
        val directory=guestAccess?.let(::privateGuestDirectory) ?: RoomDirectory()
        session=RoomGuestSession(directory=directory,startRound={ round ->
            GameLink.notices.reset()
            val connected=java.util.concurrent.CompletableFuture<RoomGuestConnection>()
            lateinit var connection:RoomGuestConnection
            connection=RoomGuestConnection.open(round,name,startGame={ request ->
                val admitted=request.admitted.room
                guestAccess?.validateLaunch(admitted["romSha256"] as String,
                    admitted["guestBoot"] as? String ?: "cartridge",admitted["sdkAdapter"] as? String ?: "auto",
                    RoomInvitation.number(admitted["players"]).toInt())
                RoomNativeGame.start(applicationContext,round,request,root,localRom=localCartridge(root),progress={ phase ->
                    show(when(phase) {
                        "cartridge" -> getString(R.string.hle_room_checking)
                        "preparation" -> getString(R.string.hle_room_preparing)
                        "waiting-for-host" -> getString(R.string.hle_room_waiting_host)
                        "starting" -> getString(R.string.hle_room_starting)
                        else -> getString(R.string.hle_room_playing)
                    })
                },onReady={ seat,abortStartup ->
                    val ready=java.util.concurrent.CompletableFuture<Unit>()
                    runOnUiThread {
                        try {
                            check(!ready.isCancelled && roomSession===session && !isDestroyed);request.checkCurrent()
                            dsView.onError={ runOnUiThread {
                                if(roomSession===session && !isDestroyed && !request.stopping && request.admitted.isCurrent())
                                    retireSingleOwner("La partie s’est interrompue. Rejoignez le salon pour réessayer.")
                            } }
                            singleOwnerSeat=seat;gameUi.lobbyVisible=false
                            gameUi.performance="P$seat";startRoomOutput((admitted["romSha256"] as? String) in RoomHlePolicy.MPDS_CARTRIDGES)
                            wantDualScreen=true;applyDisplayMode();ready.complete(Unit)
                        } catch(e:Exception) { ready.completeExceptionally(e) }
                    }
                    try { ready.get(10,java.util.concurrent.TimeUnit.SECONDS) }
                    catch(e:Exception) {
                        ready.cancel(false)
                        // Rendering may already be inside a network-blocked frame.
                        // Release that wait before joining the renderer/audio.
                        runCatching { abortStartup() }
                        stopRoomOutput();throw e
                    }
                    java.io.Closeable {
                        stopRoomOutput()
                        runOnUiThread {
                            if(roomSession===session && !isDestroyed) {
                                wantDualScreen=false
                                gameUi.lobbyVisible=true;gameUi.performance=""
                                gameUi.message=getString(R.string.hle_room_waiting_host)
                            }
                        }
                    }
                })
            },validateSave={ game,bytes -> RoomLobbySavePolicy.validateSize(bytes.size,game) },
                onChange={ status -> connected.thenAccept { currentConnection -> runOnUiThread {
                    if(roomSession===session && !isDestroyed) {
                        GameLink.notices.diagnostic(status.playerDiagnostic,status.roster)
                        gameUi.update { it.copy(players = status.roster.map { player -> DsRuntimePlayer(player.seat, player.name, player.connected) }) }
                        if(status.phase=="waiting")gameUi.preparing(getString(R.string.hle_room_waiting_host))
                        if(status.saveRequested && (savePromptConnection!==currentConnection || savePromptGeneration!=status.generation)) {
                            savePromptGeneration=status.generation;savePromptConnection=currentConnection
                            promptSave(currentConnection)
                        }
                    }
                } } },onDisconnected=::disconnected,onError={ code -> runOnUiThread {
                    android.util.Log.w("Emufii-room", "Inner session failed: $code")
                    if(roomSession===session)retireSingleOwner(getString(R.string.hle_room_connection_lost))
                } },authorityCheckpoints=BuildConfig.AUTHORITY_CHECKPOINTS)
            connected.complete(connection)
            runOnUiThread { if(roomSession===session)roomConnection=connection }
            connection
        },onSnapshot={ snapshot ->
            if(snapshot.phase==RoomDirectory.Phase.WAITING) {
                show(getString(R.string.hle_room_waiting_host))
                runOnUiThread { if(roomSession===session && !isDestroyed && !roomRetiring) {
                    showJoinedLobby(snapshot)
                    gameUi.actionEnabled=true
                } }
            }
        },onDisconnected=::disconnected,onError={ code ->
            runOnUiThread { if(roomSession===session) {
                if(guestAccess!=null && code=="application_round_retired")closeFromApplication()
                else retireSingleOwner(getString(R.string.hle_room_connection_lost))
            } }
        })
        roomSession=session;session.join(code,name)
    }

    private fun awaitLostSave(session: RoomGuestSession) {
        session.afterLostSave {
            ui.post {
                if (!isDestroyed && !isFinishing && !applicationCloseRequested) {
                    gameUi.message=getString(R.string.hle_room_save_unconfirmed)
                    roomRetiring=false
                    gameUi.actionEnabled=true
                } else if (reportRuntimeRetirement()) {
                    if (!isDestroyed && !isFinishing) {
                        toast(getString(R.string.hle_room_save_unconfirmed))
                        finish()
                    }
                }
            }
        }
    }

    private fun retireSingleOwner(message:String) {
        val session=roomSession ?: return
        if(roomRetiring)return
        roomRetiring=true
        gameUi.update { it.copy(actionEnabled = false, choosingSave = false) }
        dsView.stopEmu();audioRunning=false
        gameUi.lobbyVisible=true;gameUi.message=getString(R.string.hle_room_closing)
        session.closeAsync().whenComplete { _,error -> runOnUiThread {
            if(roomSession===session && !isDestroyed) {
                roomSession=null;roomConnection=null;pendingSave=null;savePromptConnection=null
                wantDualScreen=false
                if(error==null) {
                    roomRetiring=false
                    if(applicationCloseRequested){reportRuntimeRetirement();finish()} else resetLobby(message)
                }
                else {
                    gameUi.message=getString(R.string.hle_room_close_failed)
                    gameUi.actionEnabled=false
                    awaitLostSave(session)
                }
            }
        } }
    }

    private var pendingSave:RoomGuestConnection?=null
    private fun refreshSavedCartridges() {
        lifecycleScope.launch {
            val saves = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                File(filesDir, "gold-hle/saves").listFiles().orEmpty()
                    .filter { it.isFile && it.extension == "sav" }
                    .map { DsCartridgeSave(it.name, it.lastModified(), it.length()) }
                    .sortedByDescending { it.modified }
            }
            gameUi.update { it.copy(saves = saves) }
        }
    }

    private fun exportSave(action: DsRuntimeAction.ExportSave) {
        if (gameUi.state.value.saves.none { it.name == action.name }) return
        val directory = File(filesDir, "gold-hle/saves")
        Thread {
            val success = runCatching {
                val source = File(directory, action.name).canonicalFile
                check(source.parentFile == directory.canonicalFile && source.isFile)
                source.inputStream().use { input ->
                    checkNotNull(contentResolver.openOutputStream(action.destination, "w")).use { output -> input.copyTo(output) }
                }
            }.isSuccess
            runOnUiThread { toast(if(success)"Sauvegarde exportée." else "Export impossible. La copie interne est conservée.") }
        }.start()
    }

    private fun promptSave(connection:RoomGuestConnection) {
        if (roomRetiring) return
        pendingSave = connection
        gameUi.update { it.copy(choosingSave = true) }
    }
    /** P1 brings its own progress too: same choice as a guest, answered before the round starts. */
    private var pendingHostSave:RoomHostSession?=null
    private fun promptHostSave(host:RoomHostSession) {
        if (roomRetiring) return
        pendingHostSave = host
        gameUi.update { it.copy(choosingSave = true) }
    }

    private fun selectSave(fromFile: Boolean) {
        if (roomRetiring || !gameUi.state.value.choosingSave) return
        val host = pendingHostSave?.takeIf { it === hostSession }
        val guest = pendingSave?.takeIf { it === roomConnection }
        if (host == null && guest == null) return
        gameUi.update { it.copy(choosingSave = false, preparing = false, message = getString(R.string.hle_room_selecting_saves)) }
        if (host != null) {
            if (fromFile) hostSavePicker.launch(arrayOf("*/*"))
            else {
                pendingHostSave = null
                host.start(null)
            }
        } else if (guest != null) {
            if (fromFile) savePicker.launch(arrayOf("*/*"))
            else {
                pendingSave = null
                guest.lobby.submitSave(null).whenComplete { _, error ->
                    if (error != null) runOnUiThread {
                        if (!isDestroyed && roomConnection === guest) promptSave(guest)
                    }
                }
            }
        }
    }
    private val hostSavePicker=registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val host=pendingHostSave;pendingHostSave=null
        if(host!=null && uri!=null)Thread {
            var bytes:ByteArray?=null
            try {
                bytes=contentResolver.openInputStream(uri)!!.use { input ->
                    val output=java.io.ByteArrayOutputStream();val buffer=ByteArray(65536)
                    while(true) { val n=input.read(buffer);if(n<0)break
                        require(output.size().toLong()+n<=67108864);output.write(buffer,0,n) }
                    output.toByteArray()
                }
                RoomLobbySavePolicy.validateSize(bytes.size,"experimental")
                val chosen=bytes
                runOnUiThread { try { if(!isDestroyed && !roomRetiring && hostSession===host)host.start(chosen) } finally { chosen.fill(0) } }
            } catch(_:Exception) { runOnUiThread {
                if(!isDestroyed && !roomRetiring && hostSession===host) { toast(getString(R.string.hle_room_save_failed));promptHostSave(host) }
            } }
        }.start()
        else if(host!=null && !isDestroyed && hostSession===host)promptHostSave(host)
    }
    private val savePicker=registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val connection=pendingSave;pendingSave=null
        if(connection!=null && uri!=null)Thread {
            var bytes:ByteArray?=null
            try {
                bytes=contentResolver.openInputStream(uri)!!.use { input ->
                    val output=java.io.ByteArrayOutputStream();val buffer=ByteArray(65536)
                    while(true) { val n=input.read(buffer);if(n<0)break
                        require(output.size().toLong()+n<=67108864);output.write(buffer,0,n) }
                    output.toByteArray()
                }
                connection.lobby.submitSave(bytes).get(10,java.util.concurrent.TimeUnit.SECONDS)
            } catch(_:Exception) { runOnUiThread {
                if(!isDestroyed && !roomRetiring && roomConnection===connection) {
                    toast(getString(R.string.hle_room_save_failed));promptSave(connection)
                }
            } } finally { bytes?.fill(0) }
        }.start()
        else if(connection!=null && !isDestroyed && roomConnection===connection)promptSave(connection)
    }

    private fun showJoinedLobby(snapshot: RoomDirectory.Snapshot) {
        gameUi.update {
            it.copy(playerSeat = snapshot.seat, players = snapshot.roster.map { player ->
                DsRuntimePlayer(player.seat, player.name, player.connected)
            })
        }
    }

    private fun resetLobby(msg: String) {
        joining = false
        gameUi.actionEnabled = true
        gameUi.lobbyVisible = true
        gameUi.message = msg
    }

    private fun toggleMicrophone() {
        if (micRequested || micJob != null) return stopMicrophone()
        val state = gameUi.state.value
        if (state.lobbyVisible || state.awaitingFrame || !state.menuOpen) return
        micRequested = true
        gameUi.update { it.copy(microphone = DsMicState.Starting) }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startMicrophone()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startMicrophone() {
        if (!micResumed) return
        val state = gameUi.state.value
        if (state.lobbyVisible || state.awaitingFrame || isFinishing) return stopMicrophone()
        micRequested = false
        val frames = MicFrames()
        micJob = lifecycleScope.launch {
            val owner = coroutineContext[Job]
            try {
                recordDsMicrophone(this@HleGameActivity, frames) {
                    if (micJob === owner) {
                        dsView.microphone = frames
                        gameUi.update { it.copy(microphone = DsMicState.Active) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (micJob === owner) {
                    stopMicrophone(if (failure is SecurityException) DsMicState.Denied else DsMicState.Unavailable)
                }
            }
        }
    }

    private fun stopMicrophone(state: DsMicState = DsMicState.Off) {
        micRequested = false
        if (::dsView.isInitialized) dsView.microphone = null
        micJob?.cancel()
        micJob = null
        gameUi.update { it.copy(microphone = state) }
    }

    private fun performAction(action: DsRuntimeAction) {
        when (action) {
            DsRuntimeAction.Main -> {
                if (!gameUi.actionEnabled || gameUi.state.value.choosingSave || roomRetiring) return
                val host = hostSession
                if (host != null) {
                    if (hostStarting) return
                    hostStarting = true
                    gameUi.actionEnabled = false
                    if (host.asksPlayerSaves()) promptHostSave(host) else host.start()
                } else closeFromApplication()
            }
            DsRuntimeAction.Menu -> {
                GameLink.releaseTouchControls()
                gameUi.update { it.copy(menuOpen = !it.menuOpen) }
            }
            DsRuntimeAction.Microphone -> toggleMicrophone()
            DsRuntimeAction.SavedGames -> refreshSavedCartridges()
            is DsRuntimeAction.ExportSave -> exportSave(action)
            DsRuntimeAction.ChooseSave -> selectSave(fromFile = true)
            DsRuntimeAction.SkipSave -> selectSave(fromFile = false)
            DsRuntimeAction.ReturnToRoom -> closeFromApplication()
        }
    }

    private fun pressButton(bit: Int, down: Boolean) {
        if (gameUi.lobbyVisible || gameUi.state.value.awaitingFrame || gameUi.state.value.menuOpen) return
        GameLink.overlay = if (down) GameLink.overlay or bit else GameLink.overlay and bit.inv()
    }

    @Synchronized private fun setRoomWifi(active: Boolean) {
        if (active && wifiLock == null) {
            val manager = applicationContext.getSystemService(WifiManager::class.java) ?: return
            wifiLock = runCatching {
                manager.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "emufii:mpds-room").apply { acquire() }
            }.getOrNull()
        } else if (!active) {
            wifiLock?.let { runCatching { it.release() } }
            wifiLock = null
        }
    }

    private fun startRoomOutput(mpdsCartridge: Boolean) {
        setRoomWifi(true)
        dsView.startEmu {
            gameUi.update { it.copy(awaitingFrame = false) }
        }
        startAudio(mpdsCartridge)
    }

    private fun stopRoomOutput() {
        setRoomWifi(false)
        dsView.stopEmuAndDrain()
        stopAudio()
    }

    // Audio: a dedicated thread pulls MY seat's SPU samples from the core ring into a streaming AudioTrack.
    private fun startAudio(mpdsCartridge: Boolean) {
        if (audioRunning) return
        val manager = getSystemService(AudioManager::class.java)
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener({ change ->
                audioGain = when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> 1f
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> 0.2f
                    else -> 0f
                }
                android.util.Log.i("MPDS-audio", "focus=$change gain=$audioGain")
            }, ui).build()
        audioFocus = request
        val focusResult = manager.requestAudioFocus(request)
        audioGain = if (focusResult == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) 1f else 0f
        android.util.Log.i("MPDS-audio", "focus-request=$focusResult")
        audioRunning = true
        audioThread = Thread {
            var track: AudioTrack? = null
            try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val rate = 32823   // melonDS SPU output rate (Hz); AudioTrack resamples to the device rate
            val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val output = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(maxOf(minBuf, 16384))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)   // minSdk 26: faster path, smaller buffer
                .build()
            track = output
            if (mpdsCartridge) {
                val current = output.bufferSizeInFrames
                if (current > 1096) output.setBufferSizeInFrames(1096)
                android.util.Log.i("MPDS-audio", "room buffer=${output.bufferSizeInFrames} frames, capacity=${output.bufferCapacityInFrames}")
            }
            output.setVolume(audioGain)
            output.play()
            var appliedGain = audioGain
            val buf = ShortArray(1024 * 2)
            var acc = 0L; var peak = 0; var lastLog = System.nanoTime()
            while (audioRunning) {
                val pairs = if (BuildConfig.SINGLE_OWNER) RoomEngine.nativeReadSingleOwnerAudio(buf, 1024)
                    else NativeBridge.nativeReadAudio(buf, 1024)
                val gain = audioGain
                if (gain != appliedGain) { output.setVolume(gain); appliedGain = gain }
                if (pairs > 0) {
                    for (i in 0 until pairs * 2) peak = maxOf(peak, kotlin.math.abs(buf[i].toInt()))
                    var offset = 0
                    while (audioRunning && offset < pairs * 2) {
                        val written = output.write(buf, offset, pairs * 2 - offset)
                        check(written > 0) { "audio-write-$written" }
                        offset += written
                    }
                    acc += offset / 2
                } else Thread.sleep(3)
                val now = System.nanoTime()
                if (now - lastLog >= 1_000_000_000L) { android.util.Log.i("MPDS-audio", "wrote $acc pairs/s (rate=$rate) peak=$peak gain=$audioGain"); acc = 0; peak = 0; lastLog = now }
            }
            } catch (error:Exception) {
                android.util.Log.e("MPDS-audio", "audio output failed", error)
                audioRunning=false
            } finally {
                try { track?.stop() } catch (_: Exception) {}
                track?.release()
                manager.abandonAudioFocusRequest(request)
            }
        }.also { it.start() }
    }
    private fun stopAudio() {
        audioRunning = false
        val thread=audioThread;thread?.join(3000)
        check(thread?.isAlive!=true) { "audio-retirement-timeout" }
        audioThread=null
        audioFocus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        audioFocus=null; audioGain=0f
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ---- DUAL-SCREEN (AYN Thor-class clamshells): DS top screen on THIS panel, DS bottom + touch on the lower panel ----
    // The user's Thor runs the iiSU launcher + AYN Dual Screen Assistant, which own the lower panel and keep it OUT of
    // the presentation-display category (so a Presentation never attaches). We instead LAUNCH our own activity directly
    // onto that display by ID (ActivityOptions.setLaunchDisplayId) -- this force-takes the panel regardless of iiSU and
    // wakes it (confirmed: other native dual-screen emulators light this panel on this device).
    private companion object {
        val EXCLUDED_DISPLAYS = listOf("HiddenDisplay", "WebRTC_ScreenCapture")
    }

    /** The real second display, or null on a single-screen phone (S23 etc. -> stays portrait). ALL categories: iiSU
     *  keeps the panel out of the PRESENTATION list, so we can't filter by that -- pick any non-default real display. */
    private fun secondaryDisplay(): Display? {
        val cur = windowManager.defaultDisplay?.displayId ?: 0
        return getSystemService(DisplayManager::class.java)
            ?.displays
            ?.firstOrNull { display ->
                display.displayId != cur && display.name !in EXCLUDED_DISPLAYS && display.isValid &&
                    display.state == Display.STATE_ON && (runCatching {
                        Display::class.java.getMethod("getType").invoke(display) as Int == 1
                    }.getOrDefault(android.os.Build.MANUFACTURER.equals("AYN", ignoreCase = true)) ||
                        VirtualPanel.accepts(display, BuildConfig.DEBUG))
            }
    }

    private fun applyDisplayMode() {
        if (!::controls.isInitialized || isFinishing) return
        val sd = if (DsHleRuntime.useSecondScreen(this)) secondaryDisplay() else null
        requestedOrientation = if (sd != null) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        if (sd != null) {
            if ((wantDualScreen || BuildConfig.SINGLE_OWNER) && !dualScreenActive) launchBottomScreen(sd)
        } else if (dualScreenActive) {
            GameLink.bottomShouldRun = false
            dualScreenActive = false
            controls.panelWindow.value = null
        }
    }

    private fun launchBottomScreen(sd: Display) {
        try {
            dualScreenActive = true
            GameLink.bottomShouldRun = true
            val opts = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(sd.displayId)
            val intent = android.content.Intent(this, BottomScreenActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            startActivity(intent, opts.toBundle())
            android.util.Log.i("MPDS-life", "bottom panel: launched activity on display ${sd.displayId} '${sd.name}'")
        } catch (e: Exception) {
            dualScreenActive = false
            GameLink.bottomShouldRun = false
            android.util.Log.w("MPDS-life", "bottom panel launch failed", e)
        }
    }

    // adb-tunable landscape direction, in case SCREEN_ORIENTATION_LANDSCAPE faces the wrong way on this panel:
    //   adb shell am start -n com.mpds.online/.MainActivity --ei toporient <0=landscape|1=reverse|2=user|3=sensor>
    private fun orientationConst(i: Int) = when (i) {
        1 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        2 -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        3 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (gameUi.lobbyVisible) return DsHleRuntime.dispatchUiKey(this, event) || super.dispatchKeyEvent(event)
        return GameLink.dispatchPadKey(event) || super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean =
        (!gameUi.lobbyVisible && GameLink.dispatchPadMotion(event)) || super.dispatchGenericMotionEvent(event)
}
