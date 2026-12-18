package eu.emufii.app.ui.components.crashlogs

import eu.emufii.app.ui.notify.Notices
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.crashlogger.CrashReporting
import eu.emufii.app.crashlogger.sendReport
import eu.emufii.app.ui.components.GhostButton
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.ui.components.PadDialogText
import eu.emufii.app.ui.components.PrimaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun CrashPrompt() {
    if (!CrashReporting.available || CrashReporting.enabled) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending = remember { CrashReporting.pending(context) }
    var report by remember { mutableStateOf<JSONObject?>(null) }
    var sending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        report = withContext(Dispatchers.IO) { pending.forDelivery(automatic = false) }
    }
    val current = report ?: return

    fun dismiss() {
        if (sending) return
        pending.discard()
        report = null
    }

    fun submit(always: Boolean) {
        if (sending) return
        sending = true
        failed = false
        scope.launch {
            if (sendReport(current.getJSONObject("event"))) {
                pending.discard()
                report = null
                if (always) CrashReporting.setEnabled(context, true)
                val message = if (always && !CrashReporting.enabled) R.string.report_once_only
                    else R.string.report_sent
                Notices.success(context.getString(message))
            } else {
                failed = true
            }
            sending = false
        }
    }

    PadDialog(
        title = stringResource(R.string.crash_prompt_title),
        onDismiss = ::dismiss,
        dismissOnOutside = false,
        actions = {
            GhostButton(label = stringResource(R.string.crash_prompt_decline), onClick = ::dismiss)
            GhostButton(label = stringResource(R.string.crash_prompt_always), onClick = { submit(true) })
            PrimaryButton(
                label = stringResource(R.string.crash_prompt_once),
                onClick = { submit(false) },
                enabled = !sending
            )
        }
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PadDialogText(stringResource(R.string.crash_prompt_detail))
            if (sending) PadDialogText(stringResource(R.string.report_sending))
            if (failed) PadDialogText(stringResource(R.string.report_failed))
        }
    }
}
