package eu.emufii.app.secondscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.mpds.online.VirtualPanel

// Found by FLAG_PRESENTATION, never by id: firmware may renumber the display.
@Composable
fun rememberPresentationDisplay(): State<Display?> {
    val context = LocalContext.current
    val manager = remember(context) {
        context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    }
    val state = remember(manager) { mutableStateOf(manager.presentationDisplay()) }

    DisposableEffect(manager) {
        val listener = manager.watchDisplays { state.value = manager.presentationDisplay() }
        state.value = manager.presentationDisplay()
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    return state
}

@Composable
internal fun rememberPanelLayout(): State<Boolean> {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager }
    val dual = rememberSaveable { mutableStateOf(manager.presentationDisplay() != null) }

    DisposableEffect(context, manager) {
        val power = context.getSystemService(PowerManager::class.java)
        val handler = Handler(Looper.getMainLooper())
        val layout = PanelLayout(dual)
        val refresh = object : Runnable {
            override fun run() {
                handler.removeCallbacks(this)
                val awake = power?.isInteractive != false &&
                    manager.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON
                layout.update(manager.presentationDisplay() != null, awake, SystemClock.uptimeMillis())
                    ?.let { handler.postAtTime(this, it) }
            }
        }
        val listener = manager.watchDisplays { refresh.run() }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh.run()
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh.run()

        onDispose {
            context.unregisterReceiver(receiver)
            manager.unregisterDisplayListener(listener)
            handler.removeCallbacks(refresh)
        }
    }
    return dual
}

internal class PanelLayout(private val dual: MutableState<Boolean>) {
    // A saved layout can be restored while the lower screen is still waking.
    private var waking = true
    private var fallbackAt: Long? = null

    fun update(panelOn: Boolean, awake: Boolean, now: Long): Long? {
        if (!awake) waking = true
        if (panelOn) {
            dual.value = true
            waking = !awake
        }
        if (panelOn || !awake || !dual.value) {
            fallbackAt = null
            return null
        }
        val grace = if (waking) PANEL_WAKE_MS else PANEL_LOSS_MS
        val deadline = fallbackAt ?: (now + grace).also { fallbackAt = it }
        if (now < deadline) return deadline
        dual.value = false
        waking = false
        fallbackAt = null
        return null
    }
}

private const val PANEL_WAKE_MS = 1_500L
private const val PANEL_LOSS_MS = 150L

internal fun DisplayManager.watchDisplays(changed: () -> Unit): DisplayManager.DisplayListener {
    val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = changed()
        override fun onDisplayRemoved(displayId: Int) = changed()
        override fun onDisplayChanged(displayId: Int) = changed()
    }
    registerDisplayListener(listener, null)
    return listener
}

/** The rear panel's display id, null without one. */
internal fun panelDisplayId(context: android.content.Context): Int? =
    context.getSystemService(DisplayManager::class.java)?.presentationDisplay()?.displayId

internal fun appDisplayId(panel: Int?, upperApp: Boolean, preferPanel: Boolean): Int =
    if (upperApp || preferPanel) panel ?: Display.DEFAULT_DISPLAY else Display.DEFAULT_DISPLAY

/** Skip STATE_OFF displays: showing a Presentation on one throws. */
private fun DisplayManager.presentationDisplay(): Display? =
    getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        .firstOrNull {
            it.isValid && it.state == Display.STATE_ON &&
                (it.isBuiltIn() || VirtualPanel.accepts(it, eu.emufii.app.BuildConfig.DEBUG))
        }

// Casting, screen mirroring and some recorders add a presentation display too: a
// single-screen phone then showed its session as a rear panel's bottom screen.
// Display.getType is hidden; TYPE_INTERNAL is 1. Unreadable: keep the old behaviour.
private fun Display.isBuiltIn(): Boolean =
    runCatching { Display::class.java.getMethod("getType").invoke(this) as Int == 1 }
        .getOrDefault(true)
