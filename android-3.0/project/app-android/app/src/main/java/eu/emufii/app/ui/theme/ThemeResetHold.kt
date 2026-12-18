package eu.emufii.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import eu.emufii.app.R
import eu.emufii.app.theme.ThemeStore
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.rememberAnimationsEnabled

/** Start and Select held: Emufii's own look comes back from anywhere, whatever a theme's layout did to the page. */
@Composable
fun ThemeResetHold() {
    val activity = LocalContext.current.activity()
    val moving = rememberAnimationsEnabled()
    val notice = stringResource(R.string.themes_reset_held)
    DisposableEffect(activity, moving, notice) {
        val held = {
            if (activity != null && ThemeStore.mix.value.isNotEmpty()) {
                ThemeStore.reset(activity, moving)
                Notices.info(notice, key = "theme-reset")
            }
        }
        Nav.onStartSelectHeld = held
        onDispose { if (Nav.onStartSelectHeld === held) Nav.onStartSelectHeld = null }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
