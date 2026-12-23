package eu.emufii.app.retro

import android.content.ContextWrapper
import android.view.SurfaceView
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.mpds.online.NativeBridge.Keys
import eu.emufii.app.R
import eu.emufii.app.ds.SilverPlayer
import eu.emufii.app.ui.theme.EmufiiTheme
import eu.emufii.dsnemul.DsNemulRuntime
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LinkPlayerTest {
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = "link-player-test"
    private var held = 0
    private var presses = 0
    private var displayScale by mutableFloatStateOf(1f)

    @After fun clearLayout() {
        context.deleteSharedPreferences(prefs)
    }

    private fun showPlayer(content: @Composable (SurfaceView) -> Unit) {
        compose.setContent {
            val activity = LocalContext.current
            val surface = remember { SurfaceView(activity) }
            val isolated = remember {
                object : ContextWrapper(activity) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        super.getSharedPreferences(if (name.startsWith("ds-touch-")) prefs else name, mode)
                }
            }
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides isolated,
                LocalDensity provides Density(density.density * displayScale, density.fontScale),
            ) {
                content(surface)
            }
        }
    }

    private fun play(system: RetroSystem) = showPlayer { surface ->
        var menu by remember { mutableStateOf(false) }
        LinkPlayer(system, surface, false, menu, { menu = it }, {}) { key, down ->
            if (down) presses++
            val mask = system.touchMask(key)
            held = if (down) held or mask else held and mask.inv()
        }
    }

    private fun tap(tag: String) = compose.onNodeWithTag(tag).performTouchInput { click() }

    @Test fun silverKeepsDsButtonsStylusAndAudioSettings() {
        val state = MutableStateFlow(DsNemulRuntime.PlayerState())
        val launch = MutableStateFlow(DsNemulRuntime.LaunchState(visible = false))
        val buttons = mutableListOf<Int>()
        val stylus = mutableListOf<Boolean>()
        showPlayer { surface ->
            val controls = remember {
                DsNemulRuntime.PlayerControls(
                    surface, launch, state,
                    button = { bit, down -> buttons.add(if (down) bit else -bit) },
                    stylus = { _, _, down -> stylus.add(down) },
                    menu = { state.value = state.value.copy(menuOpen = it) },
                    toggleSound = {}, toggleMicrophone = {}, leave = {},
                )
            }
            EmufiiTheme(darkTheme = true, oled = false) { SilverPlayer(controls) }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.ds_player_button, "Y")).assertExists()
        compose.onNodeWithContentDescription(context.getString(R.string.ds_player_button, "X")).performTouchInput { click() }
        tap("ds-player-stylus")
        tap("ds-player-menu")
        compose.onNodeWithTag("ds-dock-sound").assertExists()
        compose.onNodeWithTag("ds-dock-microphone").assertExists()
        assertEquals(listOf(Keys.X, -Keys.X), buttons)
        assertTrue(stylus.first() && !stylus.last())
    }

    @Test fun gameBoyControlsCanBeHiddenAndRestoredFromTheMenu() {
        play(RetroSystem.GB)
        for (label in listOf("A", "B", "START", "SELECT"))
            compose.onNodeWithContentDescription(label).assertExists()
        for (label in listOf("X", "Y", "L", "R"))
            compose.onNodeWithContentDescription(label).assertDoesNotExist()
        tap("ds-player-menu")
        tap("ds-dock-visible")
        tap("ds-resume")
        compose.onNodeWithTag("ds-player-dpad").assertDoesNotExist()
        compose.onNodeWithContentDescription("A").assertDoesNotExist()
        tap("ds-player-menu")
        tap("ds-dock-visible")
        tap("ds-resume")
        compose.onNodeWithTag("ds-player-dpad").assertExists()
        compose.onNodeWithContentDescription("A").assertExists()
    }

    @Test fun movingAGameBoyColorButtonDoesNotPressIt() {
        play(RetroSystem.GBC)
        val a = compose.onNodeWithContentDescription("A")
        val before = a.fetchSemanticsNode().boundsInRoot.center
        tap("ds-player-menu")
        tap("ds-dock-move")
        compose.onNodeWithTag("ds-move-A").performTouchInput {
            swipe(center, center - Offset(width.toFloat(), height.toFloat()))
        }
        tap("ds-move-done")
        val after = a.fetchSemanticsNode().boundsInRoot.center
        assertTrue(after.x < before.x && after.y < before.y)
        compose.runOnIdle { assertEquals(0, presses) }
    }

    @Test fun restoringDisplayDensityRestoresThePadWithoutRotating() {
        play(RetroSystem.GBA)
        val pad = compose.onNodeWithTag("ds-player-dpad")
        val before = pad.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { displayScale = .8f }
        assertTrue(pad.fetchSemanticsNode().boundsInRoot.width < before.width)
        compose.runOnIdle { displayScale = 1f }
        assertEquals(before, pad.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun gbaAcceptsMultipleFingersAndReleasesEveryButtonOnCancel() {
        play(RetroSystem.GBA)
        val dpad = compose.onNodeWithTag("ds-player-dpad").fetchSemanticsNode().boundsInRoot
        val right = dpad.center + Offset(dpad.width * .3f, 0f)
        val a = compose.onNodeWithContentDescription("A").fetchSemanticsNode().boundsInRoot.center
        val r = compose.onNodeWithContentDescription("R").fetchSemanticsNode().boundsInRoot.center
        compose.onNodeWithContentDescription("L").assertExists()
        compose.onRoot().performTouchInput {
            down(0, right)
            down(1, a)
            down(2, r)
        }
        compose.runOnIdle { assertEquals(128 or 256 or 2048, held) }
        compose.onRoot().performTouchInput {
            up(1)
            moveTo(0, right - Offset(0f, dpad.height * .25f))
        }
        compose.runOnIdle { assertEquals(128 or 16 or 2048, held) }
        compose.onRoot().performTouchInput { cancel() }
        compose.runOnIdle { assertEquals(0, held) }
    }
}
