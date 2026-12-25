package eu.emufii.dsnemul

import android.Manifest
import android.app.Presentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import eu.emufii.video.VideoEffect
import eu.emufii.video.EXTRA_VIDEO_GAME
import eu.emufii.video.VideoPreferences
import eu.emufii.video.VideoScaling
import eu.emufii.video.decorate
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SharedMemory
import android.util.TypedValue
import android.view.Choreographer
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.MutableStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min

/** Emufii's in-APK front end for the assigned local console. */
class NemulGameActivity : ComponentActivity() {
    private val video by lazy { VideoPreferences(this).read("DS", intent.getStringExtra(EXTRA_VIDEO_GAME)) }
    private val launch = MutableStateFlow(DsNemulRuntime.LaunchState())
    private val handler = Handler(Looper.getMainLooper())
    private val closing = AtomicBoolean(false)
    private val retirementConfirmed = AtomicBoolean(false)
    private val audioLive = AtomicBoolean(false)
    private var remote: IBinder? = null
    private var bound = false
    private var showingFailure = false
    private var handle = ""
    private var request: NemulRoundRequest? = null
    private var shared: SharedMemory? = null
    private var memory: ByteBuffer? = null
    private lateinit var screens: Screens
    private var panel: Presentation? = null
    private var touchScreen: Screens? = null
    private val topLcd by lazy { Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888) }
    private val bottomLcd by lazy { Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888) }
    private var status: TextView? = null
    private var microphone: Button? = null
    private val player = MutableStateFlow(DsNemulRuntime.PlayerState())
    private val buttons = SilverButtons()
    @Volatile private var touchX = 0
    @Volatile private var touchY = 0
    @Volatile private var touchDown = false
    private val micEnabled get() = player.value.microphone == DsNemulRuntime.Microphone.Active
    @Volatile private var mic = 0

    private val death = IBinder.DeathRecipient { handler.post { retired() } }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            remote = service
            try {
                service.linkToDeath(death, 0)
                if (closing.get()) { NemulRpc.stop(service); return }
                val r = request ?: error("Admission lost")
                check(NemulRpc.start(service, r))
                r.destroySecrets(); request = null
                Choreographer.getInstance().postFrameCallback(tick)
                startAudio(service)
            } catch (_: Exception) { showFailure("The round could not start.") }
        }
        override fun onServiceDisconnected(name: ComponentName) = retired()
        override fun onBindingDied(name: ComponentName) = retired()
        override fun onNullBinding(name: ComponentName) = retired()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handle = intent.getStringExtra(DsNemulRuntime.EXTRA_HANDLE).orEmpty()
        request = DsNemulRuntime.claim(handle)
        if (request == null) { finish(); return }
        screens = Screens(this)
        val root = FrameLayout(this)
        onBackPressedDispatcher.addCallback(this) { leave() }
        setContentView(withLaunchView(root, lower = false))
        root.post {
            if (!closing.get() && !isFinishing) {
                showTouchPanel(root)
                showPlayer(root)
            }
        }
        DsNemulRuntime.attachCloser(handle) { handler.post { closeRound(); finish() } }
        bound = runCatching {
            val flags = BIND_AUTO_CREATE or BIND_IMPORTANT or BIND_ADJUST_WITH_ACTIVITY
            bindService(Intent(this, NemulEngineService::class.java), connection, flags)
        }.getOrDefault(false)
        if (!bound) retired()
    }

    private fun leave() {
        closeRound()
        finish()
    }

    private fun showPlayer(root: FrameLayout) {
        val create = DsNemulRuntime.singleScreenView
        if (touchScreen == null && create != null) {
            status = null
            microphone = null
            val controls = DsNemulRuntime.PlayerControls(screens, launch, player, ::touchButton, ::stylus,
                ::setMenu, ::toggleSound, ::requestMicrophone, ::leave, video)
            root.addView(create(this, controls))
        } else {
            root.addView(gameLayout(this, Color.rgb(17, 21, 29)).apply {
                status = TextView(context).apply { setTextColor(Color.WHITE); setPadding(16, 12, 16, 8) }
                addView(status)
                addView(screens, LinearLayout.LayoutParams(-1, 0, 1f))
                if (touchScreen == null) addView(panelControls())
            })
        }
    }

    private fun panelControls(): View {
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addRow(controls, listOf("◀" to 5, "▲" to 6, "▼" to 7, "▶" to 4, "L" to 9, "R" to 8))
        addRow(controls, listOf("Select" to 2, "Start" to 3, "X" to 10, "Y" to 11, "B" to 1, "A" to 0))
        val tools = LinearLayout(this)
        tools.addView(Button(this).apply { text = "Quitter"; setOnClickListener { leave() } }, LinearLayout.LayoutParams(0, -2, 1f))
        tools.addView(Button(this).apply { text = "Son"; setOnClickListener {
            toggleSound(); text = if (player.value.muted) "Son coupé" else "Son"
        } }, LinearLayout.LayoutParams(0, -2, 1f))
        microphone = Button(this).apply { text = "Micro"; setOnClickListener { requestMicrophone() } }
        tools.addView(microphone, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(tools)
        return controls
    }

    private fun withLaunchView(game: View, lower: Boolean): View {
        val create = DsNemulRuntime.launchView ?: return game
        return FrameLayout(game.context).apply {
            addView(game)
            addView(create(context, launch, lower) {
                closeRound()
                finish()
            })
        }
    }

    private fun gameLayout(context: Context, color: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(color)
        setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun showTouchPanel(root: FrameLayout) {
        val id = intent.getIntExtra(DsNemulRuntime.EXTRA_TOUCH_DISPLAY, Display.INVALID_DISPLAY)
        if (id == Display.INVALID_DISPLAY || id == display?.displayId) return
        val target = getSystemService(DisplayManager::class.java)
            ?.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            ?.firstOrNull { it.displayId == id && it.isValid && it.state == Display.STATE_ON } ?: return
        val dialog = object : Presentation(this, target, android.R.style.Theme_Material_NoActionBar_Fullscreen) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                if (keyBit(event.keyCode) != null) this@NemulGameActivity.dispatchKeyEvent(event)
                else super.dispatchKeyEvent(event)

            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
                this@NemulGameActivity.dispatchGenericMotionEvent(event) || super.dispatchGenericMotionEvent(event)
        }
        val lower = Screens(dialog.context, lower = true)
        val stack = gameLayout(dialog.context, Color.BLACK).apply {
            addView(lower, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(panelControls())
        }
        dialog.window?.decorView?.apply {
            setViewTreeLifecycleOwner(this@NemulGameActivity)
            setViewTreeSavedStateRegistryOwner(this@NemulGameActivity)
        }
        dialog.setContentView(withLaunchView(stack, lower = true))
        dialog.setCancelable(false)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dialog.setOnDismissListener {
            if (panel !== dialog) return@setOnDismissListener
            panel = null
            launch.value = launch.value.copy(dual = false)
            touchScreen = null
            releaseInput()
            if (!closing.get() && !isFinishing) {
                root.removeAllViews()
                screens = Screens(this)
                showPlayer(root)
            }
        }
        try {
            dialog.show()
        } catch (_: WindowManager.InvalidDisplayException) {
            return
        } catch (_: WindowManager.BadTokenException) {
            return
        }
        panel = dialog
        launch.value = launch.value.copy(dual = true)
        touchScreen = lower
    }

    private fun addRow(root: LinearLayout, buttons: List<Pair<String, Int>>) {
        val row = LinearLayout(this)
        buttons.forEach { (name, bit) ->
            row.addView(Button(this).apply {
                text = name
                contentDescription = "Bouton $name"
                setPaddingRelative(0, paddingTop, 0, paddingBottom)
                maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(9, 14, 1, TypedValue.COMPLEX_UNIT_SP)
                setOnTouchListener { _, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> touchButton(1 shl bit, true)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touchButton(1 shl bit, false)
                    }
                    true
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(row)
    }

    private val playing get() = !closing.get() && !player.value.menuOpen &&
        (!launch.value.visible || DsNemulRuntime.launchView == null)

    private fun touchButton(mask: Int, down: Boolean) {
        if (playing && buttons.touch(mask, down)) sendInput()
    }

    private fun stylus(x: Int, y: Int, down: Boolean) {
        if (!playing) return
        touchX = x
        touchY = y
        touchDown = down
        sendInput()
    }

    private fun releaseInput() {
        touchDown = false
        buttons.clear()
        sendInput()
    }

    private fun setMenu(open: Boolean) {
        player.value = player.value.copy(menuOpen = open)
        if (open) releaseInput()
    }

    private fun toggleSound() {
        player.value = player.value.copy(muted = !player.value.muted)
    }

    private fun requestMicrophone() {
        when {
            micEnabled -> setMicrophone(DsNemulRuntime.Microphone.Off)
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED ->
                setMicrophone(DsNemulRuntime.Microphone.Active)
            else -> requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 77)
        }
    }

    private fun setMicrophone(state: DsNemulRuntime.Microphone) {
        player.value = player.value.copy(microphone = state)
        if (!micEnabled) { mic = 0; sendInput() }
        microphone?.text = when (state) {
            DsNemulRuntime.Microphone.Active -> "Micro actif"
            DsNemulRuntime.Microphone.Unavailable -> "Micro indisponible"
            else -> "Micro"
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 77 && !closing.get()) {
            setMicrophone(if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
                DsNemulRuntime.Microphone.Active else DsNemulRuntime.Microphone.Denied)
        }
    }

    private val tick = object : Choreographer.FrameCallback {
        private var nextStatus = 0L
        override fun doFrame(frameTimeNanos: Long) {
            if (closing.get()) return
            val service = remote ?: return
            try {
                if (memory == null) {
                    shared = NemulRpc.memory(service)
                    memory = shared?.mapReadOnly()?.order(ByteOrder.LITTLE_ENDIAN)
                }
                memory?.let { screens.update(it) }
                if (frameTimeNanos >= nextStatus) {
                    nextStatus = frameTimeNanos + 80_000_000L
                    val current = NemulRpc.status(service)
                    launch.value = launch.value.afterPoll(current, memory != null, screens.hasFrame)
                    val message = when (current.state) {
                        1 -> "Ouvre le mode multijoueur du jeu."
                        4 -> current.error
                        2 -> current.error.ifBlank { "La partie a été interrompue." }
                        else -> "Préparation de la partie…"
                    }
                    status?.let { if (it.text != message) it.text = message }
                    val notice = message.takeIf { current.state == 4 && it.isNotBlank() }
                    if (player.value.notice != notice) player.value = player.value.copy(notice = notice)
                    if (current.state == 2) {
                        showFailure(message)
                        return
                    }
                }
                Choreographer.getInstance().postFrameCallback(this)
            } catch (_: Exception) { showFailure("The game process stopped.") }
        }
    }

    private fun sendInput() {
        if (closing.get()) return
        remote?.let { runCatching { NemulRpc.input(it, buttons.mask, touchX, touchY, touchDown, mic) } }
    }

    private fun startAudio(service: IBinder) {
        if (!audioLive.compareAndSet(false, true)) return
        Thread({
            var track: AudioTrack? = null
            var record: AudioRecord? = null
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
                val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SILVER_AUDIO_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
                val playback = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(format).setBufferSizeInBytes(maxOf(16384,
                        AudioTrack.getMinBufferSize(SILVER_AUDIO_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)))
                    .setTransferMode(AudioTrack.MODE_STREAM).build()
                track = playback
                playback.play()
                val capture = ShortArray(320)
                while (audioLive.get()) {
                    if (micEnabled && record == null && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        record = runCatching {
                            val candidate = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                                maxOf(4096, AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)))
                            try {
                                check(candidate.state == AudioRecord.STATE_INITIALIZED)
                                candidate.startRecording()
                                candidate
                            } catch (failure: Exception) { candidate.release(); throw failure }
                        }.getOrElse {
                            // A busy/revoked microphone must not also stop game audio.
                            handler.post {
                                if (micEnabled && !closing.get()) setMicrophone(DsNemulRuntime.Microphone.Unavailable)
                            }
                            null
                        }
                    }
                    if (!micEnabled && record != null) {
                        record?.let { it.stop(); it.release() }; record = null; mic = 0; sendInput()
                    }
                    record?.let { source ->
                        val count = source.read(capture, 0, capture.size, AudioRecord.READ_NON_BLOCKING)
                        var peak = 0
                        for (i in 0 until maxOf(count, 0)) peak = maxOf(peak, abs(capture[i].toInt()))
                        if (count > 0) { mic = (peak / 128).coerceIn(0, 255); sendInput() }
                    }
                    val samples = NemulRpc.audio(service)
                    if (samples.isNotEmpty()) {
                        if (player.value.muted) samples.fill(0)
                        playback.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                    } else Thread.sleep(6)
                }
            } catch (_: Exception) { /* Closing the binder also ends audio. */ }
            finally {
                audioLive.set(false)
                runCatching { record?.stop() }; record?.release(); track?.release()
            }
        }, "silver-audio").start()
    }

    private fun showFailure(message: CharSequence) {
        if (showingFailure || isFinishing || isDestroyed) return
        showingFailure = true
        closeRound()
        android.app.AlertDialog.Builder(this)
            .setMessage("$message\n\nReturn to the lobby to play a new round.")
            .setPositiveButton("Back to lobby") { _, _ -> finish() }
            .setOnCancelListener { finish() }.show()
    }

    private fun closeRound() {
        if (!closing.compareAndSet(false, true)) return
        Choreographer.getInstance().removeFrameCallback(tick)
        audioLive.set(false)
        setMicrophone(DsNemulRuntime.Microphone.Off)
        request?.destroySecrets(); request = null
        val service = remote
        if (service == null) {
            // If binding is pending, onServiceConnected retires it before START.
            if (!bound) retired()
        } else Thread({ runCatching { NemulRpc.stop(service) }
            if (!service.isBinderAlive) handler.post { retired() }
        }, "silver-close").start()
    }

    private fun retired() {
        if (!retirementConfirmed.compareAndSet(false, true)) return
        val unexpected = !closing.getAndSet(true)
        audioLive.set(false)
        request?.destroySecrets(); request = null
        Choreographer.getInstance().removeFrameCallback(tick)
        if (bound) { runCatching { unbindService(connection) }; bound = false }
        remote = null
        DsNemulRuntime.retired(handle)
        if (unexpected) showFailure("The game process stopped.")
        if (!isFinishing && !showingFailure) finish()
    }
    override fun onDestroy() {
        closeRound()
        panel?.setOnDismissListener(null)
        panel?.dismiss()
        panel = null
        touchScreen = null
        memory?.let { SharedMemory.unmap(it) }; memory = null
        shared?.close(); shared = null
        super.onDestroy()
    }
    override fun onPause() {
        // Android may revoke microphone access in the background. Also release
        // held buttons/touch when another Activity takes focus.
        setMicrophone(DsNemulRuntime.Microphone.Off)
        releaseInput()
        super.onPause()
    }
    override fun onResume() {
        super.onResume()
        if (!closing.get()) remote?.let(::startAudio)
    }
    private fun keyBit(code: Int): Int? = when (code) {
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_Z -> 0
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_X -> 1
        KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_SHIFT_LEFT -> 2
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_ENTER -> 3
        KeyEvent.KEYCODE_DPAD_RIGHT -> 4
        KeyEvent.KEYCODE_DPAD_LEFT -> 5
        KeyEvent.KEYCODE_DPAD_UP -> 6
        KeyEvent.KEYCODE_DPAD_DOWN -> 7
        KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_W -> 8
        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_Q -> 9
        KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_A -> 10
        KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_S -> 11
        else -> null
    }
    override fun onKeyDown(code: Int, event: KeyEvent): Boolean = keyBit(code)?.let {
        if (playing && buttons.key(1 shl it, true)) sendInput()
        true
    } ?: super.onKeyDown(code, event)
    // The Thor's d-pad reports HAT axes, and the on-screen buttons are focusable: read the pad before the view tree,
    // or the focus search takes the d-pad and the game never sees it (same rule as GOLD's HleGameActivity).
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!event.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK) &&
            !event.isFromSource(android.view.InputDevice.SOURCE_GAMEPAD)) return super.dispatchGenericMotionEvent(event)
        val next = PadAxes.withAxes(0, event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y))
        if (playing && buttons.axes(next)) sendInput()
        return true
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (keyBit(event.keyCode) == null) return super.dispatchKeyEvent(event)
        if (player.value.menuOpen) return super.dispatchKeyEvent(event)
        if (!playing) return true
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> onKeyDown(event.keyCode, event)
            KeyEvent.ACTION_UP -> onKeyUp(event.keyCode, event)
            else -> true
        }
    }
    override fun onKeyUp(code: Int, event: KeyEvent): Boolean = keyBit(code)?.let {
        if (buttons.key(1 shl it, false)) sendInput()
        true
    } ?: super.onKeyUp(code, event)

    private inner class Screens(context: Context, private val lower: Boolean = false) : View(context) {
        private val pixels by lazy { IntArray(NemulRpc.PIXELS * 2) }
        private val effect = VideoEffect(video)
        private val paint = Paint().apply { isFilterBitmap = effect.available && video.scaling == VideoScaling.Adaptive }

        init { video.border.decorate(this) }
        private val targetTop = RectF()
        private val targetBottom = RectF()
        private var lastSequence = 0L
        val hasFrame get() = lastSequence != 0L
        fun update(buffer: ByteBuffer) {
            val start = buffer.getLong(0)
            if (start == 0L || start == lastSequence || (start and 1L) != 0L) return
            buffer.position(8)
            buffer.asIntBuffer().get(pixels)
            if (buffer.getLong(0) != start) return
            lastSequence = start
            topLcd.setPixels(pixels, 0, 256, 0, 0, 256, 192)
            bottomLcd.setPixels(pixels, NemulRpc.PIXELS, 256, 0, 0, 256, 192)
            invalidate()
            touchScreen?.invalidate()
        }
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = fit()

        fun fit() {
            val stacked = !lower && touchScreen == null
            val lines = if (stacked) 384 else 192
            val scale = min(width / 256f, height / lines.toFloat())
            val x = (width - 256 * scale) / 2
            val y = (height - lines * scale) / 2
            targetTop.set(x, y, x + 256 * scale, y + 192 * scale)
            targetBottom.set(targetTop)
            if (stacked) targetBottom.offset(0f, 192 * scale)
            val picture = if (lower) targetBottom else targetTop
            effect.apply(this, picture.width(), lines * scale, 256, lines, picture.left, picture.top)
            invalidate()
        }
        override fun onDraw(canvas: Canvas) {
            if (!lower) canvas.drawBitmap(topLcd, null, targetTop, paint)
            if (lower || touchScreen == null) canvas.drawBitmap(bottomLcd, null, targetBottom, paint)
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!playing || targetBottom.isEmpty || !lower && (touchScreen != null || DsNemulRuntime.singleScreenView != null)) return false
            if (event.actionMasked == MotionEvent.ACTION_DOWN && !targetBottom.contains(event.x, event.y)) return false
            touchX = ((event.x - targetBottom.left) * 256 / targetBottom.width()).toInt().coerceIn(0, 255)
            touchY = ((event.y - targetBottom.top) * 192 / targetBottom.height()).toInt().coerceIn(0, 191)
            touchDown = event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
            sendInput()
            if (!touchDown) performClick()
            return true
        }
        override fun performClick(): Boolean { super.performClick(); return true }
    }
}
