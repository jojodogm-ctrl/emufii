package eu.emufii.app.ui.screens.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.emufii.app.R
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.gameart.CtrTexture
import eu.emufii.app.gameart.MegaDriveTiles
import eu.emufii.app.gameart.bitmap
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.screens.library.CardCycle
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class TileDump(val label: String, val bytes: ByteArray)

@Composable
internal fun FormatImports(host: SettingsHost) {
    val context = host.context
    val store = remember(context) { ThemeArtStore.get(context) }
    val failure = stringResource(R.string.asset_save_failed)
    val saved = stringResource(R.string.asset_saved)
    SettingLine("obj", stringResource(R.string.asset_import_obj), SettingGlyph.Layout,
        sub = stringResource(R.string.asset_obj_body), onClick = {
            host.workshopDocument(WorkshopDocument.File, null) { files ->
                if (store.importImage(files.first(), model = true) == null) Notices.error(failure) else Notices.success(saved)
            }
        })
    SettingLine("vram", stringResource(R.string.asset_import_vram), SettingGlyph.Grid,
        sub = stringResource(R.string.asset_vram_body), onClick = {
            host.workshopDocument(WorkshopDocument.File, null) { files ->
                val file = readWorkshopFile(context, files.first(), 65536)
                if (file == null || file.bytes.isEmpty() || file.bytes.size % 32 != 0) Notices.error(failure)
                else if (host.nav.face == SettingsFace.AssetBank) {
                    host.assets.dump = file
                    host.nav.open(SettingsFace.AssetDump, "vram")
                }
            }
        })
    SettingLine("bclim", stringResource(R.string.asset_import_bclim), SettingGlyph.Image,
        sub = stringResource(R.string.asset_bclim_body), onClick = {
            host.workshopDocument(WorkshopDocument.File, null) { files ->
                val file = readWorkshopFile(context, files.first(), 4_194_344)
                val added = withContext(Dispatchers.IO) {
                    val image = file?.let { CtrTexture.decode(it.label, it.bytes) } ?: return@withContext null
                    val bitmap = image.bitmap()
                    try {
                        store.keep(image.id, file.label, "3DS:${UUID.nameUUIDFromBytes(file.bytes)}", bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
                if (added == null) Notices.error(failure) else Notices.success(saved)
            }
        })
}

@Composable
internal fun AssetDump(host: SettingsHost, back: () -> Unit) {
    val dump = host.assets.dump ?: return
    val store = remember(host) { ThemeArtStore.get(host.context) }
    val counts = (dump.bytes.size + 8191) / 8192
    val banks = remember(counts) { List(counts) { (it + 1).toString() } }
    val key = remember(dump) { UUID.nameUUIDFromBytes(dump.bytes).toString() }
    var bank by remember(dump) { mutableIntStateOf(0) }
    var page by remember(dump) { mutableIntStateOf(0) }
    var busy by remember(dump) { mutableStateOf(false) }
    val items = remember(dump, bank) { MegaDriveTiles.decode(dump.bytes, bank) }
    val scope = rememberCoroutineScope()
    val success = stringResource(R.string.asset_saved)
    val failed = stringResource(R.string.asset_save_failed)
    FaceHeader(stringResource(R.string.asset_import_vram), dump.label, back)
    if (counts > 1) SettingLine("dump-bank", stringResource(R.string.asset_tile_bank), SettingGlyph.Grid, first = true,
        cycle = CardCycle(banks[bank], bank, banks.size, banks) {
            bank = (bank + it).mod(banks.size)
            page = 0
        })
    AssetPage(page, items.size) { page = it }
    for (item in items.drop(page * ASSET_PAGE_SIZE).take(ASSET_PAGE_SIZE)) {
        val label = item.id
        SettingLine(item.id, label, SettingGlyph.Image, first = item == items.first(), blocked = busy,
            sub = stringResource(R.string.asset_keep_in_bank),
            leading = {
                val image = remember(item) { item.bitmap().asImageBitmap() }
                Image(image, null, Modifier.size(32.dp), filterQuality = FilterQuality.None)
            },
            onClick = {
                busy = true
                scope.launch {
                    try {
                        val bitmap = item.bitmap()
                        val asset = try { store.keep(label, dump.label, "$key|${item.id}", bitmap) } finally { bitmap.recycle() }
                        if (asset == null) Notices.error(failed) else Notices.success(success)
                    } finally {
                        busy = false
                    }
                }
            })
    }
}

private suspend fun readWorkshopFile(context: Context, uri: Uri, max: Int): TileDump? = withContext(Dispatchers.IO) {
    artworkResult {
        val resolver = context.contentResolver
        val label = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0)?.take(100) else null } ?: return@artworkResult null
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val block = ByteArray(8192)
            while (true) {
                val count = input.read(block)
                if (count < 0) break
                if (out.size() + count > max) return@artworkResult null
                out.write(block, 0, count)
            }
            out.toByteArray()
        } ?: return@artworkResult null
        TileDump(label, bytes)
    }.getOrNull()
}
