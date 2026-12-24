package eu.emufii.app.gameart

import android.content.Context
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

internal suspend fun gameAssetGroups(context: Context, rom: Rom): List<ArtCandidate> = withContext(Dispatchers.IO) {
    val job = currentCoroutineContext()
    readGameAssets(context, rom) { bytes ->
        when (rom.console) {
            Console.DS -> NitroArt.open(bytes)?.candidates { !job.isActive }
            Console.NES -> NesArt.groups(bytes)
            else -> null
        }
    }.orEmpty()
}

internal suspend fun gameAssetImages(context: Context, rom: Rom, group: ArtCandidate): List<ArtImage> =
    withContext(Dispatchers.IO) {
        readGameAssets(context, rom) { bytes ->
            when (rom.console) {
                Console.DS -> NitroArt.open(bytes)?.decode(group)
                Console.NES -> NesArt.decode(bytes, group)
                else -> null
            }
        }.orEmpty()
    }

internal suspend fun dsModelFiles(context: Context, rom: Rom, group: ArtCandidate): List<Pair<String, ByteArray>> =
    withContext(Dispatchers.IO) {
        if (rom.console != Console.DS || !group.tiles.endsWith(".nsbmd", ignoreCase = true)) return@withContext emptyList()
        readGameAssets(context, rom) { bytes ->
            val fs = NitroFs.open(bytes) ?: return@readGameAssets emptyList()
            val archive = group.archive?.let { name ->
                fs.find(name)?.let { fs.read(it) }?.let(Narc::open) ?: return@readGameAssets emptyList()
            }
            val files = if (archive == null) fs.files.map { it.path } else archive.files.map { it.path }
            val path = group.tiles
            val stem = path.substringBeforeLast('.')
            val companions = files.filter { file ->
                file.substringBeforeLast('.').equals(stem, ignoreCase = true) &&
                    file.substringAfterLast('.').lowercase() in MODEL_COMPANIONS
            }
            var remaining = 24 * 1024 * 1024
            (listOf(path) + companions.take(12)).mapNotNull { name ->
                if (remaining <= 0) return@mapNotNull null
                val file = if (archive == null) fs.find(name)?.let { fs.read(it) } else archive.find(name)?.let { archive.read(it) }
                val format = when (name.substringAfterLast('.').lowercase()) {
                    "nsbmd" -> "BMD0"
                    "nsbtx" -> "BTX0"
                    "nsbca" -> "BCA0"
                    "nsbta" -> "BTA0"
                    "nsbtp" -> "BTP0"
                    "nsbva" -> "BVA0"
                    else -> return@mapNotNull null
                }
                val data = file?.takeIf { it.hasTag(0, format) } ?: file?.let(NitroLz::unpack)
                data?.takeIf { it.size <= remaining && it.hasTag(0, format) }?.let {
                    remaining -= it.size
                    name.substringAfterLast('/') to it
                }
            }.takeIf { it.firstOrNull()?.first == path.substringAfterLast('/') }.orEmpty()
        }.orEmpty()
    }

private fun <T> readGameAssets(context: Context, rom: Rom, block: (RomBytes) -> T): T? = artworkResult {
    val handle = context.contentResolver.openFileDescriptor(rom.uri, "r") ?: return@artworkResult null
    ParcelFileDescriptor.AutoCloseInputStream(handle).use { input -> block(ChannelRomBytes(input.channel)) }
}.getOrNull()

internal suspend fun gameSounds(context: Context, rom: Rom) = withContext(Dispatchers.IO) {
    readGameAssets(context, rom, ::soundClips).orEmpty()
}

internal suspend fun gameWave(context: Context, rom: Rom, clip: SoundClip) = withContext(Dispatchers.IO) {
    readGameAssets(context, rom) { waveFile(it.read(clip.offset, clip.length)) }
}

private val MODEL_COMPANIONS = setOf("nsbtx", "nsbca", "nsbta", "nsbtp", "nsbva")

internal fun ArtImage.bitmap(): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
