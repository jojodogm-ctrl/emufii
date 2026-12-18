package eu.emufii.app.ui.screens.library

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.media.AudioManager
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.nav.Nav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal fun jingleBrowseDelay(quietMs: Long = 2_500L): Long =
    if (ShelfFinger.down) quietMs else (Nav.lastInputAt + quietMs - SystemClock.uptimeMillis()).coerceAtLeast(0L)

/** The two games on each side, the way the player is heading first: every console whose jingle is prepared. */
internal fun jingleNeighbors(games: List<Rom>, index: Int, direction: Int): List<Rom> =
    listOf(index + direction, index - direction, index + 2 * direction, index - 2 * direction)
        .mapNotNull(games::getOrNull)
        .filter { eu.emufii.app.artwork.GameJingles.preparesOnSelection(it.console) }

/** All calls run on the UI thread. The capture service still owns its single worker. */
internal class NeighborJingle(private val scope: CoroutineScope, private val prepare: suspend (Rom) -> Unit) {
    private class Capture(var from: Rom?, val neighbor: Rom, val job: Job)
    private var capture: Capture? = null

    fun start(from: Rom, neighbor: Rom): Job {
        capture?.job?.cancel()
        return scope.launch { prepare(neighbor) }.also { capture = Capture(from, neighbor, it) }
    }

    fun keepRelevant(selected: Rom?, neighbors: List<Rom>) {
        val active = capture ?: return
        if (active.neighbor.sameJingle(selected)) {
            // Once selected it is the foreground capture. Leaving, including going back, cancels it.
            active.from = null
            return
        }
        if (active.from?.sameJingle(selected) == true && neighbors.any { active.neighbor.sameJingle(it) }) return
        active.job.cancel()
        capture = null
    }
}

internal fun Rom.sameJingle(other: Rom?) = other != null &&
    libraryKey == other.libraryKey && preferenceKey == other.preferenceKey

internal fun canPrecomputeJingle(context: Context): Boolean {
    val power = context.getSystemService(PowerManager::class.java) ?: return true
    return !power.isPowerSaveMode && power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE
}

@Composable
internal fun mediaStreamAudible(context: Context): Boolean {
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    fun audible() = audio != null && !audio.isStreamMute(AudioManager.STREAM_MUSIC) &&
        audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0
    var value by remember(audio) { mutableStateOf(audible()) }
    DisposableEffect(context, audio) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { value = audible() }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION").apply {
            addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        value = audible()
        onDispose { context.unregisterReceiver(receiver) }
    }
    return value
}
