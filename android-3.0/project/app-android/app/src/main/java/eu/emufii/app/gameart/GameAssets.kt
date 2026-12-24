package eu.emufii.app.gameart

import android.content.Context
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

internal suspend fun gameAssetGroups(context: Context, rom: Rom): List<ArtCandidate> = withContext(Dispatchers.IO) {
    val job = currentCoroutineContext()
    readGameAssets(context, rom) { it.candidates { !job.isActive } }.orEmpty()
}

internal suspend fun gameAssetImages(context: Context, rom: Rom, group: ArtCandidate): List<ArtImage> =
    withContext(Dispatchers.IO) { readGameAssets(context, rom) { it.decode(group) }.orEmpty() }

private fun <T> readGameAssets(context: Context, rom: Rom, block: (NitroArt) -> T): T? = artworkResult {
    val handle = context.contentResolver.openFileDescriptor(rom.uri, "r") ?: return@artworkResult null
    ParcelFileDescriptor.AutoCloseInputStream(handle).use { input ->
        NitroArt.open(ChannelRomBytes(input.channel))?.let(block)
    }
}.getOrNull()

internal fun ArtImage.bitmap(): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
