package eu.emufii.app.ui.wallpaper

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import eu.emufii.app.ui.sky.LocalSkyBehind
import eu.emufii.app.ui.sky.SkyBackdrop
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme

/** Kept for the pages that still call it: under the shell the sky is already painted, elsewhere (the rear panel) it paints one. */
@Composable
fun TrayBackdrop(
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    oled: Boolean = LocalEmufiiOledTheme.current,
    animated: Boolean = true
) {
    if (LocalSkyBehind.current) Spacer(modifier)
    else SkyBackdrop(modifier = modifier, dark = dark, oled = oled, animated = animated)
}
