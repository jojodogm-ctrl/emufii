package eu.emufii.app.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import java.io.File

/**
 * Keeps HWUI's RenderThread off the slowest cluster. On the Thor the scheduler ran every frame of a
 * popup opening on the little cores, 14 ms of RenderThread where a mid core took 5, and HWUI's own hint session did
 * not move it; a hint session of ours (half a frame's target) did not either. A device with one cluster is left alone.
 * The main thread stays free: every thread it starts afterwards would inherit the mask.
 */
object FrameBoost {
    private val loaded = runCatching { System.loadLibrary("emufii_ui") }.isSuccess
    private val mask: Long by lazy { fastCores(includeFastest = true) }
    private val middle: Long by lazy { fastCores(includeFastest = false) }

    /** On the main thread, after a window has drawn. Again on every resume: a cgroup change resets the mask. */
    fun apply() {
        if (!loaded || mask == 0L) return
        renderThreadTid()?.let { tid -> runCatching { pin(tid, mask) } }
    }

    /** On pause: a mask kept in the background would hold the panel's frames to the cores an emulator wants. */
    fun release() {
        if (!loaded || mask == 0L) return
        renderThreadTid()?.let { tid -> runCatching { pin(tid, ALL) } }
    }

    internal fun <T> onMiddleCores(work: () -> T): T {
        if (!loaded || middle == 0L) return work()
        val previous = affinity()
        val allowed = previous and middle
        if (allowed == 0L || allowed == previous || !pin(0, allowed)) return work()
        return try {
            work()
        } finally {
            pin(0, previous)
        }
    }

    private external fun pin(tid: Int, mask: Long): Boolean
    private external fun affinity(): Long

    private fun fastCores(includeFastest: Boolean): Long {
        val speeds = (0 until 64).asSequence().map { cpu ->
            runCatching { File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
        }.takeWhile { it != null }.filterNotNull().toList()
        val slowest = speeds.minOrNull() ?: return 0L
        val fastest = speeds.maxOrNull() ?: return 0L
        return speeds.foldIndexed(0L) { cpu, mask, speed ->
            if (speed > slowest && (includeFastest || speed < fastest)) mask or (1L shl cpu) else mask
        }
    }

    // The lowest of that name: a WebView started later brings threads called RenderThread too.
    private fun renderThreadTid(): Int? =
        File("/proc/self/task").listFiles()?.mapNotNull { task ->
            task.name.toIntOrNull()?.takeIf { runCatching { File(task, "comm").readText().trim() }.getOrNull() == "RenderThread" }
        }?.minOrNull()

    private const val ALL = -1L
}

/**
 * Compose answers any enabled accessibility service by sweeping its whole tree for changes every 100 ms, and
 * Emufii's own (the emulator drivers, which never read Emufii) is always on: a fifth of the idle main thread on the
 * Thor, more under every animation. Spaced to a second unless a screen reader explores by touch.
 */
@Composable
fun QuietSemantics() {
    val view = LocalView.current
    DisposableEffect(view) {
        val root = view as? ViewRootForTest
        val manager = view.context.getSystemService(AccessibilityManager::class.java)
        val apply = { exploring: Boolean -> root?.setAccessibilityEventBatchIntervalMillis(if (exploring) SWEEP_READER_MS else SWEEP_MS) }
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { apply(it) }
        apply(manager?.isTouchExplorationEnabled == true)
        manager?.addTouchExplorationStateChangeListener(listener)
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
}

private const val SWEEP_MS = 1_000L
private const val SWEEP_READER_MS = 100L
