package eu.emufii.app.retro

import android.content.ContextWrapper
import android.view.SurfaceView
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.mpds.online.NativeBridge.Keys
import eu.emufii.app.R
import eu.emufii.app.ds.DsPlayerScene
import eu.emufii.app.ds.SilverPlayer
import eu.emufii.app.ds.touchPad
import eu.emufii.app.ui.theme.EmufiiTheme
import eu.emufii.dshle.DsRuntimeAction
import eu.emufii.dshle.DsRuntimeControls
import eu.emufii.dshle.DsRuntimeUiState
import eu.emufii.dsnemul.DsNemulRuntime
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RetroPlayerTest {
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = mutableSetOf<String>()
    private var held = 0
    private var stick: Offset? = null
    private var presses = 0
    private var displayScale by mutableFloatStateOf(1f)

    @After fun clearLayout() {
        prefs.forEach { context.deleteSharedPreferences(it) }
    }

    private fun showPlayer(content: @Composable (SurfaceView) -> Unit) {
        compose.setContent {
            val activity = LocalContext.current
            val surface = remember { SurfaceView(activity) }
            val isolated = remember {
                object : ContextWrapper(activity) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        super.getSharedPreferences(if (name.startsWith("ds-touch-")) "test-$name".also { prefs.add(it) } else name, mode)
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
        RetroPlayer(system, surface, false, menu, { menu = it }, {}, { stick = it }) { key, down ->
            if (down) presses++
            val mask = system.touchMask(key)
            held = if (down) held or mask else held and mask.inv()
        }
    }

    private fun tap(tag: String) = compose.onNodeWithTag(tag).performTouchInput { click() }

    @Test fun gamesStayCenteredWithControlsClearOfThePicture() {
        var console by mutableStateOf(RetroSystem.NES)
        showPlayer { surface ->
            RetroPlayer(console, surface, false, false, {}, {}, {}) { _, _ -> }
        }
        for (system in RetroSystem.entries.filter { it.console.touchPad != null }) {
            compose.runOnIdle { console = system }
            val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
            val game = compose.onNodeWithTag("retro-viewport").fetchSemanticsNode().boundsInRoot
            assertEquals(system.name, screen.center.x, game.center.x, 1f)
            assertEquals(system.name, screen.center.y, game.center.y, 1f)
            assertEquals(system.name, game.width, game.height * system.aspect, 1.5f)
            fun checkControl(node: SemanticsNodeInteraction) {
                val control = node.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue("$system $control overlaps $game", !control.overlaps(game.deflate(1f)))
            }
            checkControl(compose.onNodeWithTag("ds-player-menu"))
            checkControl(compose.onNodeWithTag("ds-player-dpad"))
            if (system.analogStick) checkControl(compose.onNodeWithTag("retro-stick"))
            val keys = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
            assertTrue(system.name, keys.size >= requireNotNull(system.console.touchPad).buttons.size)
            for (key in keys) {
                assertTrue("$system ${key.boundsInRoot} overlaps $game", !key.boundsInRoot.overlaps(game.deflate(1f)))
            }
        }
    }

    @Test fun changingConsolesRestoresEachTouchLayout() {
        var console by mutableStateOf(RetroSystem.NES)
        showPlayer { surface ->
            var menu by remember { mutableStateOf(false) }
            RetroPlayer(console, surface, false, menu, { menu = it }, {}, {}) { _, _ -> }
        }
        tap("ds-player-menu")
        tap("ds-dock-visible")
        tap("ds-resume")
        val pad = compose.onNodeWithTag("ds-player-dpad")
        pad.assertDoesNotExist()
        compose.runOnIdle { console = RetroSystem.SNES }
        pad.assertIsDisplayed()
        compose.onNodeWithContentDescription("X").assertIsDisplayed()
        compose.runOnIdle { console = RetroSystem.NES }
        pad.assertDoesNotExist()
    }

    private fun press(label: String, mask: Int) {
        val key = compose.onNodeWithContentDescription(label)
        key.performTouchInput { down(center) }
        compose.runOnIdle { assertEquals(label, mask, held) }
        key.performTouchInput { up() }
        compose.runOnIdle { assertEquals(label, 0, held) }
    }

    @Test fun nesHasOnlyTwoFaceButtonsAndStartSelect() {
        play(RetroSystem.NES)
        for (key in listOf("X", "Y", "L", "R")) compose.onNodeWithContentDescription(key).assertDoesNotExist()
        press("B", 2)
        press("A", 1)
        press("SELECT", 4)
        press("START", 8)
    }

    @Test fun snesUsesTheDiamondAndBothShoulders() {
        play(RetroSystem.SNES)
        for ((key, bit) in listOf("B" to 0, "Y" to 1, "A" to 8, "X" to 9, "L" to 10, "R" to 11)) {
            press(key, 1 shl bit)
        }
    }

    @Test fun masterSystemHasButtonsOneAndTwo() {
        play(RetroSystem.MASTER_SYSTEM)
        press("1", 256)
        press("2", 2048)
        for (key in listOf("A", "B", "START", "SELECT")) compose.onNodeWithContentDescription(key).assertDoesNotExist()
    }

    @Test fun megaDriveHasTwoIndependentRowsOfThreeButtonsAndMode() {
        play(RetroSystem.MEGA_DRIVE)
        for ((key, bit) in listOf("A" to 0, "B" to 8, "C" to 11, "X" to 1, "Y" to 9, "Z" to 10, "MODE" to 2, "START" to 3)) {
            press(key, 1 shl bit)
        }
        fun center(key: String) = compose.onNodeWithContentDescription(key).fetchSemanticsNode().boundsInRoot.center
        assertTrue(center("X").y < center("A").y && center("C").x > center("B").x)
        val a = center("A")
        tap("ds-player-menu")
        compose.onNodeWithTag("ds-dock-mirror").performScrollTo().performTouchInput { click() }
        tap("ds-resume")
        assertTrue(center("A").x < a.x)
        press("Z", 1024)
    }

    @Test fun n64HasFourIndependentCButtonsAndAMovableStick() {
        play(RetroSystem.N64)
        for ((key, bit) in listOf("C↑" to 10, "C↓" to 11, "C←" to 12, "C→" to 13, "L" to 8, "R" to 9, "B" to 1)) {
            press(key, 1 shl bit)
        }
        val pad = compose.onNodeWithTag("retro-stick")
        val before = pad.fetchSemanticsNode().boundsInRoot.center
        tap("ds-player-menu")
        tap("ds-dock-move")
        compose.onNodeWithTag("ds-move-Stick").performTouchInput {
            swipe(center, center + Offset(width * .6f, -height * .5f))
        }
        tap("ds-move-done")
        val after = pad.fetchSemanticsNode().boundsInRoot.center
        assertTrue(after.x > before.x && after.y < before.y)
        compose.runOnIdle {
            assertNull(stick)
            assertEquals(7, presses)
        }
    }

    @Test fun n64StickResizesAndResetsWithTheButtons() {
        play(RetroSystem.N64)
        val pad = compose.onNodeWithTag("retro-stick")
        val original = pad.fetchSemanticsNode().boundsInRoot
        tap("ds-player-menu")
        compose.onNodeWithContentDescription(context.getString(R.string.studio_size)).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(75f) }
        tap("ds-resume")
        val smaller = pad.fetchSemanticsNode().boundsInRoot
        assertTrue(smaller.width < original.width)
        assertEquals(original.center.x, smaller.center.x, 1f)
        assertEquals(original.center.y, smaller.center.y, 1f)
        tap("ds-player-menu")
        compose.onNodeWithTag("ds-dock-reset").performScrollTo().performTouchInput { click() }
        tap("ds-resume")
        assertEquals(original, pad.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun n64CanHoldStickDpadAndButtonsTogetherAndCancelAllContacts() {
        play(RetroSystem.N64)
        val analog = compose.onNodeWithTag("retro-stick").fetchSemanticsNode().boundsInRoot
        val dpad = compose.onNodeWithTag("ds-player-dpad").fetchSemanticsNode().boundsInRoot
        val up = dpad.center - Offset(0f, dpad.height * .3f)
        val a = compose.onNodeWithContentDescription("A").fetchSemanticsNode().boundsInRoot.center
        val z = compose.onNodeWithContentDescription("Z").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput {
            down(0, analog.center)
            moveTo(0, analog.center + Offset(analog.width * .18f, 0f))
            down(1, a)
            down(2, z)
            down(3, up)
        }
        compose.runOnIdle {
            assertTrue(requireNotNull(stick).x in 0.45f..0.56f)
            assertEquals(1 or 4 or 16, held)
        }
        compose.onRoot().performTouchInput {
            up(1)
            moveTo(0, analog.center - Offset(0f, analog.height * .45f))
        }
        compose.runOnIdle {
            assertEquals(-1f, requireNotNull(stick).y, .01f)
            assertEquals(4 or 16, held)
        }
        compose.onRoot().performTouchInput { cancel() }
        compose.runOnIdle {
            assertNull(stick)
            assertEquals(0, held)
        }
    }

    @Test fun dsPlayerSendsNativeButtonsAndStylusEvents() {
        val state = DsRuntimeUiState(lobbyVisible = false)
        val buttons = mutableListOf<Int>()
        val actions = mutableListOf<DsRuntimeAction>()
        val stylus = mutableListOf<Boolean>()
        showPlayer { surface ->
            val controls = remember {
                DsRuntimeControls(surface, MutableStateFlow(state),
                    action = { actions.add(it) },
                    button = { bit, down -> buttons.add(if (down) bit else -bit) },
                    stylus = { _, _, down -> stylus.add(down) },
                )
            }
            EmufiiTheme(darkTheme = true, oled = false) { DsPlayerScene(state, controls) }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.ds_player_button, "A")).performTouchInput { click() }
        tap("ds-player-stylus")
        tap("ds-player-menu")
        assertEquals(listOf(Keys.A, -Keys.A), buttons)
        assertTrue(stylus.first() && !stylus.last())
        assertEquals(listOf(DsRuntimeAction.Menu), actions)
    }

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
        assertTrue(pad.fetchSemanticsNode().boundsInRoot.width <= before.width + 1f)
        compose.runOnIdle { displayScale = .5f }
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
