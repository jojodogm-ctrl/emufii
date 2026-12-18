package eu.emufii.app.retro.companion

import android.app.Activity
import android.app.AlertDialog
import android.app.Presentation
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.WindowManager
import android.view.SurfaceView
import eu.emufii.app.R
import eu.emufii.app.retro.RetroEngine
import eu.emufii.app.retro.companion.capture.OriginalGpuCaptureTest
import eu.emufii.app.retro.companion.capture.SunshineGpuCaptureTest
import eu.emufii.app.retro.companion.sunshine.SunshineWorld
import eu.emufii.app.retro.companion.galaxy.GalaxyCompanion
import eu.emufii.app.retro.companion.brawl.BrawlRenderer
import eu.emufii.app.settings.SettingsStore
import java.io.File

internal class CompanionDisplay(private val activity: Activity, private val seat: Int, private val gameSurface: SurfaceView? = null,
    private val galaxyPointer: (Float, Float, Int) -> Unit = { _, _, _ -> }) : DisplayManager.DisplayListener {
    private val displays = activity.getSystemService(DisplayManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var presentation: Presentation? = null
    private var lower: CompanionView? = null
    private var dialog: AlertDialog? = null
    private var mainView: CompanionView? = null
    private var engine: RetroEngine? = null
    private var resources: File? = null
    private var profile = 0
    private var resumed = false
    private var message: String? = null
    private var sunshineWorld: SunshineWorld? = null
    private var surfaceLuminance: HostSurfaceLuminance? = null
    private var brawlRenderer: BrawlRenderer? = null
    private var galaxyLower: GalaxyCompanion? = null
    private var galaxyMain: GalaxyCompanion? = null
    private var galaxyTouchMode = 0
    private var gpuCaptureTest: OriginalGpuCaptureTest? = null
    private var sunshineCaptureTest: SunshineGpuCaptureTest? = null
    private var galaxyPresentationLuminance = -1
    private var galaxyCredits: AlertDialog? = null
    private var galaxyLicense: AlertDialog? = null
    private var lastFrame = -1f
    private var lastUpdated = 0L

    private val poll = object : Runnable {
        override fun run() {
            val state = CompanionState.decode(engine?.companion())
            val now = android.os.SystemClock.uptimeMillis()
            if (state != null && state.frame != lastFrame) { lastFrame = state.frame; lastUpdated = now }
            val current = state?.takeIf { now - lastUpdated < 1500 }
            reconcile()
            if (profile == 4) {
                val bytes = engine?.companionWorld(sunshineWorld?.knownMesh() ?: 0L)
                sunshineWorld = SunshineWorld.decode(bytes, sunshineWorld)
                sunshineCaptureTest?.observe(sunshineWorld)
                sunshineCaptureTest?.tick()
            }
            brawl()?.update { index -> current?.value(index) }
            lower?.update(current, message, sunshineWorld, sunshineCaptureTest?.images(), sunshineCaptureTest?.enabled() == true)
            mainView?.update(current, message, sunshineWorld, sunshineCaptureTest?.images(), sunshineCaptureTest?.enabled() == true)
            if ((profile == 5 || profile == 6) && gameSurface != null &&
                (lower != null || mainView != null || galaxyLower != null || galaxyMain != null)) {
                val observer = surfaceLuminance ?: HostSurfaceLuminance(gameSurface).also { surfaceLuminance = it }
                val picture = observer.poll()
                val captured = picture?.capturedAtElapsedRealtimeMs ?: android.os.SystemClock.elapsedRealtime()
                if (profile == 5) galaxyPresentationLuminance = picture?.level ?: -1
                if (profile == 6) {
                    lower?.observeBrawlPresentation(picture?.level ?: -1, captured)
                    mainView?.observeBrawlPresentation(picture?.level ?: -1, captured)
                }
            }
            if (resumed) handler.postDelayed(this, if (profile == 6) 16 else 50)
        }
    }

    init { displays.registerDisplayListener(this, handler) }

    fun ready(engine: RetroEngine, resources: File?, profile: Int, message: String?) {
        gpuCaptureTest?.close(); gpuCaptureTest = null
        sunshineCaptureTest?.close(); sunshineCaptureTest = null
        galaxyPresentationLuminance = -1
        this.engine = engine
        this.resources = resources
        this.profile = profile
        this.message = message
        if (profile == 5 && resources != null) engine.companionGalaxyAssets(resources)
        startGpuCaptureTest()
        lastFrame = -1f
        sunshineWorld = null
        surfaceLuminance?.close(); surfaceLuminance = null
        brawlRenderer?.close(); brawlRenderer = null
        if (resumed) { handler.removeCallbacks(poll); handler.post(poll) }
    }

    fun resume() { resumed = true; startGpuCaptureTest(); handler.removeCallbacks(poll); handler.post(poll) }
    fun pause() {
        resumed = false
        gpuCaptureTest?.suspendCapture()
        sunshineCaptureTest?.suspendCapture()
        galaxyPresentationLuminance = -1
        handler.removeCallbacks(poll)
        surfaceLuminance?.close(); surfaceLuminance = null
        dismissLower()
        dialog?.dismiss()
        dialog = null
        mainView = null
        galaxyMain?.stop(); galaxyMain = null
        galaxyCredits?.dismiss(); galaxyCredits = null
        galaxyLicense?.dismiss(); galaxyLicense = null
    }
    fun close() {
        pause(); gpuCaptureTest?.close(); gpuCaptureTest = null
        sunshineCaptureTest?.close(); sunshineCaptureTest = null
        displays.unregisterDisplayListener(this); engine = null
        brawlRenderer?.close(); brawlRenderer = null
    }

    private fun startGpuCaptureTest() {
        val owner = engine ?: return
        val testDefault = eu.emufii.app.BuildConfig.DEBUG &&
            eu.emufii.app.BuildConfig.APPLICATION_ID.endsWith(".debug.wiids") &&
            eu.emufii.app.BuildConfig.COORDINATOR_BASE_URL == "https://coord-test-194-163-153-229.sslip.io"
        val captureEnabled = eu.emufii.app.BuildConfig.DEBUG &&
            activity.intent.getBooleanExtra("testOriginalGpuCapture", testDefault)
        if (profile == 4 && sunshineCaptureTest == null && captureEnabled) {
            val folder = resources
            sunshineCaptureTest = SunshineGpuCaptureTest(object : SunshineGpuCaptureTest.Backend {
                override fun request(token: Long, captureProfile: Int, ttlXfb: Int) = owner.requestOriginalCaptureForTest(token, captureProfile, ttlXfb)
                override fun copy(knownSequence: Long) = owner.gpuCandidateForTest(knownSequence)
                override fun sunshineSnapshot(knownMesh: Long) = owner.captureSunshineProofForTest(knownMesh)
                override fun hasOriginalPostcard(world: SunshineWorld): Boolean {
                    val name = SunshineGpuCaptureTest.originalPostcard(world) ?: return false
                    val file = folder?.let { File(it, name) } ?: return false
                    return file.isFile && file.length() in 1..(16L * 1024 * 1024)
                }
                override fun off() = owner.gpuCaptureOffForTest()
            }, true, java.util.concurrent.Executor { handler.post(it) })
        }
        if (gpuCaptureTest != null || profile != 5 || !captureEnabled) return
        gpuCaptureTest = OriginalGpuCaptureTest(object : OriginalGpuCaptureTest.Backend {
            override fun request(token: Long, captureProfile: Int, ttlXfb: Int) = owner.requestOriginalCaptureForTest(token, captureProfile, ttlXfb)
            override fun copy(knownSequence: Long) = owner.gpuCandidateForTest(knownSequence)
            override fun galaxySnapshot() = owner.captureGalaxyProofForTest()
            override fun off() = owner.gpuCaptureOffForTest()
        }, true, java.util.concurrent.Executor { handler.post(it) })
    }

    private fun brawl(): BrawlRenderer? = if (profile == 6) brawlRenderer ?: BrawlRenderer(activity, resources) {
        lower?.postInvalidateOnAnimation(); mainView?.postInvalidateOnAnimation()
    }.also { brawlRenderer = it } else null

    fun showOnMain() {
        if (dialog != null || (profile == 0 && message == null)) return
        val galaxy = if (profile == 5 && resources != null && message == null) galaxy(activity) else null
        val view = galaxy?.view() ?: CompanionView(activity, resources, profile, seat, brawl())
        galaxyMain = galaxy
        mainView = view as? CompanionView
        dialog = AlertDialog.Builder(activity).setView(view)
            .setPositiveButton(R.string.wiids_close) { _, _ -> }
            .create().also {
                it.setOnDismissListener {
                    galaxyMain?.stop(); galaxyMain = null
                    dialog = null; mainView = null
                }
                it.show()
                galaxy?.start()
                it.window?.setLayout((activity.resources.displayMetrics.widthPixels * .9f).toInt(),
                    (activity.resources.displayMetrics.heightPixels * .9f).toInt())
            }
    }

    private fun reconcile() {
        val enabled = SettingsStore.get(activity).secondScreen.value
        val target = if (resumed && enabled && (profile != 0 || message != null)) displays
            .getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .firstOrNull { it.isValid && it.state == Display.STATE_ON && it.displayId != activity.display?.displayId && internal(it) }
            else null
        if (target?.displayId == presentation?.display?.displayId) return
        dismissLower()
        if (target == null) return
        val next = Presentation(activity, target)
        next.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val galaxy = if (profile == 5 && resources != null && message == null) galaxy(next.context) else null
        val view = galaxy?.view() ?: CompanionView(next.context, resources, profile, seat, brawl())
        next.setContentView(view)
        if (runCatching { next.show() }.isSuccess) {
            presentation = next; lower = view as? CompanionView; galaxyLower = galaxy; galaxy?.start()
        }
    }

    private fun dismissLower() {
        galaxyLower?.stop(); galaxyLower = null
        runCatching { presentation?.dismiss() }; presentation = null; lower = null
    }
    private fun galaxy(context: android.content.Context): GalaxyCompanion = GalaxyCompanion(
        context, resources, object : GalaxyCompanion.Source {
            override fun snapshot(): ByteArray? = engine?.companionGalaxy()
            override fun observeCaptureGalaxyForTest(packet: ByteArray?) { gpuCaptureTest?.observeGalaxy(packet) }
            override fun captureSpaceForTest(out: java.nio.ByteBuffer, have: Int, mode: IntArray): Int =
                gpuCaptureTest?.copyGalaxySpace(out, have, mode) ?: 0
            override fun captureTestEnabled() = gpuCaptureTest?.enabled() == true
            override fun presentationLuminance() = galaxyPresentationLuminance
            override fun trackpad(dx: Float, dy: Float, phase: Int) = galaxyPointer(dx, dy, phase)
            override fun touchMode(): Int = galaxyTouchMode
            override fun setTouchMode(mode: Int) { galaxyTouchMode = mode }
        }, activity.getString(R.string.wiids_credits_button)) { showGalaxyCredits() }

    private fun showGalaxyCredits() {
        if (galaxyCredits != null) return
        val text = android.widget.TextView(activity).apply {
            text = activity.getString(R.string.wiids_credits_text) + "\n\n" +
                activity.getString(R.string.wiids_galaxy_credits)
            setPadding(32, 24, 32, 24)
            autoLinkMask = android.text.util.Linkify.WEB_URLS
            movementMethod = android.text.method.LinkMovementMethod.getInstance()
        }
        galaxyCredits = AlertDialog.Builder(activity).setTitle(R.string.wiids_credits_title)
            .setView(android.widget.ScrollView(activity).apply { addView(text) })
            .setNeutralButton(R.string.wiids_license) { _, _ ->
                val terms = listOf("GPL-3.0.txt", "Galaxy-WiiDS-NOTICES.md", "WiiDS-art-NOTICES.md", "gclib-MIT.txt", "noclip-MIT.txt", "Pillow-HPND.txt")
                    .joinToString("\n\n") { name -> activity.assets.open("licenses/$name").bufferedReader().use { it.readText() } }
                val view = android.widget.TextView(activity).apply { this.text = terms; setPadding(24,24,24,24) }
                galaxyLicense = AlertDialog.Builder(activity).setTitle(R.string.wiids_license)
                    .setView(android.widget.ScrollView(activity).apply { addView(view) })
                    .setPositiveButton(R.string.wiids_close, null).create().also {
                        it.setOnDismissListener { galaxyLicense = null }; it.show()
                    }
            }.setPositiveButton(R.string.wiids_close, null).create().also {
                it.setOnDismissListener { galaxyCredits = null }; it.show()
            }
    }
    private fun internal(display: Display): Boolean =
        runCatching { Display::class.java.getMethod("getType").invoke(display) as Int == 1 }.getOrDefault(true)
    override fun onDisplayAdded(displayId: Int) = reconcile()
    override fun onDisplayRemoved(displayId: Int) = reconcile()
    override fun onDisplayChanged(displayId: Int) = reconcile()
}
