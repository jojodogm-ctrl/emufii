package com.mpds.online

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.AttributeSet
import android.view.Surface
import java.util.concurrent.locks.LockSupport
import eu.emufii.dshle.DsScreenArrangement
import eu.emufii.dshle.DsScreenGeometry
import eu.emufii.video.GameVideoSurface
import eu.emufii.video.VideoPreferences
import eu.emufii.video.VideoSettings

/**
 * Renders the DS dual screen (two 256x192 panels stacked vertically, each scaled to view width) and runs
 * the emulation loop on its own thread: nativeRunFrame -> nativeGetFramebuffer -> blit. Touch on the
 * bottom panel maps to DS touch coordinates (0..255 / 0..191) and is forwarded via nativeSetInput.
 *
 * Button input (from the on-screen overlay in MainActivity) is merged in through [setButtons].
 */
class DsView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    video: VideoSettings = VideoPreferences(context).read("DS"),
) : GameVideoSurface(context, attrs, video), GameVideoSurface.Listener {

    companion object {
        const val DS_W = 256
        const val DS_H = 192
        @Volatile var campaignPause: (() -> Boolean)? = null
        @Volatile var campaignFrame: ((IntArray, IntArray, LongArray) -> Boolean)? = null
    }

    private val topBmp = Bitmap.createBitmap(DS_W, DS_H, Bitmap.Config.ARGB_8888)
    private val btmBmp = Bitmap.createBitmap(DS_W, DS_H, Bitmap.Config.ARGB_8888)
    private val videoTopBmp = Bitmap.createBitmap(DS_W, DS_H, Bitmap.Config.ARGB_8888)
    private val videoBtmBmp = Bitmap.createBitmap(DS_W, DS_H, Bitmap.Config.ARGB_8888)
    private val presentationTopPx = IntArray(DS_W * DS_H)
    private val presentationBtmPx = IntArray(DS_W * DS_H)
    private val ownFrameLock = Any()
    private val presentationLock = Any()
    private var ownFrameReady = false
    @Volatile internal var microphone: MicFrames? = null
    @Volatile private var firstFrame: (() -> Unit)? = null
    private var ownFrameSeq = 0L // ownFrameLock
    // presentationLock: what the surface already shows, so a presenter tick never re-posts the same pair.
    private var shownSeq = -1L
    @Volatile private var presenter: RoomScreenPresenter? = null

    // DUAL-SCREEN mode (AYN Thor-class clamshells): this view shows ONLY the DS TOP screen (the device's top panel);
    // the DS BOTTOM screen + touch live on the second display via BottomScreenActivity (fed through GameLink.bottomSink).
    @Volatile var arrangement = DsScreenArrangement.STACKED
        set(value) {
            if (field == value) return
            field = value
            GameLink.setTouch(0, 0, false)
            setBufferSize(value.bufferWidth, value.bufferHeight)
            synchronized(presentationLock) { forgetShown() }
            presenter?.wake()
            post { requestLayout() }
        }
    var dualMode: Boolean
        get() = arrangement == DsScreenArrangement.TOP_ONLY
        set(value) {
            if (value) arrangement = DsScreenArrangement.TOP_ONLY
            else if (dualMode) arrangement = DsScreenArrangement.STACKED
        }

    @Volatile private var running = false
    @Volatile private var renderGeneration = 0L
    @Volatile private var emuActive = false
    private val singleFrameLock = Any()
    private val mpdsScreens = MpdsFrameExchange()
    @Volatile private var mpdsFrames: RoomEngine.MpdsFrames? = null
    @Volatile private var mpSeat = 0     // 0 = single-console; 1..4 = render+drive THIS seat of the 4-player MP
    private var thread: Thread? = null

    // input now lives in GameLink (shared with BottomScreenActivity); this view reads it each frame.

    // FPS feedback
    @Volatile var fps: Float = 0f
        private set
    var onFps: ((Float) -> Unit)? = null
    var onError: (() -> Unit)? = null

    // pacing A/B: read once at render-loop start. ON -> sub-ms sleep (closer to true 60.000Hz vs the default whole-ms).
    private var precisePace = false

    init {
        defaultFocusHighlightEnabled = false
        listen(this)
        keepScreenOn = true
    }

    /** Called once the console is booted; starts the emulation/render loop. */
    fun startEmu(onFirstFrame: (() -> Unit)? = null) {
        synchronized(singleFrameLock) {
            mpdsFrames?.close()
            mpdsFrames = if (BuildConfig.SINGLE_OWNER) RoomEngine.openMpdsFrameMemory() else null
        }
        mpSeat = 0
        firstFrame = onFirstFrame
        emuActive = true
        holdPadFocus()
    }

    /**
     * The game keeps the window's focus while it runs. Otherwise the first d-pad press after a touch
     * only takes Android out of touch mode, lands on the overlay's Menu button and never reaches the console.
     */
    private fun holdPadFocus() {
        isFocusable = true
        isFocusableInTouchMode = true
        post { if (emuActive) requestFocus() }
    }

    fun stopEmu() {
        emuActive = false
        firstFrame = null
        mpSeat = 0
        GameLink.releaseControls()
        synchronized(ownFrameLock) {
            ownFrameReady = false
            mpdsScreens.clear()
            topBmp.eraseColor(Color.rgb(18, 18, 24))
            btmBmp.eraseColor(Color.rgb(18, 18, 24))
        }
    }

    /** Worker-only retirement after closing the network carrier (which wakes
     * blocked WM calls). Prevents a pre-read emuActive from entering JNI after
     * native teardown. Does not destroy either physical display surface. */
    fun stopEmuAndDrain() {
        stopEmu()
        synchronized(singleFrameLock) {
            mpdsFrames?.close()
            mpdsFrames = null
        }
    }

    /** MP mode: native side already booted 4 consoles + launched the MP threads; render+drive seat (1..4). */
    fun startMp(seat: Int) {
        check(!BuildConfig.SINGLE_OWNER) { "Legacy multi-owner renderer is unavailable" }
        mpSeat = seat
        emuActive = true
    }

    fun setButtons(mask: Int) { GameLink.overlay = mask }

    override fun created(surface: Surface) {
        setBufferSize(arrangement.bufferWidth, arrangement.bufferHeight)
        // A 120 Hz panel can then show each 60 Hz console frame for exactly two vsyncs.
        runCatching { surface.setFrameRate(60f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }
        running = true
        val generation = ++renderGeneration
        synchronized(presentationLock) { forgetShown() }
        if (BuildConfig.SINGLE_OWNER) {
            presenter?.close()
            presenter = RoomScreenPresenter(
                active = { running && generation == renderGeneration },
                present = { presentFrame(generation) })
        }
        thread = Thread({ renderLoop(generation) }, "ds-emu").also { it.start() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availW = MeasureSpec.getSize(widthMeasureSpec)
        val availH = MeasureSpec.getSize(heightMeasureSpec)
        // height is set by the layout weight; lock width to the 256:384 dual-screen aspect (centered, black bars).
        val size = DsScreenGeometry.fit(arrangement, availW, availH)
        super.onMeasure(MeasureSpec.makeMeasureSpec(size.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(size.height, MeasureSpec.EXACTLY))
    }

    override fun changed(surface: Surface) {
        synchronized(presentationLock) { forgetShown() }
        presenter?.wake()
    }

    private fun forgetShown() { shownSeq = -1L }

    override fun destroyed() {
        running = false
        ++renderGeneration
        presenter?.close(); presenter = null
        // No frame lock here: a native RPC may still be draining. Only wait
        // for presentation so neither surface receives a post-retirement blit.
        synchronized(presentationLock) {
            // The bottom Activity may outlive this surface on a dual-screen
            // device. Refresh its last image even though no main-surface
            // timer will run again until recreation.
            if (dualMode) {
                val own = synchronized(ownFrameLock) {
                    if (ownFrameReady && emuActive) {
                        val frame = mpdsScreens.current
                        if (frame == null) btmBmp.getPixels(presentationBtmPx, 0, DS_W, 0, 0, DS_W, DS_H)
                        else frame.bottom.copyInto(presentationBtmPx)
                        true
                    } else false
                }
                if (own) videoBtmBmp.setPixels(presentationBtmPx, 0, DS_W, 0, 0, DS_W, DS_H)
                else videoBtmBmp.eraseColor(Color.rgb(18, 18, 24))
                runCatching { GameLink.bottomSink?.invoke(videoBtmBmp) }
            }
        }
        thread?.join(1000)
        thread = null
    }

    private fun renderLoop(generation: Long) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
        precisePace = java.io.File(context.getExternalFilesDir(null), "precisepace").exists()   // marker = ON (default OFF)
        var frames = 0
        var lastT = System.nanoTime()
        val targetNs = 1_000_000_000L / 60L
        val roomPacer = RoomFramePacer(lastT)
        val counters = LongArray(8)
        // Per-generation JNI output arrays prevent an old surface's returning
        // RPC from racing the next surface's native producer.
        var writing = MpdsFrameExchange.Frame()
        while (running && generation == renderGeneration) {
            val frameStart = System.nanoTime()
            var uncapped = false
            val driver = if (BuildConfig.TEST_HLE && BuildConfig.DEBUG) campaignFrame else null
            if (mpSeat > 0) {
                // 4-player MP: the native threads run the 4 consoles; feed MY input + render MY seat's screens.
                if (NativeBridge.nativeMpRunning() == 1) {
                    NativeBridge.nativeSetLocalInput(GameLink.buttonMask(), GameLink.touchX, GameLink.touchY, GameLink.touchDown)
                    synchronized(presentationLock) {
                        synchronized(ownFrameLock) {
                            NativeBridge.nativeRenderMP(mpSeat - 1, topBmp, btmBmp)
                            drawFrame()
                            if (dualMode) GameLink.bottomSink?.invoke(btmBmp)
                        }
                    }
                    frames++
                    val now = System.nanoTime()
                    if (now - lastT >= 1_000_000_000L) {
                        fps = frames * 1e9f / (now - lastT); onFps?.invoke(fps)
                        android.util.Log.i("MPDS-render", "MP seat%d render %.0f fps".format(mpSeat, fps))
                        frames = 0; lastT = now
                    }
                } else { drawIdle(); android.util.Log.i("MPDS-render", "MP not running yet"); Thread.sleep(16) }
            } else if (emuActive) {
                var frameSource: RoomEngine.MpdsFrames? = null
                val topPx = writing.top
                val btmPx = writing.bottom
                val received = try { synchronized(singleFrameLock) {
                    val mapped = mpdsFrames
                    if (!emuActive || !running || generation != renderGeneration) false
                    else if (BuildConfig.TEST_HLE && MpdsTraffic.pauseBeforeFrame()) false
                    else if (driver != null && campaignPause?.invoke() == true) false
                    else if (mapped != null) {
                        frameSource = mapped
                        mapped.run(GameLink.buttonMask(), GameLink.touchX, GameLink.touchY,
                            GameLink.touchDown, topPx, btmPx, if (driver != null) counters else null,
                            microphone?.take())
                    }
                    else if ((if(BuildConfig.SINGLE_OWNER)RoomEngine.nativeIsBooted() else NativeBridge.nativeIsBooted()) != 1) false
                    else {
                        if(BuildConfig.SINGLE_OWNER) {
                            RoomEngine.nativeSetInput(GameLink.buttonMask(),GameLink.touchX,GameLink.touchY,GameLink.touchDown)
                            RoomEngine.nativeRunFrame(microphone?.take())
                            check(RoomEngine.nativeIsBooted()==1) { "native-frame-stopped" }
                        } else {
                            NativeBridge.nativeSetInput(GameLink.buttonMask(), GameLink.touchX, GameLink.touchY, GameLink.touchDown)
                            NativeBridge.runFrame(microphone?.take())
                        }
                        if (!emuActive || !running || generation != renderGeneration) false
                        else {
                            if(BuildConfig.SINGLE_OWNER)RoomEngine.nativeGetFramebuffer(topPx,btmPx)
                            else NativeBridge.nativeGetFramebuffer(topPx, btmPx)
                            true
                        }
                    }
                } } catch (_:Exception) {
                    if (frameSource === mpdsFrames && generation == renderGeneration) {
                        stopEmu()
                        onError?.invoke()
                    }
                    false
                }
                if (!running || generation != renderGeneration) break
                if (!received || !emuActive || frameSource !== mpdsFrames) { Thread.sleep(16); continue }
                if (driver != null && (frameSource != null || RoomEngine.campaignFrame(counters)))
                    uncapped = driver(topPx, btmPx, counters) && counters[1] == 0L
                synchronized(ownFrameLock) {
                    if (running && generation == renderGeneration && emuActive && frameSource === mpdsFrames &&
                        !isReceiverScreen(topPx, btmPx)) {
                        if (frameSource != null) {
                            writing = mpdsScreens.publish(writing, generation)
                        } else {
                            if (mpdsScreens.current != null) mpdsScreens.clear()
                            topBmp.setPixels(topPx, 0, DS_W, 0, 0, DS_W, DS_H)
                            btmBmp.setPixels(btmPx, 0, DS_W, 0, 0, DS_W, DS_H)
                        }
                        ownFrameReady = true
                        ownFrameSeq++
                    }
                }
                // Show each console frame once, as soon as it exists, instead of whenever the timer samples it.
                if (BuildConfig.SINGLE_OWNER) presenter?.wake()
                if (!BuildConfig.SINGLE_OWNER) synchronized(presentationLock) {
                    synchronized(ownFrameLock) {
                        if (ownFrameReady) {
                            val pending = firstFrame
                            val shown = drawFrame()
                            if (dualMode) GameLink.bottomSink?.invoke(btmBmp)
                            if (shown && pending != null) notifyFirstFrame(pending, generation)
                        }
                    }
                }

                frames++
                val now = System.nanoTime()
                if (now - lastT >= 1_000_000_000L) {
                    fps = frames * 1e9f / (now - lastT)
                    onFps?.invoke(fps)
                    frames = 0; lastT = now
                }
            } else {
                if (!BuildConfig.SINGLE_OWNER) synchronized(presentationLock) { drawIdle() }
                Thread.sleep(16)
            }
            if (BuildConfig.SINGLE_OWNER && mpSeat == 0 && emuActive) {
                if (uncapped) continue
                val deadline = roomPacer.afterFrame(frameStart, System.nanoTime())
                while (running && generation == renderGeneration) {
                    val remaining = deadline - System.nanoTime()
                    if (remaining <= 0 || Thread.interrupted()) break
                    LockSupport.parkNanos(remaining)
                }
                continue
            }
            // frame pacing (cap ~60fps). Thread.sleep(ms) truncates to whole ms, losing up to ~1ms/frame vs the
            // 16.67ms target (drift/hitch against vsync). The refined path keeps the sub-ms remainder via sleep(0,nanos)
            // so the cap lands closer to true 60.000Hz; default keeps the proven whole-ms behaviour (A/B).
            val elapsed = System.nanoTime() - frameStart
            val sleepNs = targetNs - elapsed
            if (sleepNs > 1_000_000L) {
                try {
                    if (precisePace) Thread.sleep(sleepNs / 1_000_000L, (sleepNs % 1_000_000L).toInt())
                    else Thread.sleep(sleepNs / 1_000_000L)
                } catch (_: InterruptedException) {}
            }
        }
    }

    private fun presentFrame(generation: Long) {
        synchronized(presentationLock) {
            if (!running || generation != renderGeneration) return
            val pending = firstFrame
            val ready = synchronized(ownFrameLock) { ownFrameReady }
            if (!emuActive || !ready) {
                forgetShown()
                drawIdle()
                videoBtmBmp.eraseColor(Color.rgb(18, 18, 24))
                if (dualMode) GameLink.bottomSink?.invoke(videoBtmBmp)
                return
            }
            var seq = -1L
            // Snapshot own pixels under their short lock, then release it
            // before either physical surface can block. Native production
            // never waits for a canvas or the second-display sink.
            val buffered = synchronized(ownFrameLock) {
                seq = ownFrameSeq
                if (seq == shownSeq) return
                val frame = mpdsScreens.current
                if (frame != null) {
                    videoTopBmp.setPixels(frame.top, 0, DS_W, 0, 0, DS_W, DS_H)
                    videoBtmBmp.setPixels(frame.bottom, 0, DS_W, 0, 0, DS_W, DS_H)
                } else {
                    topBmp.getPixels(presentationTopPx, 0, DS_W, 0, 0, DS_W, DS_H)
                    btmBmp.getPixels(presentationBtmPx, 0, DS_W, 0, 0, DS_W, DS_H)
                }
                frame != null
            }
            if (!buffered) {
                videoTopBmp.setPixels(presentationTopPx, 0, DS_W, 0, 0, DS_W, DS_H)
                videoBtmBmp.setPixels(presentationBtmPx, 0, DS_W, 0, 0, DS_W, DS_H)
            }
            if (!running || generation != renderGeneration) return
            val shown = drawFrame(videoTopBmp, videoBtmBmp)
            if (shown) shownSeq = seq
            if (dualMode) GameLink.bottomSink?.invoke(videoBtmBmp)
            if (shown && pending != null) notifyFirstFrame(pending, generation)
        }
    }

    private fun notifyFirstFrame(pending: () -> Unit, generation: Long) {
        post {
            if (firstFrame === pending && emuActive && running && generation == renderGeneration) {
                firstFrame = null
                pending()
            }
        }
    }

    private fun drawFrame(top: Bitmap = topBmp, bottom: Bitmap = btmBmp): Boolean = drawPixels { canvas ->
        val layout = arrangement
        if (canvas.width != layout.bufferWidth || canvas.height != layout.bufferHeight) {
            canvas.scale(canvas.width.toFloat() / layout.bufferWidth, canvas.height.toFloat() / layout.bufferHeight)
        }
        canvas.drawBitmap(top, 0f, 0f, null)
        if (layout != DsScreenArrangement.TOP_ONLY) {
            val sideBySide = layout == DsScreenArrangement.SIDE_BY_SIDE
            canvas.drawBitmap(bottom, if (sideBySide) DS_W.toFloat() else 0f,
                if (sideBySide) 0f else DS_H.toFloat(), null)
        }
    }

    private fun drawIdle() {
        drawPixels { it.drawColor(Color.rgb(18, 18, 24)) }
    }
}
