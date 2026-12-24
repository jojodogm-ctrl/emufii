package eu.emufii.app.ui.screens.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.LruCache
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import eu.emufii.app.ImageWork
import eu.emufii.app.artwork.PhysicalImages
import eu.emufii.app.artwork.PhysicalMediaArtwork
import eu.emufii.app.library.Rom
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The spines the page stands its games on: a release's own spine scan, else the strip between the two faces of its
 * wrap. Small and kept: a shelf of spines shows dozens at once.
 */
internal object PageSpines {
    private val strips = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun known(rom: Rom): Bitmap? = strips.get(rom.libraryKey)

    suspend fun of(context: Context, rom: Rom): Bitmap? {
        known(rom)?.let { return it }
        if (rom.console.usesShelfIcon) return null
        ShelfReleases.warm(context, listOf(rom))
        val model = shelfModel(rom.console)
        for (lot in ShelfReleases.of(rom).orEmpty()) {
            val strip = lot["spine"].orEmpty().firstNotNullOfOrNull { url ->
                read(context, url, SCAN_PX)?.takeIf { minOf(it.width, it.height) * 2 <= maxOf(it.width, it.height) }?.let(::upright)
            } ?: lot["full"].orEmpty().firstNotNullOfOrNull { url ->
                read(context, url, WRAP_PX)?.let { wrap ->
                    PhysicalMediaArtwork.withSleeveCrop(wrap, url) { sheet ->
                        val width = (sheet.width * wrapSpineShare(model, sheet.width, sheet.height)).roundToInt().coerceAtLeast(1)
                        Bitmap.createBitmap(sheet, (sheet.width - width) / 2, 0, width, sheet.height)
                    }
                }
            } ?: continue
            val kept = withContext(ImageWork) { shrunk(strip) }
            strips.put(rom.libraryKey, kept)
            return kept
        }
        return null
    }

    private suspend fun read(context: Context, url: String, px: Int): Bitmap? {
        val request = ImageRequest.Builder(context).data(PhysicalImages.model(context, url, px)).size(px).allowHardware(false).build()
        return (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
    }

    /** A spine scanned lying down is stood up, its head to the left of the scan at the top. */
    private fun upright(scan: Bitmap): Bitmap =
        if (scan.width <= scan.height) scan
        else Bitmap.createBitmap(scan, 0, 0, scan.width, scan.height, Matrix().apply { postRotate(90f) }, true)

    private fun shrunk(strip: Bitmap): Bitmap {
        if (strip.height <= KEPT_PX) return strip
        val width = (strip.width * KEPT_PX.toFloat() / strip.height).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(strip, width, KEPT_PX, true)
    }

    private const val SCAN_PX = 1024
    private const val WRAP_PX = 2048
    private const val KEPT_PX = 512
}
