package eu.emufii.app.retro

import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mpds.online.NativeBridge.Keys
import eu.emufii.app.R
import eu.emufii.app.ds.HandheldDock
import eu.emufii.app.ds.HandheldPlayer
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.theme.EmufiiTheme

internal fun RetroSystem.touchMask(key: Int): Int {
    if (!console.usesGameLink) return 0
    val code = when (key) {
        Keys.A -> KeyEvent.KEYCODE_BUTTON_A
        Keys.B -> KeyEvent.KEYCODE_BUTTON_B
        Keys.SELECT -> KeyEvent.KEYCODE_BUTTON_SELECT
        Keys.START -> KeyEvent.KEYCODE_BUTTON_START
        Keys.UP -> KeyEvent.KEYCODE_DPAD_UP
        Keys.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        Keys.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        Keys.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        Keys.L -> KeyEvent.KEYCODE_BUTTON_L1
        Keys.R -> KeyEvent.KEYCODE_BUTTON_R1
        else -> return 0
    }
    val bit = bitOf(code)
    return if (bit < 0) 0 else 1 shl bit
}

@Composable
internal fun LinkPlayer(
    system: RetroSystem,
    display: View,
    trade: Boolean,
    menuOpen: Boolean,
    menu: (Boolean) -> Unit,
    leave: () -> Unit,
    button: (Int, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val theme by remember(context) { SettingsStore.get(context).theme }.collectAsStateWithLifecycle()
    EmufiiTheme(darkTheme = theme.isDark(isSystemInDarkTheme()), oled = theme.isOled) {
        HandheldPlayer(system.console, system.aspect, menuOpen, menu, button,
            dock = { layout, wide, move ->
                HandheldDock(layout, wide, resume = { menu(false) }, leave = {
                    menu(false)
                    leave()
                }, move = move, leaveLabel = if (trade) R.string.link_finish else R.string.fp_leave_game)
            },
        ) { width, _ ->
            AndroidView(factory = { display }, modifier = Modifier.size(width, width / system.aspect))
        }
    }
}
