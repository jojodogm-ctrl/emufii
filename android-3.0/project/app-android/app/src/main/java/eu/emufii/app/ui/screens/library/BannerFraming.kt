package eu.emufii.app.ui.screens.library

import android.util.LruCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import coil3.BitmapImage
import coil3.ImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import eu.emufii.app.ImageWork
import kotlinx.coroutines.withContext
import kotlin.math.abs

internal data class BannerFraming(val insetX: Float, val insetY: Float) : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size) = ContentScale.Crop.computeScaleFactor(
        Size(srcSize.width * (1f - 2f * insetX), srcSize.height * (1f - 2f * insetY)),
        dstSize,
    )

    companion object {
        private const val SAMPLE = 320
        private val frames by lazy { LruCache<Any, ContentScale>(256) }

        suspend fun read(loader: ImageLoader, image: ImageResult): ContentScale {
            if (image !is SuccessResult || image.image !is BitmapImage) return ContentScale.Crop
            val request = image.request
            val data = request.data
            frames.get(data)?.let { return it }
            val sample = ImageRequest.Builder(request.context).data(data)
                .size(SAMPLE, SAMPLE).scale(Scale.FIT).precision(Precision.EXACT)
                .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED)
                .networkCachePolicy(CachePolicy.DISABLED).build()
            val result = loader.execute(sample) as? SuccessResult ?: return ContentScale.Crop
            val bitmap = (result.image as? BitmapImage)?.bitmap ?: return ContentScale.Crop
            val framing = withContext(ImageWork) {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                bannerFraming(pixels, bitmap.width, bitmap.height)
            }
            val scale = if (framing.insetX == 0f && framing.insetY == 0f) ContentScale.Crop else framing
            frames.put(data, scale)
            return scale
        }
    }
}

internal fun bannerFraming(pixels: IntArray, width: Int, height: Int): BannerFraming = BannerFraming(
    pairedInset(width, height) { x, y -> pixels[y * width + x] },
    pairedInset(height, width) { y, x -> pixels[y * width + x] },
)

// An artwork seam must run almost the full length of both edges, with little detail outside it.
private inline fun pairedInset(span: Int, length: Int, pixel: (Int, Int) -> Int): Float {
    if (span < 24 || length < 24) return 0f
    val first = bandEdge(span, length, pixel)
    if (first == 0) return 0f
    val last = bandEdge(span, length) { x, y -> pixel(span - 1 - x, y) }
    if (last == 0 || abs(first - last) > maxOf(2, span / 60)) return 0f
    return (maxOf(first, last) + 1).toFloat() / span
}

private inline fun bandEdge(span: Int, length: Int, pixel: (Int, Int) -> Int): Int {
    val detail = FloatArray(span + 1)
    for (x in 0 until span) {
        var sum = 0
        for (y in 1 until length) sum += difference(pixel(x, y - 1), pixel(x, y))
        detail[x + 1] = detail[x] + sum.toFloat() / (length - 1)
    }
    var strongest = 0
    var edge = 0
    for (x in maxOf(3, span / 70)..span / 4) {
        val outside = detail[x - 2] / (x - 2)
        val start = x + 2
        val end = start + maxOf(6, x)
        val inside = (detail[end] - detail[start]) / (end - start)
        if (outside > 5.5f || outside > inside * 0.55f) continue
        var count = 0
        var contrast = 0
        for (y in 0 until length) {
            val change = difference(pixel(x - 1, y), pixel(x + 1, y))
            if (change >= 18) count++
            contrast += change
        }
        if (count * 5 >= length * 4 && contrast >= 36 * length && contrast > strongest) {
            strongest = contrast
            edge = x
        }
    }
    return edge
}

private fun difference(a: Int, b: Int): Int {
    val rgb = abs((a shr 16 and 255) - (b shr 16 and 255)) +
        abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255))
    return maxOf(rgb / 3, abs((a ushr 24) - (b ushr 24)))
}
