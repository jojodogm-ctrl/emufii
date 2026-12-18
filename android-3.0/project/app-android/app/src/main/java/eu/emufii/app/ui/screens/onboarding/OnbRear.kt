package eu.emufii.app.ui.screens.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.dual.DualPanel
import eu.emufii.app.ui.sky.NoPanelStatus
import eu.emufii.app.ui.sky.SkyBackdrop
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme

/** The panel holds only the logo while the onboarding runs: every step and every Android window is on the top screen. */
@Composable
internal fun OnbRear(accountOnly: Boolean = false) {
    DualPanel(backdrop = false) {
        if (accountOnly) NoPanelStatus()
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!accountOnly && LocalEmufiiOledTheme.current) {
                Box(Modifier.matchParentSize().background(Color.Black))
            } else {
                SkyBackdrop(Modifier.matchParentSize())
            }
            LogoMark(132.dp)
        }
    }
}
