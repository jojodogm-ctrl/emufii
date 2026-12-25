package eu.emufii.app.ds

import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mpds.online.DsView
import eu.emufii.video.VideoPreferences
import eu.emufii.app.R
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.dual.LocalScreenMode
import eu.emufii.app.ui.dual.ScreenMode
import eu.emufii.app.ui.glass
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavRoot
import eu.emufii.app.ui.notify.NoticeHost
import eu.emufii.app.ui.sky.ProvideSkyLayout
import eu.emufii.app.ui.theme.EmufiiTheme
import eu.emufii.dshle.DsHleRuntime
import eu.emufii.dshle.DsMicState
import eu.emufii.dshle.DsRuntimeAction
import eu.emufii.dshle.DsRuntimeControls
import eu.emufii.dshle.DsRuntimeUiState
import eu.emufii.dshle.DsScreenArrangement
import eu.emufii.dsnemul.DsNemulRuntime

object DsPlayerUi {
    private fun immersive(window: Window) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    fun install() {
        DsNemulRuntime.singleScreenView = { activity, controls ->
            immersive(activity.window)
            ComposeView(activity).apply {
                setContent {
                    val settings = remember { SettingsStore.get(activity) }
                    val theme by settings.theme.collectAsStateWithLifecycle()
                    EmufiiTheme(darkTheme = theme.isDark(isSystemInDarkTheme()), oled = theme.isOled) {
                        SilverPlayer(controls)
                    }
                }
            }
        }
        DsNemulRuntime.launchView = { context, launch, lower, cancel ->
            ComposeView(context).apply {
                setContent {
                    val settings = remember { SettingsStore.get(context) }
                    val theme by settings.theme.collectAsStateWithLifecycle()
                    val state by launch.collectAsStateWithLifecycle()
                    EmufiiTheme(darkTheme = theme.isDark(isSystemInDarkTheme()), oled = theme.isOled) {
                        val message = when (state.phase) {
                            DsNemulRuntime.LaunchPhase.Starting -> R.string.ds_hle_starting
                            DsNemulRuntime.LaunchPhase.Syncing -> R.string.ds_player_syncing
                            DsNemulRuntime.LaunchPhase.Reconnecting -> R.string.ds_player_reconnecting
                        }
                        DsLaunchOverlay(state.visible, state.dual, lower, message, cancel = cancel)
                    }
                }
            }
        }
        DsHleRuntime.installUi(factory = { activity, controls ->
            immersive(activity.window)
            ComposeView(activity).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    val settings = remember { SettingsStore.get(activity) }
                    val theme by settings.theme.collectAsStateWithLifecycle()
                    val state by controls.state.collectAsStateWithLifecycle()
                    EmufiiTheme(darkTheme = theme.isDark(isSystemInDarkTheme()), oled = theme.isOled) {
                        if (state.lobbyVisible) {
                            if (!controls.touchDisplay) NavRoot { HleRoom(state, controls) }
                        } else DsPlayerScene(state, controls)
                    }
                }
            }
        }, keys = { event, view -> Nav.pre(event, view) }, context = SettingsStore::legacyLocaleContext,
            secondScreen = { SettingsStore.get(it).secondScreen.value })
    }
}

@Composable
private fun HleRoom(runtime: DsRuntimeUiState, controls: DsRuntimeControls) {
    val context = LocalContext.current
    val manager = remember(context) { DsSessionManager.get(context) }
    val liveSession by manager.session.collectAsStateWithLifecycle()
    val session = liveSession?.takeIf { it.hasHleLobby && it.code == runtime.roomCode }
    if (session == null) {
        LaunchedEffect(controls) { controls.action(DsRuntimeAction.ReturnToRoom) }
        return
    }
    val profile by remember(context) { ProfileStore(context).profile }.collectAsStateWithLifecycle()
    var leaving by remember(session.code) { mutableStateOf(false) }
    var leaveError by remember(session.code) { mutableStateOf<String?>(null) }
    val panel by controls.lobbyPanel.collectAsStateWithLifecycle()
    ProvideSkyLayout {
        CompositionLocalProvider(LocalScreenMode provides if (panel == null) ScreenMode.Single else ScreenMode.Dual) {
            DsSessionScreen(
                session = session.copy(error = session.error ?: leaveError),
                profile = profile,
                leaving = leaving,
                onLaunch = { controls.action(DsRuntimeAction.Main) },
                onLeave = {
                    leaving = true
                    manager.leaveHleRoom(session.code) { error ->
                        leaveError = error.message ?: context.getString(R.string.ds_hle_incompatible)
                        leaving = false
                    }
                },
                runtime = runtime,
                onRuntimeAction = controls.action,
                panelWindow = panel,
            )
            NoticeHost()
        }
    }
}

@Composable
internal fun DsPlayerScene(state: DsRuntimeUiState, controls: DsRuntimeControls) {
    val context = LocalContext.current
    val matte = remember(context) { VideoPreferences(context).read("DS").border.matte }
    BoxWithConstraints(Modifier.fillMaxSize().background(matte?.let { Color(it) } ?: Color.Black)
        .windowInsetsPadding(WindowInsets.displayCutout), contentAlignment = Alignment.Center) {
        val ownsTouch = controls.touchDisplay || !state.dualScreen
        val portrait = maxHeight > maxWidth
        val arrangement = when {
            controls.touchDisplay || state.dualScreen -> DsScreenArrangement.TOP_ONLY
            portrait -> DsScreenArrangement.STACKED
            else -> DsScreenArrangement.SIDE_BY_SIDE
        }
        val wideDock = maxWidth >= 480.dp && maxWidth >= maxHeight * 1.48f
        val profile = when {
            controls.touchDisplay -> if (wideDock) GoldTouchProfile.DualWide else GoldTouchProfile.DualCompact
            portrait -> GoldTouchProfile.Portrait
            else -> GoldTouchProfile.Landscape
        }
        val layout = remember(context, profile) { profile.layout(context) }
        var page by rememberSaveable { mutableStateOf(DockPage.Home) }
        var tryingLayout by rememberSaveable { mutableStateOf(false) }
        val editing = ownsTouch && state.menuOpen && page == DockPage.Placement
        val editor = if (editing) remember(layout) { DsPlacementEditor() } else null
        val toolbarHeight = minOf(56.dp, maxHeight / 3)
        val density = LocalDensity.current
        val scale = if (editing && maxHeight > 0.dp) (maxHeight - toolbarHeight) / maxHeight else 1f
        val stageDensity = remember(density, scale) { Density(density.density * scale, density.fontScale) }
        val aspect = arrangement.bufferWidth.toFloat() / arrangement.bufferHeight
        val width = minOf(maxWidth, maxHeight * aspect)
        val height = width / aspect
        val single = !state.dualScreen && !controls.touchDisplay
        val letterbox = (maxHeight - height) / 2
        val margin = (letterbox - if (single) 24.dp else 0.dp).coerceAtLeast(0.dp)
        val padHeight = if (arrangement == DsScreenArrangement.STACKED) maxHeight / 2 - margin else maxHeight - margin * 2
        val padWidth = if (single) maxWidth else maxOf(width, minOf(maxWidth, 360.dp))
        CompositionLocalProvider(LocalDensity provides stageDensity) {
            Box(Modifier.align(Alignment.TopCenter).size(maxWidth, maxHeight).clipToBounds()
                .testTag("ds-player-display"), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width, height).clipToBounds()) {
                    AndroidView(factory = { controls.surface },
                        modifier = Modifier.fillMaxSize().testTag("ds-player-viewport"),
                        update = { view -> if (view is DsView) view.arrangement = arrangement })
                    if (ownsTouch && !state.menuOpen && !state.awaitingFrame) {
                        val lower = when (arrangement) {
                            DsScreenArrangement.STACKED -> Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.5f)
                            DsScreenArrangement.SIDE_BY_SIDE -> Modifier.align(AbsoluteAlignment.CenterRight).fillMaxHeight().fillMaxWidth(.5f)
                            DsScreenArrangement.TOP_ONLY -> Modifier.fillMaxSize()
                        }
                        DsStylus(lower, controls.stylus)
                    }
                }
                if (editing) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .33f)))
                if (ownsTouch && !state.awaitingFrame && (!state.menuOpen || editing)) {
                    DsTouchOverlay(Modifier.matchParentSize(), layout, DpSize(padWidth, padHeight), margin,
                        editor, tryingLayout, state.microphone == DsMicState.Active,
                        button = { key, down -> controls.button(key.dsKey, down) }) {
                        if (!editing) {
                            page = if (tryingLayout) DockPage.Controls else DockPage.Home
                            tryingLayout = false
                            controls.action(DsRuntimeAction.Menu)
                        }
                    }
                }
            }
        }
        if (ownsTouch && !state.awaitingFrame) {
            if (editor != null) {
                BackHandler { page = DockPage.Controls }
                DsPlacementBar(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(toolbarHeight), layout, editor) {
                    page = DockPage.Controls
                }
            } else if (state.menuOpen) {
                OnGlass {
                    DsPlayerDock(state, controls, page, wideDock, layout, onPage = { page = it },
                        onTryLayout = {
                            tryingLayout = true
                            controls.action(DsRuntimeAction.Menu)
                        })
                }
            } else {
                state.notice?.takeIf(String::isNotBlank)?.let { notice ->
                    Surface(Modifier.align(Alignment.TopCenter).padding(top = 48.dp).widthIn(max = 440.dp).glass(MaterialTheme.shapes.medium),
                        color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
                        Text(notice, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    DsLaunchOverlay(state.awaitingFrame, state.dualScreen, controls.touchDisplay, R.string.ds_hle_starting, runtime = state) {
        controls.action(DsRuntimeAction.ReturnToRoom)
    }
}
