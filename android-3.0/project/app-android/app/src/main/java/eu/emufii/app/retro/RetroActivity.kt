package eu.emufii.app.retro

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import eu.emufii.app.BuildConfig
import eu.emufii.app.R
import eu.emufii.app.compat.CompatCheck
import eu.emufii.app.ds.TouchControl
import eu.emufii.app.ds.touchPad
import eu.emufii.app.library.Console
import eu.emufii.app.psp.HOST_SENTINEL
import eu.emufii.app.session.RomRef
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.components.Question
import eu.emufii.app.ui.components.QuestionHost
import eu.emufii.app.ui.sky.SkyButtonKind
import eu.emufii.video.EXTRA_VIDEO_GAME
import eu.emufii.video.FrameGeneration
import eu.emufii.video.GameVideoSurface
import eu.emufii.video.VideoPreferences
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import android.provider.OpenableColumns
import java.security.MessageDigest
import java.security.DigestInputStream
import eu.emufii.app.retro.companion.CompanionDisplay

/**
 * The game screen of a built-in console. Its own Activity: the pad goes to the game whole, and the
 * shell's navigation never sees it. Alone, host or guest, as [launchIntent] said; it refuses rather
 * than start a session it could not configure.
 */
class RetroActivity : ComponentActivity() {

    private var engine: RetroEngine? = null
    private var linkPlay by mutableStateOf<LinkPlay?>(null)
    private var menuOpen by mutableStateOf(false)
    private var linkMode: LinkMode? = null
    private val questions by lazy { QuestionHost(this) }
    private var askingFresh = false
    private lateinit var system: RetroSystem
    private lateinit var surface: GameVideoSurface
    private var frameGeneration = false
    private lateinit var status: TextView
    private val ticker = Handler(Looper.getMainLooper())
    private var keys = 0
    private var hat = 0
    private var stick = 0
    private var isGuest = false
    private val axes = FloatArray(6)
    private val loading = Executors.newSingleThreadExecutor()
    private val destroyed = AtomicBoolean(false)
    private val surfaceReady = CountDownLatch(1)
    private var touchPointer: WiiPointer.Position? = null
    private var galaxyTrackpadHeld = false
    private var galaxyIrPosition: DolphinPad.IrPosition? = null
    private var touchId = MotionEvent.INVALID_POINTER_ID
    private var touchButtons = 0
    private var touchStick: Offset? = null
    private var touchSecondary = 0
    private var touchDownAt = 0L
    private val releaseTouch = Runnable { touchButtons = 0; pushPad() }
    private val shake = WiiShake()
    private val updateShake = Runnable { pushPad() }
    private var companionDisplay: CompanionDisplay? = null
    private var companionResources: File? = null
    private var companionProfile = 0
    private var companionMessage: String? = null
    private lateinit var companionButton: TextView

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(SettingsStore.legacyLocaleContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val console = runCatching { Console.valueOf(intent.getStringExtra(EXTRA_CONSOLE)!!) }.getOrNull()
        val found = console?.let(RetroSystem::of)
        val hasControls = found?.console?.touchPad != null
        val videoGame = intent.getStringExtra(EXTRA_VIDEO_GAME)
        val videoPreferences = VideoPreferences(this)
        val video = videoPreferences.read(console?.name, videoGame)
        frameGeneration = found == RetroSystem.N64 && (intent.getStringExtra(EXTRA_MODE) ?: MODE_SOLO) == MODE_SOLO &&
            videoPreferences.frameGeneration(console?.name, videoGame) == FrameGeneration.X2
        surface = GameVideoSurface(this, video = video)
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            setShadowLayer(6f, 0f, 0f, Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
        }
        val root = object : FrameLayout(this) {
            override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                super.onLayout(changed, l, t, r, b)
                if (!hasControls) fitSurface(r - l, b - t)
            }
        }
        root.setBackgroundColor(video.border.matte ?: Color.BLACK)
        val statusLayout = FrameLayout.LayoutParams(-1, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = (24 * resources.displayMetrics.density).toInt()
        }
        if (found != null && hasControls) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            onBackPressedDispatcher.addCallback(this) { leaveGame() }
            val display = FrameLayout(this).apply {
                addView(surface)
                addView(status, statusLayout)
            }
            root.addView(ComposeView(this).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    RetroPlayer(found, display, linkPlay != null, menuOpen,
                        ::showMenu, ::leaveGame, ::moveStick, matte = video.border.matte, button = ::touchButton)
                }
            })
        } else {
            root.addView(surface, FrameLayout.LayoutParams(0, 0))
            root.addView(status, statusLayout)
        }
        if (BuildConfig.WIIDS_COMPANION) {
            companionButton = TextView(this).apply {
                text = getString(R.string.wiids_companion)
                setTextColor(Color.WHITE)
                setShadowLayer(6f, 0f, 0f, Color.BLACK)
                setPadding(24, 20, 24, 20)
                visibility = View.GONE
                setOnClickListener { companionDisplay?.showOnMain() }
            }
            root.addView(companionButton, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.RIGHT))
        }
        root.addView(questions.view)
        setContentView(root)
        // After setContentView: before it the decor view has no insets controller to hide the bars with.
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        if (found == null) return refuse(getString(R.string.retro_unknown_console))
        system = found
        if (BuildConfig.WIIDS_COMPANION && system.dolphin) {
            companionDisplay = CompanionDisplay(this, intent.getIntExtra(EXTRA_SEAT, 1), surface.directSurface, ::trackGalaxyPointer)
        }
        if (system == RetroSystem.WII) surface.setOnTouchListener { _, event -> pointWii(event) }
        status.text = getString(R.string.retro_loading)
        val room = intent.getStringExtra(EXTRA_LINK_ROOM)
        if (room != null) {
            loading.execute {
                CompatCheck.warm(this)
                val link = LinkRoom.read(room, system.console, CompatCheck.warmed())
                runOnUiThread {
                    if (!destroyed.get() && !isFinishing) startLink(link)
                }
            }
        } else startStandard()
    }

    private fun startLink(room: LinkRoom?) {
        val mode = intent.getStringExtra(EXTRA_MODE)
        val host = mode == MODE_HOST
        val code = intent.getStringExtra(EXTRA_CODE)
        val expected = if (host) room?.host else room?.guest
        if (room == null || (!host && mode != MODE_GUEST) || code.isNullOrBlank() ||
            intent.getIntExtra(EXTRA_SEATS, 1) != 2 || intent.getIntExtra(EXTRA_SEAT, 0) != (if (host) 1 else 2) ||
            expected?.id != intent.getStringExtra(EXTRA_PRODUCT_CODE)) {
            return refuse(getString(R.string.link_session_unavailable))
        }
        linkMode = room.mode
        if (room.mode == LinkMode.SINGLE) return chooseBios()
        if (room.mode == LinkMode.WIRELESS) return startStandard()
        val play = LinkPlay(this, surface, status, questions, system.console, room, code, host,
            intent.getStringExtra(EXTRA_FILENAME), intent.getStringExtra(EXTRA_LINK_PARTNER)?.let(Uri::parse),
            intent.getStringExtra(EXTRA_LINK_PARTNER_NAME), intent.getStringExtra(EXTRA_LINK_SUBNET))
        linkPlay = play
        play.start()
    }

    private fun chooseBios(invalid: Boolean = false) {
        val message = if (invalid) R.string.link_invalid_bios else R.string.link_single_info
        questions.ask(Question(getString(R.string.link_single), getString(message), listOf(
            Question.Answer(getString(android.R.string.cancel), run = ::finish),
            Question.Answer(getString(R.string.link_pick_bios), SkyButtonKind.Primary) {
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                runCatching { startActivityForResult(pick, PICK_LINK_BIOS) }
                    .onFailure { refuse(getString(R.string.link_invalid_bios)) }
            },
        ), onBack = ::finish))
    }

    private fun readBios(uri: Uri) {
        loading.execute {
            val bios = runCatching { LinkFiles(this, system.console).read(uri, LinkFirmware::read) }.getOrNull()
            runOnUiThread {
                if (destroyed.get() || isFinishing) bios?.fill(0)
                else if (bios == null) chooseBios(invalid = true)
                else startStandard(bios)
            }
        }
    }

    private fun startStandard(gbaBios: ByteArray? = null) {
        loading.execute {
            val opened = runCatching {
                if (system.dolphin) surfaceReady.await()
                check(!destroyed.get()) { getString(R.string.retro_surface_unavailable) }
                startEngine(gbaBios)
            }
            gbaBios?.fill(0)
            if (destroyed.get()) {
                opened.getOrNull()?.close()
                return@execute
            }
            runOnUiThread {
                if (destroyed.get()) opened.getOrNull()?.close()
                else opened.fold(
                    onSuccess = { ready ->
                        engine = ready
                        if (frameGeneration) ready.setFrameGenerationPaused(
                            !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                        )
                        if (BuildConfig.WIIDS_COMPANION) {
                            companionDisplay?.ready(ready, companionResources, companionProfile, companionMessage)
                            companionButton.visibility = if (companionProfile != 0 || companionMessage != null) View.VISIBLE else View.GONE
                        }
                        surface.surface?.takeIf { it.isValid }?.let(ready::setSurface)
                        pushPad()
                    },
                    onFailure = { refuse(it.message ?: it.javaClass.simpleName) },
                )
            }
        }

        surface.listen(object : GameVideoSurface.Listener {
            override fun created(surface: Surface) {
                surfaceReady.countDown()
                engine?.setSurface(surface)
            }
            override fun changed(surface: Surface) {
                engine?.setSurface(surface)
            }
            override fun destroyed() { engine?.setSurface(null) }
        })
        ticker.post(object : Runnable {
            override fun run() {
                showStatus()
                ticker.postDelayed(this, 250)
            }
        })
    }

    private fun startEngine(gbaBios: ByteArray?): RetroEngine {
        val uri = intent.data ?: error(getString(R.string.retro_no_rom))
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_SOLO
        val seats = intent.getIntExtra(EXTRA_SEATS, 1)
        val seat = intent.getIntExtra(EXTRA_SEAT, 1)
        val code = intent.getStringExtra(EXTRA_CODE)
        isGuest = mode == MODE_GUEST
        val link = system.console.usesGameLink
        if (link || (system.console.usesBlastEm && mode != MODE_SOLO)) {
            require(mode != MODE_SOLO && seats == 2) { getString(R.string.retro_two_players) }
        }
        require(mode in setOf(MODE_SOLO, MODE_HOST, MODE_GUEST) && seats in 1..4 &&
            (mode == MODE_SOLO || (!code.isNullOrBlank() && seat in 1..seats))) {
            getString(R.string.retro_no_seat)
        }
        val classicOnline = !system.dolphin && mode != MODE_SOLO
        val base = "retro/${system.name.lowercase()}"
        val root = when {
            classicOnline -> File(cacheDir, base)
            mode != MODE_SOLO -> File(cacheDir, "$base/${code?.let(RetroSystem::sessionId)}")
            else -> File(filesDir, base)
        }
        root.mkdirs()
        val systemDir = if (system.dolphin) File(filesDir, "retro/dolphin-system").apply {
            mkdirs()
            prepareDolphinSys(this@RetroActivity, this)
        } else null
        val ext = if (system.dolphin) discExtension(uri) else system.console.extensions.first()
        val rom = File.createTempFile("retro-rom-", ".$ext", cacheDir)
        val crc = CRC32()
        val sha256 = MessageDigest.getInstance("SHA-256")
        runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                val name = intent.getStringExtra(EXTRA_FILENAME) ?: uri.lastPathSegment.orEmpty()
                if (link) {
                    val product = rom.outputStream().use { output ->
                        LinkCartridge.read(input, system.console, name, cacheDir, output, crc)
                    }
                    CompatCheck.warm(this)
                    require(product == intent.getStringExtra(EXTRA_PRODUCT_CODE)) {
                        getString(R.string.retro_link_start)
                    }
                    require(linkMode != null || CompatCheck.warmed().supportsStandardLink(system.console, product)) {
                        getString(R.string.retro_link_unknown)
                    }
                    return@use
                }
                val cartridge = if (system.console.usesBlastEm) {
                    SegaCartridge.read(input, system.console, name, cacheDir)?.inputStream()
                        ?: error(getString(R.string.retro_no_rom))
                } else input
                CheckedInputStream(DigestInputStream(cartridge, sha256), crc).use { checked ->
                    rom.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            check(!destroyed.get()) { getString(R.string.retro_surface_unavailable) }
                            val count = checked.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
            } ?: error(getString(R.string.retro_no_rom))
        }.getOrElse { rom.delete(); throw it }
        val identity = when {
            system.dolphin -> "%08X".format(crc.value)
            system == RetroSystem.N64 || system.console.usesBlastEm || link -> RetroSystem.productCode(system.console, crc.value)
            else -> RetroSystem.productCode(system.console, rom.readBytes())
        }
        val digest by lazy { sha256.digest().joinToString("") { "%02x".format(it.toInt() and 255) } }
        val dir = if (classicOnline && !link) File(root, classicRoomPath(code!!, seats, digest)).apply { mkdirs() } else root
        val save = File(dir, "$identity.srm")
        if (system.dolphin && mode == MODE_SOLO) runCatching {
            eu.emufii.app.library.ConsoleSetup.applyDolphin(this, system.console, dir, rom, intent.getStringExtra(EXTRA_PRODUCT_CODE))
        }.onFailure { rom.delete(); throw it }
        if (BuildConfig.WIIDS_COMPANION && system.dolphin) {
            companionResources = File(filesDir, "retro/companions/$digest")
            runOnUiThread { status.text = getString(R.string.wiids_preparing) }
            RetroEngine.prepareCompanion(rom, companionResources!!) { destroyed.get() }.fold(
                onSuccess = { companionProfile = it },
                onFailure = { companionMessage = getString(R.string.wiids_resources_failed, it.message.orEmpty()) },
            )
            runOnUiThread { if (!destroyed.get()) status.text = getString(R.string.retro_loading) }
        }
        val initialSurface = if (system.dolphin) surface.surface else null
        if (destroyed.get() || (system.dolphin && initialSurface?.isValid != true)) {
            rom.delete()
            error(getString(R.string.retro_surface_unavailable))
        }
        val count = if (mode == MODE_SOLO) 1 else seats
        val options = system.options(count) + when (linkMode) {
            LinkMode.WIRELESS -> listOf("emufii_link_mode=wireless")
            LinkMode.SINGLE -> listOf("emufii_link_mode=single")
            else -> emptyList()
        }
        val preferences = system.takeIf { mode == MODE_SOLO && it.hasCoreSettings }
            ?.let { RetroCoreSettings(this, it) }
        val opened = RetroEngine.open(File(applicationInfo.nativeLibraryDir, system.coreLibrary).path,
            system.inputMap, rom.path, (systemDir ?: dir).path, dir.path,
            options, count, crc.value, initialSurface, gbaBios, preferences?.overrides().orEmpty())
            .getOrElse { rom.delete(); throw it }
        if (!link || !rom.delete()) opened.releaseRomOnClose(rom)
        if (preferences != null && system != RetroSystem.N64) {
            runCatching { preferences.storeCatalog(opened.coreOptions()) }
                .onFailure { Log.w(TAG, "Core settings could not be saved", it) }
        }
        val failure = opened.start(
            RetroEngine.Start(
                sessionId = code?.let(RetroSystem::sessionId) ?: 0,
                seat = if (mode == MODE_SOLO) 1 else seat,
                isHost = mode == MODE_HOST,
                hub = if (isGuest) {
                    (if (eu.emufii.app.BuildConfig.DEBUG) intent.getStringExtra("testHub") else null)
                        ?: "$HOST_SENTINEL:${RetroSystem.LOCKSTEP_PORT}"
                } else null,
                port = RetroSystem.LOCKSTEP_PORT,
                expectedSeats = (1 shl seats) - 1,
                savePath = if (link) "" else save.path,
                persistSave = !link && (!isGuest || classicOnline),
                frameGeneration = frameGeneration,
            )
        )
        if (failure != null) {
            opened.close()
            error(getString(R.string.retro_session_refused, failure))
        }
        return opened
    }

    private fun discExtension(uri: Uri): String {
        val name = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        val ext = name.substringAfterLast('.', "iso").lowercase()
        return ext.takeIf { it in setOf("iso", "gcm", "rvz", "wia", "wbfs", "dol", "elf") } ?: "iso"
    }

    private fun refuse(why: String) {
        Log.w(TAG, "refused: $why")
        status.text = why
        engine?.close()
        engine = null
    }

    private fun fitSurface(w: Int, h: Int) {
        if (w == 0 || h == 0 || !::system.isInitialized) return
        val sw: Int
        val sh: Int
        if (w.toFloat() / h > system.aspect) {
            sh = h; sw = (h * system.aspect).toInt()
        } else {
            sw = w; sh = (w / system.aspect).toInt()
        }
        val lp = surface.layoutParams as FrameLayout.LayoutParams
        // Upright the picture sits at the top, where the eye is, and the pad's hands are below it.
        val gravity = if (h > w) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
        if (lp.width == sw && lp.height == sh && lp.gravity == gravity) return
        lp.width = sw
        lp.height = sh
        lp.gravity = gravity
        surface.post { surface.layoutParams = lp }
    }

    private fun showStatus() {
        val e = engine ?: return
        if (surface.hasEffects && !system.dolphin) {
            val size = e.videoSize()
            val width = (size ushr 32).toInt()
            val height = size.toInt()
            if (width > 0 && height > 0) surface.setVideoSize(width, height)
        }
        val s = e.status()
        if (s.phase == RetroEngine.Phase.CONFIRM_FRESH) {
            if (!askingFresh && !isFinishing && !destroyed.get()) {
                askingFresh = true
                questions.ask(Question(getString(R.string.retro_progress_title), getString(R.string.retro_progress_differs), listOf(
                    Question.Answer(getString(android.R.string.cancel)) { engine?.voteForFreshStart(false) },
                    Question.Answer(getString(R.string.retro_play_unsaved), SkyButtonKind.Primary) { engine?.voteForFreshStart(true) },
                )))
            }
        } else if (askingFresh) {
            askingFresh = false
            questions.clear()
        }
        status.text = when (s.phase) {
            RetroEngine.Phase.CONFIRM_FRESH -> getString(R.string.retro_waiting_players)
            RetroEngine.Phase.LOBBY -> if (isGuest) getString(R.string.retro_joining)
                else getString(R.string.retro_waiting_players)
            RetroEngine.Phase.STALLED -> if (s.frame > 0 && s.waitingOn != 0) getString(R.string.retro_waiting_seat, seatsOf(s.waitingOn)) else ""
            RetroEngine.Phase.FAILED -> getString(R.string.retro_session_refused, e.error() ?: "?")
            else -> ""
        }
        status.visibility = if (status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun seatsOf(mask: Int): String =
        (1..4).filter { mask and (1 shl (it - 1)) != 0 }.joinToString(", ") { "P$it" }

    private fun showMenu(open: Boolean) {
        menuOpen = open
        releaseControls()
    }

    private fun moveStick(position: Offset?) {
        touchStick = position
        pushPad()
    }

    private fun touchButton(key: TouchControl, down: Boolean) {
        val mask = system.touchMask(key)
        touchButtons = if (down) touchButtons or mask else touchButtons and mask.inv()
        pushPad()
    }

    private fun pushPad() {
        ticker.removeCallbacks(updateShake)
        if (!::system.isInitialized) return
        if (system.dolphin) {
            val acceleration = if (system == RetroSystem.WII) {
                shake.sample(keys and (1 shl 7) != 0 || axes[5] > 0.5f, SystemClock.uptimeMillis())
            } else 0
            engine?.setPad(DolphinPad.record(system == RetroSystem.WII, keys or hat or stick or touchButtons or touchSecondary, axes,
                intent.getStringExtra(EXTRA_PRODUCT_CODE)?.startsWith("SMN") == true, touchPointer, acceleration,
                productCode = if (DolphinPad.usesNunchuk(intent.getStringExtra(EXTRA_PRODUCT_CODE), companionProfile)) "RMG" else intent.getStringExtra(EXTRA_PRODUCT_CODE),
                irPosition = galaxyIrPosition),
                touchPointer.takeIf { galaxyIrPosition == null })
            if (shake.active) ticker.postDelayed(updateShake, 16)
        } else {
            val buttons = if (menuOpen) 0 else system.mergePad(keys or hat or stick, touchButtons, touchStick)
            engine?.setPad(buttons)
            linkPlay?.buttons = buttons
        }
    }

    private fun trackGalaxyPointer(dx: Float, dy: Float, phase: Int) {
        if (!::system.isInitialized || system != RetroSystem.WII) return
        when (phase) {
            0 -> {
                galaxyTrackpadHeld = true
                if (touchPointer == null && galaxyIrPosition == null) galaxyIrPosition = DolphinPad.irFromAxes(axes)
            }
            1 -> if (galaxyTrackpadHeld && dx.isFinite() && dy.isFinite()) {
                val raw = galaxyIrPosition
                if (raw != null) galaxyIrPosition = raw.move(dx, dy)
                else {
                    val old = touchPointer ?: WiiPointer.Position(.5f, .5f)
                    touchPointer = WiiPointer.Position((old.x + dx / 2).coerceIn(0f, 1f),
                        (old.y + dy / 2).coerceIn(0f, 1f))
                }
            }
            else -> galaxyTrackpadHeld = false
        }
        // Relative cursor motion only; ordinary pad buttons still drive A/B.
        // NativeSetPadBytes projects it into the existing lockstep Wii record.
        pushPad()
    }

    private fun pointWii(event: MotionEvent): Boolean {
        val ready = engine ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                ticker.removeCallbacks(releaseTouch)
                touchSecondary = 0
                touchId = event.getPointerId(0)
                touchDownAt = SystemClock.uptimeMillis()
            }
            MotionEvent.ACTION_UP -> {
                touchId = MotionEvent.INVALID_POINTER_ID
                touchSecondary = 0
                ticker.postDelayed(releaseTouch, (80 - (SystemClock.uptimeMillis() - touchDownAt)).coerceAtLeast(0))
                surface.performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                ticker.removeCallbacks(releaseTouch)
                touchId = MotionEvent.INVALID_POINTER_ID
                touchButtons = 0
                touchSecondary = 0
                pushPad()
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> touchSecondary = 1 shl 1
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount == 2) touchSecondary = 0
                if (event.getPointerId(event.actionIndex) == touchId) {
                    touchId = MotionEvent.INVALID_POINTER_ID
                    touchButtons = 0
                }
                pushPad()
                if (touchId == MotionEvent.INVALID_POINTER_ID) return true
            }
        }
        val index = event.findPointerIndex(touchId)
        if (index >= 0) {
            galaxyIrPosition = null
            touchPointer = WiiPointer.fromSurface(event.getX(index), event.getY(index),
                surface.width, surface.height, ready.viewport()) ?: return true
            touchButtons = 1
            pushPad()
        }
        return true
    }

    private fun leaveGame() {
        linkPlay?.back() ?: finish()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = if (resultCode == RESULT_OK) data?.data else null
        if (requestCode == PICK_LINK_BIOS) {
            if (uri == null || linkMode != LinkMode.SINGLE) finish() else readBios(uri)
            return
        }
        if (linkPlay?.result(requestCode, uri) != true) super.onActivityResult(requestCode, resultCode, data)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (event.action == KeyEvent.ACTION_UP) {
                if (::system.isInitialized && system.console.touchPad != null) onBackPressedDispatcher.onBackPressed()
                else finish()
            }
            return true
        }
        if (!::system.isInitialized) return super.dispatchKeyEvent(event)
        val bit = if (system == RetroSystem.WII && DolphinPad.usesNunchuk(intent.getStringExtra(EXTRA_PRODUCT_CODE), companionProfile)) {
            when (code) {
                KeyEvent.KEYCODE_BUTTON_L1 -> DolphinPad.NUNCHUK_C_BIT
                KeyEvent.KEYCODE_BUTTON_R1 -> DolphinPad.NUNCHUK_Z_BIT
                else -> system.bitOf(code)
            }
        } else system.bitOf(code)
        if (bit < 0) return super.dispatchKeyEvent(event)
        keys = when (event.action) {
            KeyEvent.ACTION_DOWN -> keys or (1 shl bit)
            KeyEvent.ACTION_UP -> keys and (1 shl bit).inv()
            else -> keys
        }
        pushPad()
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!::system.isInitialized || event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) {
            return super.dispatchGenericMotionEvent(event)
        }
        hat = directions(event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y))
        val x = event.getAxisValue(MotionEvent.AXIS_X)
        val y = event.getAxisValue(MotionEvent.AXIS_Y)
        axes[0] = x; axes[1] = y
        axes[2] = event.getAxisValue(MotionEvent.AXIS_Z)
        axes[3] = event.getAxisValue(MotionEvent.AXIS_RZ)
        axes[4] = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        axes[5] = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        if (kotlin.math.abs(axes[2]) > STICK_THRESHOLD || kotlin.math.abs(axes[3]) > STICK_THRESHOLD) {
            touchPointer = null
            galaxyIrPosition = null
        }
        stick = if (system.dolphin) {
            // Galaxy moves with the Nunchuk; retain the physical Remote D-pad in keys/hat.
            if (system == RetroSystem.WII && !DolphinPad.usesNunchuk(intent.getStringExtra(EXTRA_PRODUCT_CODE), companionProfile)) directions(x, y) else 0
        } else if (system.analogStick) {
            system.stickBytes(x, y) or
                system.cButtons(event.getAxisValue(MotionEvent.AXIS_Z), event.getAxisValue(MotionEvent.AXIS_RZ)) or
                system.triggerBits(
                    maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)),
                    maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)),
                )
        } else {
            directions(x, y)
        }
        pushPad()
        return true
    }

    private fun directions(x: Float, y: Float): Int {
        var bits = 0
        if (x < -STICK_THRESHOLD) bits = bits or (1 shl system.leftBit)
        if (x > STICK_THRESHOLD) bits = bits or (1 shl system.rightBit)
        if (y < -STICK_THRESHOLD) bits = bits or (1 shl system.upBit)
        if (y > STICK_THRESHOLD) bits = bits or (1 shl system.downBit)
        return bits
    }

    override fun onResume() {
        super.onResume()
        if (frameGeneration) engine?.setFrameGenerationPaused(false)
        if (BuildConfig.WIIDS_COMPANION) companionDisplay?.resume()
    }

    override fun onPause() {
        if (frameGeneration) engine?.setFrameGenerationPaused(true)
        if (BuildConfig.WIIDS_COMPANION) companionDisplay?.pause()
        releaseControls()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) releaseControls()
    }

    private fun releaseControls() {
        ticker.removeCallbacks(releaseTouch)
        shake.reset()
        keys = 0
        hat = 0
        stick = 0
        touchStick = null
        axes.fill(0f)
        touchId = MotionEvent.INVALID_POINTER_ID
        touchButtons = 0
        touchSecondary = 0
        galaxyTrackpadHeld = false
        pushPad()
    }

    override fun onDestroy() {
        if (BuildConfig.WIIDS_COMPANION) companionDisplay?.close()
        companionDisplay = null
        ticker.removeCallbacksAndMessages(null)
        destroyed.set(true)
        linkPlay?.close()
        linkPlay = null
        surfaceReady.countDown()
        val closing = engine
        engine = null
        closing?.setSurface(null)
        if (closing != null) loading.execute { closing.close() }
        loading.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RetroActivity"
        private const val STICK_THRESHOLD = 0.5f
        private const val EXTRA_CONSOLE = "console"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_SEAT = "seat"
        private const val EXTRA_SEATS = "seats"
        private const val EXTRA_PRODUCT_CODE = "productCode"
        private const val EXTRA_FILENAME = "filename"
        private const val EXTRA_LINK_ROOM = "linkRoom"
        private const val EXTRA_LINK_PARTNER = "linkPartner"
        private const val EXTRA_LINK_PARTNER_NAME = "linkPartnerName"
        private const val EXTRA_LINK_SUBNET = "linkSubnet"
        private const val PICK_LINK_BIOS = 1083
        const val MODE_SOLO = "solo"
        const val MODE_HOST = "host"
        const val MODE_GUEST = "guest"

        fun launchIntent(
            context: Context, rom: Uri, console: Console, mode: String,
            code: String? = null, seat: Int = 1, seats: Int = 1, productCode: String? = null, filename: String? = null,
            linkRoomId: String? = null, partner: RomRef? = null, linkSubnet: String? = null, videoGame: String? = null,
        ): Intent = Intent(context, RetroActivity::class.java)
            .setData(rom)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra(EXTRA_CONSOLE, console.name)
            .putExtra(EXTRA_MODE, mode)
            .putExtra(EXTRA_CODE, code)
            .putExtra(EXTRA_SEAT, seat)
            .putExtra(EXTRA_SEATS, seats)
            .putExtra(EXTRA_PRODUCT_CODE, productCode)
            .putExtra(EXTRA_FILENAME, filename)
            .putExtra(EXTRA_LINK_ROOM, linkRoomId)
            .putExtra(EXTRA_LINK_PARTNER, partner?.uri?.toString())
            .putExtra(EXTRA_LINK_PARTNER_NAME, partner?.filename)
            .putExtra(EXTRA_LINK_SUBNET, linkSubnet)
            .putExtra(EXTRA_VIDEO_GAME, videoGame)
    }
}
