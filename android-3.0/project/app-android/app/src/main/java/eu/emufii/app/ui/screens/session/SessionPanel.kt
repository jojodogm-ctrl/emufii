package eu.emufii.app.ui.screens.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.PageArt
import eu.emufii.app.ui.components.SessionCartridge
import eu.emufii.app.ui.riseIn
import eu.emufii.app.ui.screens.library.ShelfRoom
import eu.emufii.app.ui.sky.MenuRoom
import eu.emufii.app.ui.sky.NoPanelStatus
import eu.emufii.app.ui.sky.rememberSoftPicture
import eu.emufii.app.ui.theme.SurfaceNames

/** Two screens, the panel: the session's plate over its game's [art] gone soft, or without one in the shelf's room, on the floor. */
@Composable
internal fun SessionPanel(tone: Color?, art: Any?, card: @Composable (width: Dp, maxHeight: Dp) -> Unit) {
    val density = LocalDensity.current
    var origin by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("session-panel").onGloballyPositioned { origin = it.positionInRoot().y }) {
        val plateWidth = minOf(PANEL_CARD_MAX, maxWidth - 40.dp)
        val plateMax = (maxHeight - PANEL_FOOT - STATUS_ZONE).coerceAtLeast(200.dp)
        val floorY = origin + with(density) { (maxHeight - PANEL_FOOT - 4.dp).toPx() }
        val room = rememberLayerBackdrop()
        PageArt(room)
        MenuRoom(SurfaceNames.PANEL, room, rememberSoftPicture(art)) {
            ShelfRoom(tone, floorY, 0f, caseWidth = plateWidth * 0.86f, modifier = it)
        }
        NoPanelStatus()
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = PANEL_FOOT)
                .width(plateWidth)
                .sessionReveal(0.2f)
                .riseIn(0)
        ) {
            card(plateWidth, plateMax)
        }
    }
}

/**
 * Held back while a session's media is planted, then brought in with the scrim's lift, [lag] of the way behind it,
 * as a cascade. Alpha only, read at draw time: moved, every stop under it reported a new place on every frame,
 * and never quite transparent, so that it is drawn, its images and shadows made, before it shows.
 */
internal fun Modifier.sessionReveal(lag: Float): Modifier = graphicsLayer {
    val r = ((SessionCartridge.reveal - lag) / (1f - lag)).coerceIn(0f, 1f)
    alpha = maxOf(r, UNSEEN)
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

// The Thor's panel is 538 x 468 dp: the plate under the status box and the floor under it keep their lines.
private val PANEL_CARD_MAX = 480.dp
private const val UNSEEN = 0.006f
private val PANEL_FOOT = 22.dp
private val STATUS_ZONE = 72.dp
