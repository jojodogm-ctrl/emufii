package eu.emufii.app.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.AndroidUiDispatcher
import eu.emufii.app.settings.AppLanguage
import eu.emufii.app.settings.AppTheme
import eu.emufii.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * A theme or a language swapped under a picture of the screen as it was, which then fades out: the whole tree
 * recomposing in new colours or words took several frames on the Thor, and showed them half done.
 */
object ScreenFade {
    private val shots = androidx.compose.runtime.mutableStateMapOf<Boolean, ImageBitmap>()

    /** The rear panel's window while it is up: its picture is taken with the top screen's, so both fade together. */
    var panelWindow: android.view.Window? = null

    /** The theme the screens draw in: it changes under the pictures, never before they are taken. */
    var shownTheme by mutableStateOf<AppTheme?>(null)
    private val alpha = Animatable(1f)
    private val lock = Mutex()

    // Not a screen's scope: the settings face that asked closes at once, and a fade cut halfway left its picture up.
    // AndroidUiDispatcher carries the frame clock the fade and the waits run on.
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)

    fun around(activity: Activity, moving: Boolean, change: () -> Unit, settled: suspend () -> Unit = {}, durationMs: Int = FADE_MS) {
        if (!moving) {
            change()
            return
        }
        scope.launch {
            lock.withLock {
                val picture = activity.window?.let { capture(it) }
                if (picture == null) {
                    change()
                    return@withLock
                }
                val panel = panelWindow?.let { capture(it) }
                try {
                    alpha.snapTo(1f)
                    shots[false] = picture
                    if (panel != null) shots[true] = panel
                    frames(2)
                    change()
                    withTimeoutOrNull(SETTLE_MS) { settled() }
                    frames(2)
                    alpha.animateTo(0f, tween(durationMs, easing = Ease.Out))
                } finally {
                    shots.clear()
                }
            }
        }
    }

    /** Android 13 applies a per-app language as a configuration change, a moment after it is asked for. */
    fun language(activity: Activity, moving: Boolean, store: SettingsStore, to: AppLanguage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            store.setLanguage(to)
            activity.recreate()
            return
        }
        val before = activity.resources.configuration.locales
        around(activity, moving, change = { store.setLanguage(to) }, settled = {
            while (activity.resources.configuration.locales == before) withFrameNanos { }
        })
    }

    /** Over everything of its window; [panel] for the rear panel's own. */
    @Composable
    fun Host(panel: Boolean = false) {
        val picture = shots[panel] ?: return
        Image(
            picture,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = ScreenFade.alpha.value }
        )
    }

    private suspend fun frames(n: Int) = repeat(n) { withFrameNanos { } }

    private suspend fun capture(window: android.view.Window): ImageBitmap? {
        val view = window.decorView
        if (view.width <= 0 || view.height <= 0) return null
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val ok = suspendCancellableCoroutine { cont ->
            runCatching {
                PixelCopy.request(window, bitmap, { result -> cont.resume(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
            }.onFailure { cont.resume(false) }
        }
        if (!ok) {
            bitmap.recycle()
            return null
        }
        // Uploaded off the main thread: a software bitmap the size of the screen went up on the first frame it drew.
        return withContext(Dispatchers.Default) {
            val hardware = bitmap.copy(Bitmap.Config.HARDWARE, false)
            if (hardware != null) bitmap.recycle()
            (hardware ?: bitmap).asImageBitmap()
        }
    }

    const val FADE_MS = 320
    private const val SETTLE_MS = 900L
}
