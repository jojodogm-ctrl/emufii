package eu.emufii.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize

/**
 * Drawn over the whole app, rail included, in the app's own window. A dialog is a window of its own on the same
 * UI thread: under a launch's scene, the app, the panel and the dialog took turns, and the dialog drew 38 frames
 * a second.
 */
object ScreenOverlay {
    internal class Entry(val content: State<@Composable () -> Unit>)

    private val entries = mutableStateListOf<Entry>()

    internal val shown: (@Composable () -> Unit)?
        get() = entries.lastOrNull()?.content?.value

    internal fun push(entry: Entry) {
        entries += entry
    }

    internal fun remove(entry: Entry) {
        entries -= entry
    }
}

@Composable
fun OverAll(content: @Composable () -> Unit) {
    // A layer that puts its content here has its ring drawn here, over it: left where the layer is composed, under the
    // page, the ring hid behind its own plate (Tab order, the notch panel). A layer already drawing it elsewhere keeps it.
    val layer = eu.emufii.app.ui.nav.LocalNavLayer.current
    val own = remember(layer) { layer?.takeIf { it.planes == 0 } }
    val shown: @Composable () -> Unit = if (own == null) content else {
        {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                content()
                androidx.compose.runtime.CompositionLocalProvider(eu.emufii.app.ui.nav.LocalNavLayer provides own) {
                    eu.emufii.app.ui.nav.NavCursorPlane(androidx.compose.ui.Modifier.fillMaxSize())
                }
            }
        }
    }
    val latest = rememberUpdatedState(shown)
    val entry = remember { ScreenOverlay.Entry(latest) }
    DisposableEffect(entry) {
        ScreenOverlay.push(entry)
        onDispose { ScreenOverlay.remove(entry) }
    }
}

/** Observable: something plays over the app and wants every frame; the backdrop's slow drifts hold still. */
object MotionHold {
    var held by mutableStateOf(false)
}
