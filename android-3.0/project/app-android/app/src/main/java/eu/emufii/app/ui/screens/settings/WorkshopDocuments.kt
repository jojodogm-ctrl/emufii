package eu.emufii.app.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

internal enum class WorkshopDocument { Images, Sounds, Mixed, File, Png, Zip }

private class WorkshopResult {
    var receive: (suspend (List<Uri>) -> Unit)? = null
}

@Composable
internal fun WorkshopDocuments(host: SettingsHost) {
    val result = remember { WorkshopResult() }
    val scope = rememberCoroutineScope()
    fun deliver(uris: List<Uri>) {
        val receive = result.receive
        result.receive = null
        if (receive != null && uris.isNotEmpty()) scope.launch { receive(uris) }
    }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { deliver(it) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { deliver(listOfNotNull(it)) }
    val png = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { deliver(listOfNotNull(it)) }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { deliver(listOfNotNull(it)) }

    host.workshopDocument = { kind, name, receive ->
        result.receive = receive
        when (kind) {
            WorkshopDocument.Images -> images.launch(arrayOf("image/png", "image/jpeg", "image/webp", "image/gif"))
            WorkshopDocument.Sounds -> images.launch(arrayOf("audio/wav", "audio/x-wav", "audio/wave"))
            WorkshopDocument.Mixed -> images.launch(arrayOf("image/*", "audio/*"))
            WorkshopDocument.File -> file.launch(arrayOf("*/*"))
            WorkshopDocument.Png -> png.launch(requireNotNull(name))
            WorkshopDocument.Zip -> zip.launch(requireNotNull(name))
        }
    }
}
