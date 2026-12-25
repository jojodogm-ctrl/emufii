package eu.emufii.app.handoff

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.doOnAttach
import eu.emufii.app.R
import eu.emufii.app.azahar.AzaharLaunch
import eu.emufii.app.azahar.NetplayAutomation
import eu.emufii.app.azahar.NetplayProgress
import eu.emufii.app.library.Console
import eu.emufii.app.library.launchPackages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

internal class LaunchMaskController(private val service: AccessibilityService) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var active: Session? = null
    private var priorPackages: Array<String>? = null
    private var priorEvents = 0
    private var priorFlags = 0
    private var receiverRegistered = false
    private val nonces = AtomicLong(SystemClock.elapsedRealtimeNanos())
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { close(cancel = true) }
    }

    private class MaskSurface(
        val displayId: Int,
        val manager: WindowManager,
        val view: FrameLayout,
        val params: WindowManager.LayoutParams,
    )

    private inner class Session(
        var target: String,
        val console: Console,
        var uid: Int,
        override val displayId: Int,
        val surfaces: List<MaskSurface>,
        val onCancel: () -> Unit,
    ) : LaunchMaskTicket {
        var state = LaunchMaskState(service.packageName, target)
        val nonce = nonces.incrementAndGet()
        val timing = LaunchMaskTiming(nonce, SystemClock.uptimeMillis(), if (ValueAnimator.areAnimatorsEnabled()) LaunchMaskTiming.FADE_MILLIS else 0)
        val visible = CompletableDeferred<Boolean>()
        val commits = LaunchMaskCommitGate(nonce, surfaces.map { it.displayId }.toSet())
        var job: Job? = null
        var joining: AzaharLaunch? = null
        var returning = false
        var lastObserved = 0L

        override suspend fun awaitVisible(): Boolean = withTimeoutOrNull(1_500) { visible.await() } == true

        override fun starting(packageName: String): Boolean {
            if (Looper.myLooper() != Looper.getMainLooper()) return false
            if (active !== this || state.closed || state.started || !visible.isCompleted || visible.isCancelled || packageName !in console.launchPackages) return false
            val actualUid = runCatching { service.packageManager.getApplicationInfo(packageName, 0).uid }.getOrNull() ?: return false
            if (packageName == target && actualUid != uid) return false
            if (packageName != target) {
                uid = actualUid
                target = packageName
                state = LaunchMaskState(service.packageName, target)
            }
            if (!timing.starting(nonce, SystemClock.uptimeMillis())) return false
            joining = NetplayAutomation.plan.value?.takeIf { it.targetPackage == packageName }?.azaharLaunch
            return state.start(packageName)
        }

        override fun launched() {
            scope.launch {
                if (active === this@Session && !state.closed && state.started) timing.launched(nonce, SystemClock.uptimeMillis())
            }
        }

        override fun close() {
            scope.launch { if (active === this@Session && !returning) this@LaunchMaskController.close(cancel = false) }
        }
    }

    fun prepare(packageName: String, console: Console, displayId: Int, onCancel: () -> Unit): LaunchMaskTicket? {
        if (Looper.myLooper() != Looper.getMainLooper()) return null
        close(cancel = true)
        val uid = runCatching { service.packageManager.getApplicationInfo(packageName, 0).uid }.getOrNull() ?: return null
        val displays = service.getSystemService(DisplayManager::class.java)
        val surfaces = runCatching {
            LaunchMaskBridge.participatingDisplays(displayId).map { id ->
                val display = requireNotNull(displays.getDisplay(id))
                // Android 12 only supplies the accessibility overlay token on the display context.
                val context = if (Build.VERSION.SDK_INT == Build.VERSION_CODES.S) service.createDisplayContext(display)
                    else service.createWindowContext(display, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
                val manager = context.getSystemService(WindowManager::class.java)
                val view = FrameLayout(context).apply {
                    setBackgroundColor(Color.BLACK)
                    setOnTouchListener { _, _ -> true }
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.OPAQUE,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    setFitInsetsTypes(0)
                    title = "Emufii launch"
                }
                MaskSurface(id, manager, view, params)
            }
        }.getOrNull() ?: return null
        val session = Session(packageName, console, uid, displayId, surfaces, onCancel)
        active = session
        return try {
            val info = service.serviceInfo
            priorPackages = info.packageNames?.clone()
            priorEvents = info.eventTypes
            priorFlags = info.flags
            info.packageNames = null
            info.eventTypes = info.eventTypes or AccessibilityEvent.TYPE_WINDOWS_CHANGED
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            service.serviceInfo = info
            ContextCompat.registerReceiver(service, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
            for (surface in surfaces) {
                surface.view.doOnAttach {
                    it.viewTreeObserver.registerFrameCommitCallback {
                        if (active === session && !session.state.closed) {
                            if (session.commits.committed(session.nonce, surface.displayId)) session.visible.complete(true)
                        }
                    }
                }
                surface.manager.addView(surface.view, surface.params)
            }
            session.job = scope.launch {
                while (active === session) {
                    try {
                        val now = SystemClock.uptimeMillis()
                        if (now - session.lastObserved >= 200) {
                            session.lastObserved = now
                            observeWindow(session)
                        }
                        if (active !== session) break
                        val joining = session.joining != null && session.joining === NetplayAutomation.plan.value?.azaharLaunch
                        val frame = session.timing.frame(session.nonce, now, joining) ?: break
                        if (frame.finished) {
                            close(cancel = frame.cancelLaunch || session.returning)
                            break
                        }
                        for (surface in session.surfaces) {
                            if (surface.params.alpha != frame.alpha) {
                                surface.params.alpha = frame.alpha
                                surface.manager.updateViewLayout(surface.view, surface.params)
                            }
                        }
                        delay(if (session.state.started) 16 else 50)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (active === session) close(cancel = session.visible.isCompleted)
                    }
                }
            }
            session
        } catch (_: Exception) {
            close(cancel = false)
            null
        }
    }

    fun onWindowsChanged() {
        val session = active ?: return
        runCatching { observeWindow(session) }.onFailure { if (active === session) close(cancel = session.visible.isCompleted) }
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (active == null || event.keyCode !in setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE)) return false
        if (event.action == KeyEvent.ACTION_UP) returnToCaller()
        return true
    }

    private fun returnToCaller() {
        val session = active ?: return
        if (!session.state.started) { close(cancel = true); return }
        val intent = service.packageManager.getLaunchIntentForPackage(service.packageName)
        if (intent == null) { close(cancel = true); return }
        session.returning = true
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(session.displayId).toBundle()
        runCatching { service.startActivity(intent, options) }.onFailure { close(cancel = true) }
    }

    private fun observeWindow(session: Session) {
        if (active !== session || session.state.closed) return
        val windows = service.windowsOnAllDisplays[session.displayId].orEmpty()
        try {
            val foreground = windows.firstOrNull { it.isFocused && it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
                ?: windows.firstOrNull { it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            val root = foreground?.root ?: return
            try {
                val packageName = root.packageName?.toString()
                if (session.returning && packageName == service.packageName) {
                    session.returning = false
                    close(cancel = true)
                    return
                }
                if (!session.state.foreground(packageName)) { close(cancel = true); return }
                if (packageName == session.target) {
                    val currentUid = runCatching { service.packageManager.getApplicationInfo(packageName, 0).uid }.getOrNull()
                    if (currentUid != session.uid) close(cancel = true)
                }
            } finally { root.recycle() }
        } finally { windows.forEach { it.recycle() } }
    }

    private fun close(cancel: Boolean) {
        val session = active ?: return
        active = null
        session.state.close()
        session.timing.close()
        session.commits.close()
        session.job?.cancel()
        if (cancel) session.visible.cancel() else session.visible.complete(false)
        session.surfaces.forEach { runCatching { it.manager.removeViewImmediate(it.view) } }
        runCatching {
            service.serviceInfo = service.serviceInfo.apply {
                packageNames = priorPackages
                eventTypes = priorEvents
                flags = priorFlags
            }
        }
        if (receiverRegistered) {
            runCatching { service.unregisterReceiver(screenOff) }
            receiverRegistered = false
        }
        if (cancel && session.joining != null && session.joining === NetplayAutomation.plan.value?.azaharLaunch) {
            NetplayAutomation.report(NetplayProgress.Failed(service.getString(R.string.err_launch)))
        }
        if (cancel) session.onCancel()
    }

    fun destroy() {
        close(cancel = active?.visible?.isCompleted == true)
        scope.cancel()
    }

    fun interrupt() { close(cancel = true) }
}
