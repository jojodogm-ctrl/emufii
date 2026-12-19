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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.dsnemul.DsNemulRuntime

private val silverBackground = Brush.horizontalGradient(listOf(
    Color(0xFF1B1A28), Color(0xFF0D1017), Color(0xFF0D1017), Color(0xFF1B1A28),
))

@Composable
internal fun SilverPlayer(controls: DsNemulRuntime.PlayerControls) {
    val state by controls.state.collectAsStateWithLifecycle()
    val launch by controls.launch.collectAsStateWithLifecycle()
    val context = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize().background(silverBackground).windowInsetsPadding(WindowInsets.displayCutout)) {
        val width = maxWidth
        val height = maxHeight
        val portrait = height > width
        val layout = remember(context, portrait) {
            val profile = if (portrait) "silver-portrait" else "silver-landscape"
            DsTouchLayoutStore(context, profile, DsTouchLayout(scale = 115, opacity = 80))
        }
        var editing by remember { mutableStateOf(false) }
        val editor = if (editing) remember(layout) { DsPlacementEditor() } else null
        BackHandler(enabled = !launch.visible) {
            if (editing) editing = false else controls.menu(!state.menuOpen)
        }
        val toolbar = minOf(56.dp, height / 3)
        val density = LocalDensity.current
        val stage = if (editing && height > 0.dp)
            Density(density.density * ((height - toolbar) / height), density.fontScale) else density
        val padHeight = if (portrait) minOf(224.dp, height * .42f) else height
        val available = if (portrait) height - padHeight else height
        val gameWidth = minOf(width, available * 2f / 3)
        CompositionLocalProvider(LocalDensity provides stage) {
            Box(Modifier.align(Alignment.TopCenter).size(width, height).clipToBounds()) {
                Box(Modifier.fillMaxWidth().height(available), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(gameWidth, gameWidth * 1.5f)) {
                        AndroidView(factory = { controls.surface }, modifier = Modifier.fillMaxSize())
                        if (!launch.visible && !state.menuOpen) {
                            DsStylus(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.5f), controls.stylus)
                        }
                    }
                }
                if (!launch.visible && !state.menuOpen) {
                    val side = (width - gameWidth) / 2
                    if (side >= 170.dp || state.notice != null) {
                        Text(state.notice ?: stringResource(R.string.ds_player_multiplayer_hint),
                            Modifier.widthIn(max = if (side >= 170.dp) minOf(side, 214.dp) else width)
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, color = Color(0xFFBFBDCD))
                    }
                }
                if (editing) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .33f)))
                if (!launch.visible && (!state.menuOpen || editing)) {
                    DsTouchOverlay(Modifier.matchParentSize(), layout, DpSize(width, padHeight), 0.dp,
                        editor, false, state.microphone == DsNemulRuntime.Microphone.Active, controls.button,
                        stacked = !portrait) { if (!editing) controls.menu(true) }
                }
            }
        }
        if (editor != null) {
            DsPlacementBar(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(toolbar), layout, editor) {
                editing = false
                controls.menu(false)
            }
        } else if (state.menuOpen) {
            SilverDock(state, controls, layout, width >= 480.dp) { editing = true }
        }
    }
}
