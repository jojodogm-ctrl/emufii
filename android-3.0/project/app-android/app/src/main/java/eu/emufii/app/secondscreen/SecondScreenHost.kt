package eu.emufii.app.secondscreen

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.LocaleList
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.graphicsLayer
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.GlassPane
import eu.emufii.app.ui.LocalReturningFromSettings
import eu.emufii.app.ui.PageGlass
import eu.emufii.app.ui.ScreenEnter
import eu.emufii.app.ui.ScreenExit
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.LocalNavLayer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.Modifier
import eu.emufii.app.ui.sky.PANEL_TINT_MS
import eu.emufii.app.ui.sky.SkyBackdrop
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.handoff.LaunchMaskBridge
import eu.emufii.app.library.NowPlaying
import eu.emufii.app.library.PlayLog
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.dual.PanelStage
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavPanel
import eu.emufii.app.ui.theme.EmufiiTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SecondScreenHost(enabled: Boolean) {
    val context = LocalContext.current
    val locales = LocalConfiguration.current.locales
    val display by rememberPresentationDisplay()
    val foreground by AppForeground.shown.collectAsState()
    val model by SecondScreen.model.collectAsStateWithLifecycle()
    val playing = shownPlaying()
    val hleActive by eu.emufii.dshle.DsHleRuntime.active.collectAsStateWithLifecycle()

    val interactive = PanelLent.upperApp
    val wanted = secondScreenWanted(enabled, foreground, model, playing != null, interactive) && !PanelLent.lent && !hleActive

    // Setting off, app left, or panel gone must take the window down alike. The parent is not a reason: the
    // onboarding and the shell each give their own, and taking the window down between them blanked the panel.
    val parent = PanelStage.parent
    val shownOn = remember { arrayOfNulls<EmufiiPresentation>(1) }
    SideEffect {
        shownOn[0]?.let { presentation ->
            parent?.let(presentation::reparent)
            presentation.interactive = interactive
        }
    }
    DisposableEffect(display, wanted, locales) {
        val target = display
        if (!wanted || target == null) return@DisposableEffect onDispose {}

        val presentation = EmufiiPresentation(context, target, locales).apply { this.interactive = interactive }
        shownOn[0] = presentation
        // A display can go dark between being listed and being shown.
        val shown = runCatching { presentation.show() }.isSuccess
        val unregisterDisplay = if (shown) LaunchMaskBridge.registerDisplay(target.displayId) else null

        onDispose {
            if (shownOn[0] === presentation) shownOn[0] = null
            unregisterDisplay?.invoke()
            if (shown) runCatching { presentation.dismiss() }
            presentation.release()
        }
    }
}

/**
 * The panel given to an app the player opened there: Emufii's own window steps aside, or it stood over the app. It
 * comes back once Emufii has the focus again, the app closed or the player back on the top screen.
 */
internal object PanelLent {
    var lent by mutableStateOf(false)
    var upperApp by mutableStateOf(false)
        private set

    fun opened(onPanel: Boolean) {
        if (onPanel) lent = true else upperApp = true
    }

    fun returnToTop() {
        upperApp = false
        lent = false
    }
}

fun secondScreenWanted(
    enabled: Boolean,
    foreground: Boolean,
    model: SecondScreenModel,
    playing: Boolean = false,
    upperApp: Boolean = false,
): Boolean = enabled && (foreground || playing || upperApp || model is SecondScreenModel.InSession)

/**
 * The game the emulator holds, when the player wants it shown and the console leaves the panel free. Collected
 * without the lifecycle: it is set in `onStop`, when a lifecycle-bound collector has just paused.
 */
@Composable
private fun shownPlaying(): NowPlaying? {
    val context = LocalContext.current
    val wanted by remember(context) { SettingsStore.get(context).nowPlaying }.collectAsState()
    val playing by PlayLog.playing.collectAsState()
    return playing?.takeIf { wanted && it.fitsPanel() }
}

private class EmufiiPresentation(
    context: Context,
    display: Display,
    private val appLocales: LocaleList,
) : Presentation(context, display) {

    private val owner = SecondScreenWindowOwner()
    private var view: ComposeView? = null
    private var parentNow: androidx.compose.runtime.CompositionContext? = null

    var interactive = false
        set(value) {
            if (field == value) return
            field = value
            updateFocusability()
        }

    private fun updateFocusability() {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (interactive) window?.clearFlags(flags) else window?.addFlags(flags)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (interactive && hasFocus) Nav.resumed()
        if (interactive && !hasFocus) Nav.keysLost()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val root = window?.decorView
        if (!interactive || root == null) return super.dispatchKeyEvent(event)
        return Nav.pre(event, root) || super.dispatchKeyEvent(event) || Nav.post(event, root)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val root = window?.decorView
        return (interactive && root != null && Nav.motion(event, root)) || super.dispatchGenericMotionEvent(event)
    }

    /** Same window, the composition moved under the new parent: the panel never leaves the screen. */
    fun reparent(parent: androidx.compose.runtime.CompositionContext) {
        if (parentNow === parent) return
        parentNow = parent
        view?.setParentCompositionContext(parent)
    }

    /** A `Presentation` is a `Dialog`, and a `Dialog` closes on back. */
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (interactive) window?.decorView?.let(Nav::backFromSystem)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        updateFocusability()

        val panelContext = context.createConfigurationContext(Configuration().apply { setLocales(appLocales) })
        val library = ComposeView(panelContext).apply {
            PanelStage.parent?.let {
                parentNow = it
                setParentCompositionContext(it)
            }
            setContent { SecondScreenSurface() }
        }
        this.view = library
        val playback = ComposeView(panelContext).apply { visibility = View.INVISIBLE }
        val panel = FrameLayout(panelContext).apply {
            addView(library, MATCH_PARENT, MATCH_PARENT)
            addView(playback, MATCH_PARENT, MATCH_PARENT)
        }
        owner.attachTo(panel)
        // The launcher stops its frame clock when the emulator takes the top screen.
        playback.setContent {
            val playing = shownPlaying()
            val settings = remember { SettingsStore.get(panelContext) }
            if (playing != null) {
                val model by SecondScreen.model.collectAsStateWithLifecycle()
                PanelTheme(settings) { NowPlayingFace(playing, (model as? SecondScreenModel.InSession)?.code) }
            }
            val dimming by settings.panelDimming.collectAsState()
            val shade = remember(dimming) {
                if (dimming > 0f) ColorDrawable(android.graphics.Color.BLACK).apply {
                    alpha = (dimming * 255f).toInt()
                } else null
            }
            SideEffect {
                if (panel.foreground !== shade) panel.foreground = shade
                library.visibility = if (playing == null) View.VISIBLE else View.INVISIBLE
                playback.visibility = if (playing == null) View.INVISIBLE else View.VISIBLE
            }
        }
        setContentView(panel)
        eu.emufii.app.ui.ScreenFade.panelWindow = window
    }

    override fun onStop() {
        if (eu.emufii.app.ui.ScreenFade.panelWindow === window) eu.emufii.app.ui.ScreenFade.panelWindow = null
        super.onStop()
    }

    fun release() = owner.detach()
}

@Composable
private fun SecondScreenSurface() {
    eu.emufii.app.ui.QuietSemantics()
    val context = LocalContext.current
    val panelView = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(context, panelView) {
        PanelStage.context = context
        PanelStage.view = panelView
        onDispose {
            if (PanelStage.context === context) PanelStage.context = null
            if (PanelStage.view === panelView) PanelStage.view = null
        }
    }
    val settings = remember(context) { SettingsStore.get(context) }
    val published by SecondScreen.model.collectAsStateWithLifecycle()
    val aside by SecondScreen.aside.collectAsStateWithLifecycle()

    /** The resting face waits: switching front screens is not atomic. */
    var model by remember { mutableStateOf(published) }
    LaunchedEffect(published, aside) {
        if (published is SecondScreenModel.Idle &&
            model !is SecondScreenModel.Idle &&
            aside == null
        ) {
            delay(IDLE_GRACE_MS)
        }
        model = published
    }

    PanelTheme(settings) {
        val results = PanelStage.results
        androidx.compose.foundation.layout.Box {
            if (results != null) androidx.compose.runtime.CompositionLocalProvider(
                androidx.activity.compose.LocalActivityResultRegistryOwner provides results
            ) { PanelSurface(model) } else PanelSurface(model)
            eu.emufii.app.ui.ScreenFade.Host(panel = true)
        }
    }
}

@Composable
private fun PanelTheme(settings: SettingsStore, content: @Composable () -> Unit) {
    val wanted by settings.theme.collectAsStateWithLifecycle()
    val theme = eu.emufii.app.ui.ScreenFade.shownTheme ?: wanted
    EmufiiTheme(darkTheme = theme.isDark(androidx.compose.foundation.isSystemInDarkTheme()), oled = theme.isOled, content = content)
}

@Composable
private fun PanelSurface(model: SecondScreenModel) {
    NavPanel {
        // Composed under the app's locals, drawn in another window: none of the top screen's panes reaches the panel.
        GlassPane(null) {
            val staged = PanelStage.newest
            val face = if (staged != null) PanelShows.Staged(staged) else PanelShows.Published(model)
            val over = PanelStage.overlay
            // What is laid over the faces frosts them, unless it covers them whole: they are recorded only meanwhile.
            val faces = if (over == null || eu.emufii.app.ui.sky.oledInk()) null else eu.emufii.app.ui.rememberWalledPane(eu.emufii.app.ui.screens.library.roomWall())
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = if (PanelStage.covered) 0f else 1f }
                    .then(faces?.let { Modifier.layerBackdrop(it) } ?: Modifier)
            ) { PanelFaces(face) }
            GlassPane(faces.takeUnless { PanelStage.covered }) { over?.invoke() }
            PanelVeil()
        }
    }
}

/** The splash's field over the panel: what composes under it stays out of sight and out of reach until the app is up. */
@Composable
private fun PanelVeil() {
    val veiled = eu.emufii.app.ui.nav.Nav.veiled
    // Out of the onboarding the panel dissolves into the loading screen with the top one, rather than cutting to it.
    val veilIn = if (eu.emufii.app.ui.SplashGate.fromOnboarding) VEIL_FROM_ONBOARDING_MS else 0
    val shown by androidx.compose.animation.core.animateFloatAsState(
        if (veiled) 1f else 0f,
        tween(if (veiled) veilIn else VEIL_OUT_MS),
        label = "panel-veil"
    )
    if (shown == 0f) return
    // The splash's own field in the theme's colour, so the two screens load as one.
    val field = when {
        eu.emufii.app.ui.theme.LocalEmufiiOledTheme.current -> Color.Black
        eu.emufii.app.ui.theme.LocalEmufiiDarkTheme.current -> themeColor("secondscreen.panel-veil-dark", 0xFF090711)
        else -> themeColor("secondscreen.panel-veil-light", 0xFFF1EFEA)
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown }
            .background(field)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            },
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(eu.emufii.app.R.drawable.emufii_logo_v3),
            contentDescription = null,
            modifier = Modifier.size(132.dp)
        )
    }
}

private const val VEIL_OUT_MS = 420
private const val VEIL_FROM_ONBOARDING_MS = 620

/** What a face of the panel shows, as data: a face kept under the next one must not draw the next one's content. */
private sealed interface PanelShows {
    val key: Any

    class Staged(val entry: PanelStage.Entry) : PanelShows {
        override val key: Any get() = entry
    }

    class Published(val model: SecondScreenModel) : PanelShows {
        override val key: Any get() = Published::class
    }
}

@Composable
private fun PanelShown(shows: PanelShows) {
    when (shows) {
        // The bottom screen's sky: the planet's edge low across it, an eclipse under the carousel.
        is PanelShows.Staged -> BoxWithConstraints(Modifier.fillMaxSize()) {
            val sky = rememberLayerBackdrop().takeIf { shows.entry.backdrop }
            if (sky != null) {
                SkyBackdrop(Modifier.fillMaxSize().layerBackdrop(sky), horizon = maxHeight.value * PANEL_HORIZON, cover = false, tintMs = PANEL_TINT_MS)
            }
            PageGlass(sky, hidden = false) {
                shows.entry.content.value()
                eu.emufii.app.ui.sky.PanelStatusOver()
            }
        }
        is PanelShows.Published -> PageGlass(null, hidden = false) {
            SecondScreenContent(shows.model)
            eu.emufii.app.ui.sky.PanelStatusOver()
        }
    }
}

private class PanelFace(val key: Any, var shows: PanelShows, initialAlpha: Float) {
    val shown = Animatable(initialAlpha)
}

/**
 * The panel's page changes as the top screen's does: the new one dissolves in over the old, which stays whole under it
 * until covered, so the room never dims between two and nothing is cut. The old one's stops leave the navigator at once.
 */
@Composable
private fun PanelFaces(shows: PanelShows) {
    val moving = eu.emufii.app.ui.rememberAnimationsEnabled()
    val layer = LocalNavLayer.current
    val uncoverLibrary = LocalReturningFromSettings.current
    val faces = remember { mutableStateListOf<PanelFace>() }
    val front = remember(shows.key) {
        faces.firstOrNull { it.key == shows.key } ?: if (uncoverLibrary) {
            // The video wallpaper has its own surface. Uncover it from above so it never punches through a translucent carousel.
            PanelFace(shows.key, shows, 1f).also { faces.add(0, it) }
        } else {
            PanelFace(shows.key, shows, if (faces.isEmpty() || !moving) 1f else 0f).also(faces::add)
        }
    }
    front.shows = shows
    // Back during a dissolve uncovers the same page under the partially visible one.
    val covering = remember(front) { faces.drop(faces.indexOf(front) + 1) }
    val hold = remember(front) {
        derivedStateOf { covering.fold(front.shown.value) { visible, face -> visible * (1f - face.shown.value) } < RING_AT }
    }
    LaunchedEffect(front, moving) {
        if (moving) coroutineScope {
            for (face in covering) launch { face.shown.animateTo(0f, ScreenExit) }
            if (front.shown.value < 1f) front.shown.animateTo(1f, ScreenEnter)
        } else front.shown.snapTo(1f)
        faces.retainAll { it === front }
    }
    Box(Modifier.fillMaxSize()) {
        for (face in faces) key(face.key) {
            val on = face === front
            if (moving || on) CompositionLocalProvider(LocalNavLayer provides layer.takeIf { on }, LocalNavHold provides hold) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = face.shown.value }) { PanelShown(face.shows) }
            }
        }
    }
}

private const val RING_AT = 0.4f

private const val IDLE_GRACE_MS = 400L
private const val PANEL_HORIZON = 0.80f
