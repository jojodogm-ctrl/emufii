package eu.emufii.app.retro

import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.ds.HandheldDock
import eu.emufii.app.ds.HandheldPlayer
import eu.emufii.app.ds.TouchControl
import eu.emufii.app.ds.touchPad
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.theme.EmufiiTheme

internal fun RetroSystem.touchMask(key: TouchControl): Int {
    val pad = console.touchPad ?: return 0
    val code = when (key) {
        TouchControl.Up -> KeyEvent.KEYCODE_DPAD_UP
        TouchControl.Down -> KeyEvent.KEYCODE_DPAD_DOWN
        TouchControl.Left -> KeyEvent.KEYCODE_DPAD_LEFT
        TouchControl.Right -> KeyEvent.KEYCODE_DPAD_RIGHT
        !in pad.buttons -> return 0
        TouchControl.A, TouchControl.One -> KeyEvent.KEYCODE_BUTTON_A
        TouchControl.B, TouchControl.Two -> KeyEvent.KEYCODE_BUTTON_B
        TouchControl.Select, TouchControl.Mode -> KeyEvent.KEYCODE_BUTTON_SELECT
        TouchControl.Start -> KeyEvent.KEYCODE_BUTTON_START
        TouchControl.L -> KeyEvent.KEYCODE_BUTTON_L1
        TouchControl.R, TouchControl.C -> KeyEvent.KEYCODE_BUTTON_R1
        TouchControl.X -> KeyEvent.KEYCODE_BUTTON_X
        TouchControl.Y -> KeyEvent.KEYCODE_BUTTON_Y
        TouchControl.Z -> if (analogStick) KeyEvent.KEYCODE_BUTTON_L2 else KeyEvent.KEYCODE_BUTTON_L1
        TouchControl.CUp -> return cButtons(0f, -1f)
        TouchControl.CRight -> return cButtons(1f, 0f)
        TouchControl.CDown -> return cButtons(0f, 1f)
        TouchControl.CLeft -> return cButtons(-1f, 0f)
        else -> return 0
    }
    val bit = bitOf(code)
    return if (bit < 0) 0 else 1 shl bit
}

internal fun RetroSystem.mergePad(physical: Int, buttons: Int, stick: Offset?): Int {
    // The high bytes hold signed N64 axes. Mixing them bitwise would corrupt both coordinates.
    val pad = if (analogStick && stick != null) (physical and 0xFFFF) or stickBytes(stick.x, stick.y) else physical
    return pad or buttons
}

@Composable
internal fun RetroPlayer(
    system: RetroSystem,
    display: View,
    trade: Boolean,
    menuOpen: Boolean,
    menu: (Boolean) -> Unit,
    leave: () -> Unit,
    stick: (Offset?) -> Unit,
    matte: Int? = null,
    button: (TouchControl, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val theme by remember(context) { SettingsStore.get(context).theme }.collectAsStateWithLifecycle()
    EmufiiTheme(darkTheme = theme.isDark(isSystemInDarkTheme()), oled = theme.isOled) {
        HandheldPlayer(system.console, system.aspect, menuOpen, menu, button, stick = stick, matte = matte,
            dock = { layout, wide, move ->
                HandheldDock(layout, wide, resume = { menu(false) }, leave = {
                    menu(false)
                    leave()
                }, move = move, leaveLabel = if (trade) R.string.link_finish else R.string.fp_leave_game)
            },
        ) { width, _ ->
            AndroidView(factory = { display }, modifier = Modifier.size(width, width / system.aspect).testTag("retro-viewport"))
        }
    }
}
