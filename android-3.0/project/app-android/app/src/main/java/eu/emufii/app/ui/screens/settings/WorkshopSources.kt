package eu.emufii.app.ui.screens.settings

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import eu.emufii.app.R
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.gameart.SoundClip
import eu.emufii.app.gameart.gameSounds
import eu.emufii.app.gameart.gameWave
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.wallpaper.rememberClipPlayer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun GameClips(host: SettingsHost, back: () -> Unit) {
    val game = host.assets.game ?: return
    val context = host.context
    val clips by produceState<List<SoundClip>?>(null, game) { value = gameSounds(context, game) }
    val list = clips
    FaceHeader(stringResource(R.string.rack_sounds), game.displayName, back)
    if (list.isNullOrEmpty()) {
        PlateNote(stringResource(if (list == null) R.string.asset_reading else R.string.rack_sound_empty))
        return
    }
    val store = remember(context) { ThemeArtStore.get(context) }
    val player = rememberClipPlayer()
    val scope = rememberCoroutineScope()
    var selected by remember(game) { mutableStateOf(list.first()) }
    var page by remember(game) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val saved = stringResource(R.string.asset_saved)
    val failed = stringResource(R.string.asset_save_failed)
    val temp = remember { File.createTempFile("clip-", ".wav", context.cacheDir) }
    DisposableEffect(temp) { onDispose { player.stop(); temp.delete() } }
    fun select(clip: SoundClip, save: Boolean) {
        if (busy) return
        busy = true
        selected = clip
        player.stop()
        scope.launch {
            try {
                val wave = gameWave(context, game, clip)
                if (wave == null) Notices.error(failed)
                else if (save) {
                    if (store.keepSound(clip.name, game.displayName, wave) == null) Notices.error(failed)
                    else Notices.success(saved)
                } else {
                    val ok = withContext(Dispatchers.IO) { artworkResult { temp.writeBytes(wave) }.isSuccess }
                    if (ok) player.play(temp) else Notices.error(failed)
                }
            } finally {
                busy = false
            }
        }
    }
    SettingLine("save-sound", stringResource(R.string.asset_keep_in_bank), SettingGlyph.Check, sub = selected.name,
        first = true, onClick = { select(selected, true) })
    AssetPage(page, list.size) { page = it }
    for (clip in list.drop(page * ASSET_PAGE_SIZE).take(ASSET_PAGE_SIZE)) {
        SettingLine("sound-${clip.offset}", clip.name, SettingGlyph.Sound, onClick = { select(clip, false) })
    }
    PlateNote(stringResource(R.string.rack_wav_tip))
}

private enum class Export(val hint: Int) {
    Images(R.string.rack_tool_image), Sound(R.string.rack_tool_sound),
    Model(R.string.rack_tool_model), Mixed(R.string.rack_tool_all)
}

private val sources = listOf(
    "NitroPaint" to Export.Images,
    "AnimaEngine" to Export.Images,
    "apicula" to Export.Model,
    "Nitro Studio 2" to Export.Sound,
    "CTR Studio" to Export.Images,
    "hypercutter" to Export.Images,
    "RiiStudio" to Export.Images,
    "vgmstream" to Export.Sound,
    "AssetRipper" to Export.Mixed,
)

@Composable
internal fun ToolImports(host: SettingsHost, back: () -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    val (name, format) = sources[index]
    val context = host.context
    val store = remember(context) { ThemeArtStore.get(context) }
    val saved = stringResource(R.string.asset_saved)
    val failed = stringResource(R.string.asset_save_failed)
    FaceHeader(stringResource(R.string.rack_tools), stringResource(R.string.rack_formats), back)
    SettingLine("tool", stringResource(R.string.rack_source), SettingGlyph.Folder, first = true,
        cycle = CardCycle(name, index, sources.size, sources.map { it.first }) { index = (index + it).mod(sources.size) })
    val document = when (format) {
        Export.Images -> WorkshopDocument.Images
        Export.Sound -> WorkshopDocument.Sounds
        Export.Mixed -> WorkshopDocument.Mixed
        Export.Model -> WorkshopDocument.File
    }
    SettingLine("open", stringResource(R.string.rack_tool_import), SettingGlyph.Download,
        sub = stringResource(format.hint), onClick = {
            host.workshopDocument(document, null) { files ->
                var added = 0
                for (file in files.distinct()) {
                    val sound = format == Export.Sound || format == Export.Mixed &&
                        context.contentResolver.getType(file)?.startsWith("audio/") == true
                    val asset = if (sound) importSound(context, store, file, name)
                        else store.importImage(file, model = format == Export.Model, source = name)
                    if (asset != null) added++
                }
                if (added > 0) {
                    host.assets.bankFilter = 0
                    host.assets.bankPage = 0
                    Notices.success(saved)
                }
                if (added < files.distinct().size) Notices.error(failed)
            }
        })
    if (format == Export.Sound || format == Export.Mixed) PlateNote(stringResource(R.string.rack_wave_body))
    SettingLine("bank", stringResource(R.string.asset_bank), SettingGlyph.Grid, opens = SettingsFace.AssetBank)
}

private suspend fun importSound(context: Context, store: ThemeArtStore, uri: Uri, source: String) = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val picked = artworkResult {
        val label = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: return@artworkResult null
        val reader = MediaMetadataRetriever()
        val duration = try {
            reader.setDataSource(context, uri)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } finally {
            reader.release()
        }
        if (duration == null || duration !in 1..10000) return@artworkResult null
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val block = ByteArray(16384)
            while (true) {
                val count = input.read(block)
                if (count < 0) break
                if (out.size() + count > 2_000_000) return@artworkResult null
                out.write(block, 0, count)
            }
            out.toByteArray()
        } ?: return@artworkResult null
        label to bytes
    }.getOrNull()
    picked?.let { store.keepSound(it.first, source, it.second) }
}
