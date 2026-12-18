package eu.emufii.app.ui.screens

import eu.emufii.app.ui.components.fadingScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.ui.TrailerSpinner
import eu.emufii.app.ui.sky.SkyGhostButton
import eu.emufii.app.ui.sky.SkyPlate
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.color
import eu.emufii.app.ui.sky.shellPadding
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.PanelShape

@Composable
fun PreparingScreen(
    label: String,
    onGiveUp: (() -> Unit)? = null
) {
    var shown by remember(label) { mutableStateOf(false) }
    LaunchedEffect(label) { shown = true }

    var overdue by remember(label) { mutableStateOf(false) }
    LaunchedEffect(label) {
        kotlinx.coroutines.delay(OVERDUE_MS)
        overdue = true
    }
    val appearance by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "preparing-appearance"
    )
    if (overdue && onGiveUp != null) eu.emufii.app.ui.nav.NavLanding(Unit)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .shellPadding()
            .fadingScroll()
            .padding(24.dp)
            .alpha(appearance),
        contentAlignment = Alignment.Center
    ) {
        SkyPlate(
            modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(),
            shape = PanelShape,
            lift = Lift.floating,
            contentPadding = PaddingValues(28.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().animateContentSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                TrailerSpinner(color = SkyTone.Coral.color(), size = 52.dp, stroke = 5.dp)
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    stringResource(if (overdue) R.string.prep_taking_long else R.string.prep_first_time),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (onGiveUp != null && overdue) {
                    eu.emufii.app.ui.screens.session.Pill(
                        label = stringResource(R.string.prep_give_up),
                        onClick = onGiveUp,
                        tone = eu.emufii.app.ui.screens.session.Tone.Ghost,
                        preferred = true
                    )
                }
            }
        }
    }
}

private const val OVERDUE_MS = 20_000L
