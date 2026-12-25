package eu.emufii.app.ui.screens.library

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import eu.emufii.app.R
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.GameArt
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.artwork.writeArtworkFile
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.ui.notify.Notices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

internal class StudioImport(val busy: Boolean, val open: () -> Unit)

@Composable
internal fun rememberStudioImport(onImported: (String) -> Unit): StudioImport {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.studio_import_failed)
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val imported = storeStudioImage(context, onImported) { file ->
                    val copied = writeArtworkFile(file) { output ->
                        val input = context.contentResolver.openInputStream(uri) ?: return@writeArtworkFile false
                        input.use { it.copyTo(output) }
                        true
                    }
                    if (!copied) return@storeStudioImage false
                    val request = ImageRequest.Builder(context).data(file).size(128).build()
                    artworkResult { SingletonImageLoader.get(context).execute(request) is SuccessResult }.getOrDefault(false)
                }
                if (!imported) Notices.error(failed)
            } finally {
                busy = false
            }
        }
    }
    return StudioImport(busy) {
        if (!busy) runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .onFailure { Notices.error(failed) }
    }
}

/** The device's gallery for the page being arranged: the picture picked is kept in the asset bank, then handed to who asked for it. */
@Composable
internal fun PagePicker(edit: PageEdit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val failed = stringResource(R.string.studio_import_failed)
    var asked by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val hand = asked
        asked = null
        if (uri != null && hand != null) scope.launch {
            val asset = ThemeArtStore.get(context).importImage(uri)
            if (asset == null) Notices.error(failed) else hand(asset.id)
        }
    }
    val picking = edit.picking
    LaunchedEffect(picking) {
        if (picking == null) return@LaunchedEffect
        edit.picking = null
        asked = picking
        runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.onFailure { Notices.error(failed) }
    }
}

internal suspend fun storeStudioImage(context: Context, keep: (String) -> Unit, write: suspend (File) -> Boolean): Boolean {
    val file = File(context.filesDir, "art/studio-${UUID.randomUUID()}")
    var kept = false
    try {
        if (!withContext(Dispatchers.IO) { write(file) }) return false
        keep(Uri.fromFile(file).toString())
        kept = true
        return true
    } finally {
        if (!kept) file.delete()
    }
}

internal fun discardStudioImage(context: Context, url: String?) {
    if (url == null) return
    val uri = Uri.parse(url)
    val file = uri.takeIf { it.scheme == "file" }?.path?.let(::File) ?: return
    if (file.parentFile != File(context.filesDir, "art") || !file.name.startsWith("studio-")) return
    if (!ArtworkStore(context).referencesImage(url) && !GameArt.referencesImage(context, url)) file.delete()
}
