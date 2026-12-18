package eu.emufii.app.ui.screens.settings

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.theme.ErrorDark
import eu.emufii.app.ui.theme.ErrorLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme

internal val ROW_SHAPE = RoundedCornerShape(14.dp)

@Composable
internal fun dangerInk(): Color = if (LocalEmufiiDarkTheme.current) ErrorDark else ErrorLight
