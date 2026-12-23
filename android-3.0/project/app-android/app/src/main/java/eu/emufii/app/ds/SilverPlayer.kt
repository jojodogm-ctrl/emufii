package eu.emufii.app.ds

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.dsnemul.DsNemulRuntime

private val silverBackground = Brush.horizontalGradient(listOf(
    Color(0xFF1B1A28), Color(0xFF0D1017), Color(0xFF0D1017), Color(0xFF1B1A28),
))

@Composable
internal fun SilverPlayer(controls: DsNemulRuntime.PlayerControls) {
    val state by controls.state.collectAsStateWithLifecycle()
    val launch by controls.launch.collectAsStateWithLifecycle()
    HandheldPlayer(
        Console.DS, 2f / 3, state.menuOpen, controls.menu, controls.button,
        playing = !launch.visible,
        microphoneActive = state.microphone == DsNemulRuntime.Microphone.Active,
        dock = { layout, wide, move -> SilverDock(state, controls, layout, wide, move) },
    ) { gameWidth, side ->
        Box(Modifier.size(gameWidth, gameWidth * 1.5f)) {
            AndroidView(factory = { controls.surface }, modifier = Modifier.fillMaxSize())
            if (!launch.visible && !state.menuOpen) {
                DsStylus(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.5f), controls.stylus)
            }
        }
        if (!launch.visible && !state.menuOpen && (side >= 170.dp || state.notice != null)) {
            Text(state.notice ?: stringResource(R.string.ds_player_multiplayer_hint),
                Modifier.align(Alignment.TopStart).widthIn(max = if (side >= 170.dp) minOf(side, 214.dp) else Dp.Infinity)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, color = Color(0xFFBFBDCD))
        }
    }
}

@Composable
internal fun HandheldPlayer(
    console: Console,
    aspect: Float,
    menuOpen: Boolean,
    menu: (Boolean) -> Unit,
    button: (Int, Boolean) -> Unit,
    playing: Boolean = true,
    microphoneActive: Boolean = false,
    dock: @Composable (DsTouchLayoutStore, Boolean, () -> Unit) -> Unit,
    display: @Composable BoxScope.(Dp, Dp) -> Unit,
) {
    val context = LocalContext.current
    val gameBoy = console.usesGameLink
    BoxWithConstraints(Modifier.fillMaxSize().background(silverBackground).windowInsetsPadding(WindowInsets.displayCutout)) {
        val density = LocalDensity.current
        // Android can change display density while the pixel constraints stay the same.
        val width = with(density) { constraints.maxWidth.toDp() }
        val height = with(density) { constraints.maxHeight.toDp() }
        val portrait = height > width
        val layout = remember(context, console, portrait) {
            val name = if (gameBoy) "link-${console.name.lowercase()}" else "silver"
            val orientation = if (portrait) "portrait" else "landscape"
            DsTouchLayoutStore(context, "$name-$orientation", DsTouchLayout(scale = 115, opacity = 80), console)
        }
        var editing by remember(layout) { mutableStateOf(false) }
        val editor = if (editing) remember { DsPlacementEditor() } else null
        BackHandler(enabled = playing && (menuOpen || !gameBoy)) {
            if (editing) editing = false else menu(!menuOpen)
        }
        val toolbar = minOf(56.dp, height / 3)
        val stage = if (editing && height > 0.dp)
            Density(density.density * ((height - toolbar) / height), density.fontScale) else density
        val padHeight = when {
            !portrait -> height
            gameBoy -> minOf(296.dp, height * .45f)
            else -> minOf(224.dp, height * .42f)
        }
        val reserve = !gameBoy || layout.value.visible || editing
        val available = if (portrait && reserve) height - padHeight else height
        val full = minOf(width, available * aspect)
        val gameWidth = if (!portrait && gameBoy && reserve)
            minOf(full, maxOf(full * .8f, width - layout.value.railWidth * 2)) else full
        val side = (width - gameWidth) / 2
        CompositionLocalProvider(LocalDensity provides stage) {
            Box(Modifier.align(Alignment.TopCenter).size(width, height).clipToBounds()) {
                Box(Modifier.fillMaxWidth().height(available), contentAlignment = Alignment.Center) {
                    display(gameWidth, side)
                }
                if (editing) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .33f)))
                if (playing && (!menuOpen || editing)) {
                    key(layout, density, LocalWindowInfo.current.isWindowFocused) {
                        DsTouchOverlay(Modifier.matchParentSize(), layout, DpSize(width, padHeight), 0.dp,
                            editor, false, microphoneActive, button, side = if (portrait) null else side) {
                            if (!editing) menu(true)
                        }
                    }
                }
            }
        }
        if (editor != null) {
            DsPlacementBar(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(toolbar), layout, editor) {
                editing = false
                menu(false)
            }
        } else if (menuOpen) {
            dock(layout, width >= 480.dp) { editing = true }
        }
    }
}
