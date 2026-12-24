package eu.emufii.app.ui.dual

import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import eu.emufii.app.ui.nav.LocalNavLayer
import eu.emufii.app.ui.nav.NavPanel

/**
 * Single: one screen, and it carries everything; a player without the rear panel loses nothing. Dual: the
 * panel is on, so a page may lighten its top screen (bigger art, fewer panels) and move information and
 * controls down with [DualPanel].
 */
enum class ScreenMode { Single, Dual }

val LocalScreenMode = compositionLocalOf { ScreenMode.Single }

/** What the rear panel shows: the newest [DualPanel] composed, else the published `SecondScreenModel`. */
object PanelStage {
    internal class Entry(
        val content: State<@Composable () -> Unit>,
        val backdrop: Boolean = true,
        val opaque: State<Boolean>? = null,
        val active: State<Boolean>? = null,
    )

    private val entries = mutableStateListOf<Entry>()
    private val overlays = mutableStateListOf<Entry>()

    /**
     * The app's composition, so the panel inherits its locals (theme, sky, compat, the navigator's page
     * layer). Set during composition: the panel window is created in an effect that runs before any of ours,
     * and recreated once if it was opened before the app had one (onboarding).
     */
    internal var parent: CompositionContext? by mutableStateOf(null)

    /** The activity's result registry: the panel's window is not the activity's, and a file picker opened there needs it. */
    internal var results: androidx.activity.result.ActivityResultRegistryOwner? = null

    /** The panel's own context, for views made ahead of time that will be shown there. */
    internal var context: android.content.Context? by mutableStateOf(null)

    /** The panel's root view: its size is where a launch lays its scene out. */
    internal var view: android.view.View? = null

    internal val shown: (@Composable () -> Unit)?
        get() = newest?.content?.value

    internal val newest: Entry?
        get() = entries.lastOrNull { it.active?.value != false } ?: entries.lastOrNull()

    internal fun push(entry: Entry) {
        entries += entry
    }

    internal fun remove(entry: Entry) {
        entries -= entry
    }

    /** Drawn over whatever the panel shows, which stays there under it. */
    internal val overlay: (@Composable () -> Unit)?
        get() = overlays.lastOrNull()?.content?.value

    internal fun pushOverlay(entry: Entry) {
        overlays += entry
    }

    internal fun removeOverlay(entry: Entry) {
        overlays -= entry
    }

    /** An overlay drawn whole over the panel: the page under it is not drawn at all, its frames cost nothing. */
    internal val covered: Boolean
        get() = overlays.lastOrNull()?.opaque?.value == true
}

/** Once, in the app's content, under every provider the panel's pages need. */
@Composable
fun ProvidePanelParent() {
    val context = rememberCompositionContext()
    if (PanelStage.parent !== context) PanelStage.parent = context
    PanelStage.results = androidx.activity.compose.LocalActivityResultRegistryOwner.current
}

/**
 * In [ScreenMode.Dual], [content] fills the rear panel while this is composed; the newest wins, so a dialog
 * can take the panel over and give it back. In Single it does nothing: the page must show all of it itself.
 * Stops inside take `navTarget`/`skyTap` as anywhere else: the navigator places the panel below the top screen.
 */
@Composable
fun DualPanel(backdrop: Boolean = true, active: Boolean = true, content: @Composable () -> Unit) {
    if (LocalScreenMode.current != ScreenMode.Dual) return
    val latest = rememberUpdatedState(content)
    val current = rememberUpdatedState(active)
    val entry = remember(backdrop) { PanelStage.Entry(latest, backdrop, active = current) }
    DisposableEffect(entry) {
        PanelStage.push(entry)
        onDispose { PanelStage.remove(entry) }
    }
}

/**
 * Like [DualPanel], but over the panel's page instead of in its place: the page goes on showing under it, and stays
 * composed. While [opaque] holds, the overlay covers it whole and the page is not drawn.
 */
@Composable
fun DualOverlay(opaque: State<Boolean>? = null, content: @Composable () -> Unit) {
    if (LocalScreenMode.current != ScreenMode.Dual) return
    val latest = rememberUpdatedState(content)
    val entry = remember(opaque) { PanelStage.Entry(latest, opaque = opaque) }
    DisposableEffect(entry) {
        PanelStage.pushOverlay(entry)
        onDispose { PanelStage.removeOverlay(entry) }
    }
}

/** For a page's own layout: `if (dualScreen()) …` reads better than comparing the local. */
@Composable
fun dualScreen(): Boolean = LocalScreenMode.current == ScreenMode.Dual

@Composable
internal fun PanelWindow(window: FrameLayout, content: @Composable () -> Unit) {
    val parent = rememberCompositionContext()
    val home = LocalNavLayer.current
    val latest = rememberUpdatedState(content)
    DisposableEffect(window, parent, home) {
        val view = ComposeView(window.context).apply {
            setParentCompositionContext(parent)
            setContent { NavPanel(home = home) { eu.emufii.app.ui.PageGlass(null, hidden = false) { latest.value() } } }
        }
        window.addView(view)
        onDispose {
            window.removeView(view)
            view.disposeComposition()
        }
    }
}
