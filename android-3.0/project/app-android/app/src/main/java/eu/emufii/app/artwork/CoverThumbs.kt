package eu.emufii.app.artwork

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Small covers for the flat tiles, kept apart from the loader's cache so the large scans cannot push them out.
 */
internal object CoverThumbs {
    private data class Thumb(val model: Any, val bitmap: Bitmap)

    private val reads = Semaphore(PARALLEL)
    private val thumbs = object : LruCache<String, Thumb>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Thumb) = value.bitmap.allocationByteCount
    }

    fun of(rom: Rom): Bitmap? = thumbs.get(rom.uri.toString())?.bitmap

    fun saved(app: Context, url: String): Boolean = file(app, url)?.isFile == true

    suspend fun prepare(app: Context, rom: Rom, model: Any): Boolean {
        val key = rom.uri.toString()
        if (thumbs.get(key)?.model == model) return true
        return reads.withPermit {
            if (thumbs.get(key)?.model == model) return@withPermit true
            val saved = file(app, model)
            val existing = saved?.takeIf { it.isFile }
            val bitmap = existing?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() } ?: run {
                val data = (model as? String)?.let { PhysicalImages.model(app, it, COVER_REQUEST_PX, FACE_FETCH_PX) } ?: model
                val result = SingletonImageLoader.get(app).execute(ImageRequest.Builder(app).data(data).size(THUMB_PX)
                    .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()) as? SuccessResult ?: return@withPermit false
                result.image.toBitmap().also { if (saved != null) saveArtworkBitmap(saved, it, QUALITY, replace = existing != null) }
            }
            thumbs.put(key, Thumb(model, bitmap))
            CoverTone.learn(model, bitmap)
            true
        }
    }

    /** [cover] gives each game's cover as the screens draw it; null leaves the game out. Call on IO. */
    suspend fun warm(context: Context, roms: List<Rom>, onProgress: (Float) -> Unit = {}, cover: suspend (Rom) -> Any?) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        var done = 0
        onProgress(if (roms.isEmpty()) 1f else 0f)
        roms.forEachArtwork(PARALLEL) { rom ->
            try {
                artworkResult { cover(rom)?.let { prepare(app, rom, it) } }
            } finally {
                onProgress(synchronized(roms) { ++done }.toFloat() / roms.size)
            }
        }
    }

    /**
     * Kept on the device too: decoded again from each cover at every launch, a thousand-game library spent seconds of
     * the splash on them. An embedded icon's copy follows its file's date.
     */
    private fun file(app: Context, model: Any): File? {
        val key = when (model) {
            is String -> model
            is File -> "file:${model.path}:${model.lastModified()}"
            else -> return null
        }
        return File(app.filesDir, "$DIRECTORY/${manualCacheKey(key)}")
    }

    private const val DIRECTORY = "cover-thumbs"
    private const val QUALITY = 90
    private const val THUMB_PX = 160
    private const val PARALLEL = 3
    // About 100 KB a cover: a thousand games fit.
    private const val MAX_BYTES = 96 * 1024 * 1024
}
