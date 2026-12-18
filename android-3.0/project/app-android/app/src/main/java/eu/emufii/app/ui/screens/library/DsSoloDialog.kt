package eu.emufii.app.ui.screens.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.ui.components.GhostButton
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.ui.components.PadDialogText
import eu.emufii.app.ui.copyToClipboard
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.TouchTarget
import eu.emufii.app.wfc.MelonDsPackage

@Composable
internal fun DsSoloDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val url = MelonDsPackage.DOWNLOAD_URL
    val colors = MaterialTheme.colorScheme
    val button = Modifier.heightIn(min = TouchTarget * (context.resources.displayMetrics.density / LocalDensity.current.density))
    var offerCopy by remember { mutableStateOf(false) }
    PadDialog(
        title = stringResource(R.string.ds_solo_title),
        onDismiss = onDismiss,
        maxWidth = 560.dp,
        actions = {
            GhostButton(stringResource(R.string.pad_hint_back), onClick = onDismiss, modifier = button, tint = colors.onSurface)
            GhostButton(
                label = stringResource(if (offerCopy) R.string.online_update_copy_link else R.string.ds_solo_download),
                modifier = button,
                tint = if (LocalEmufiiDarkTheme.current) colors.primary else colors.onPrimaryContainer,
                onClick = {
                    if (offerCopy) {
                        copyToClipboard(context, "melonDS", url)
                        onDismiss()
                    } else {
                        runCatching { uriHandler.openUri(url) }
                            .onSuccess { onDismiss() }
                            .onFailure { offerCopy = true }
                    }
                }
            )
        }
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            PadDialogText(if (offerCopy) stringResource(R.string.credit_link_unavailable, url)
                else stringResource(R.string.ds_solo_body))
        }
    }
}
