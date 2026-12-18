package eu.emufii.app.ui.screens.settings

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.emufii.app.BuildConfig
import eu.emufii.app.R
import eu.emufii.app.crashlogger.MAX_DESCRIPTION
import eu.emufii.app.crashlogger.issueReport
import eu.emufii.app.crashlogger.reportId
import eu.emufii.app.crashlogger.sendReport
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.ui.components.PadDialogText
import eu.emufii.app.ui.components.GhostButton
import eu.emufii.app.ui.components.PadTextField
import eu.emufii.app.ui.components.PrimaryButton
import eu.emufii.app.ui.notify.Notices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

@Composable
internal fun ReportIssueDialog(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var description by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<Uri?>(null) }
    var screenshot by remember(selected) { mutableStateOf<Screenshot?>(null) }
    var imageError by remember(selected) { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val id = rememberSaveable(description, selected) { reportId() }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) selected = uri
    }

    LaunchedEffect(selected) {
        val uri = selected ?: return@LaunchedEffect
        screenshot = withContext(Dispatchers.IO) {
            runCatching { screenshot(context.contentResolver, uri) }.getOrNull()
        }
        imageError = screenshot == null
    }

    val back = { if (!sending) onBack() }
    PadDialog(
        title = stringResource(R.string.crash_logs_report_issue),
        onDismiss = back,
        dismissOnOutside = false,
        maxWidth = 560.dp,
        actions = {
            GhostButton(label = stringResource(R.string.common_cancel), onClick = back)
            PrimaryButton(
                label = stringResource(if (sending) R.string.report_sending else R.string.report_submit),
                enabled = !sending && description.isNotBlank() && (selected == null || screenshot != null),
                onClick = {
                    if (sending) return@PrimaryButton
                    sending = true
                    val event = issueReport(id, description, Build.VERSION.SDK_INT, screenshot?.encoded)
                    scope.launch {
                        failed = !sendReport(event)
                        sending = false
                        if (!failed) {
                            Notices.success(context.getString(R.string.report_sent))
                            onBack()
                        }
                    }
                }
            )
        }
    ) {
        if (failed) PadDialogText(stringResource(R.string.report_failed))
        if (sending) {
            PadDialogText(stringResource(R.string.report_sending))
            return@PadDialog
        }
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PadTextField(
                value = description,
                onValueChange = { description = it.take(MAX_DESCRIPTION) },
                label = stringResource(R.string.report_description),
                placeholder = stringResource(R.string.report_hint),
                supportingText = { Text("${description.length} / $MAX_DESCRIPTION") },
                singleLine = false,
                modifier = Modifier.fillMaxWidth()
            )
            PadDialogText(stringResource(
                R.string.report_details, BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT
            ))
            if (selected == null) {
                GhostButton(
                    label = stringResource(R.string.report_add_image),
                    onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                    fillWidth = true
                )
            } else {
                screenshot?.let {
                    Image(
                        bitmap = it.preview.asImageBitmap(),
                        contentDescription = stringResource(R.string.report_image),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp)
                    )
                }
                if (imageError) PadDialogText(stringResource(R.string.report_image_failed))
                GhostButton(
                    label = stringResource(R.string.report_remove_image),
                    onClick = { selected = null },
                    fillWidth = true
                )
            }
        }
    }
}

private data class Screenshot(val preview: Bitmap, val encoded: String)

private fun screenshot(resolver: ContentResolver, uri: Uri): Screenshot {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val width = info.size.width
        val height = info.size.height
        val scale = 1080f / maxOf(width, height)
        if (scale < 1f) decoder.setTargetSize(maxOf(1, (width * scale).toInt()), maxOf(1, (height * scale).toInt()))
    }
    val bytes = ByteArrayOutputStream()
    for (quality in listOf(85, 65, 45, 30)) {
        bytes.reset()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, bytes))
        if (bytes.size() <= 96 * 1024) {
            return Screenshot(bitmap, Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
        }
    }
    error("Screenshot too large")
}
