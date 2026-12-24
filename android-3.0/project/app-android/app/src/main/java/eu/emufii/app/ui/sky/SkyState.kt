package eu.emufii.app.ui.sky

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.SuccessResult
import coil3.toBitmap
import eu.emufii.app.artwork.COVER_REQUEST_PX
import eu.emufii.app.artwork.CoverTone
import eu.emufii.app.ui.theme.Violet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What the sky borrows from a game: its colour, and optionally its cover blurred to a wash. */
@Immutable
data class SkyTint(
    val primary: Color,
    val secondary: Color = lerp(primary, Violet, 0.45f),
    val art: ImageBitmap? = null,
)

@Stable
class SkyState {
    var tint by mutableStateOf<SkyTint?>(null)

    /** 0..1, how much of the cover wash shows; the shell sets it per page. */
    var artAlpha by mutableFloatStateOf(1f)

    /** The home's picture, blurred ([HomePictureEffect]), and whether the page shown stands on it. */
    internal var picture by mutableStateOf<SoftPicture?>(null)
    var pictured by mutableStateOf(false)

    /** In dp from the window's top, the desktop's `sky.horizon(y)`: where the planet's edge rises. Null hides it; only the library shows it. */
    var horizon by mutableStateOf<Float?>(null)

    /** A page's own art hides the whole sky: drawn underneath anyway, it was several full-screen passes a frame for nothing. */
    var covered by mutableStateOf(false)
}

val LocalSky = staticCompositionLocalOf<SkyState?> { null }

/** Sets the sky's tint while this is composed; it stays after, until something else sets it. */
@Composable
fun SkyTintEffect(tint: SkyTint?) {
    val sky = LocalSky.current ?: return
    LaunchedEffect(sky, tint) { sky.tint = tint }
}

/** Tints the sky from a cover: [model] is the same one the tile hands to Coil (`rememberTileArt(rom).model`). */
@Composable
fun SkyCoverEffect(model: Any?, fallback: Color? = null) {
    val context = LocalContext.current
    val art by produceState<ImageBitmap?>(SkyArt.cached(model), model) {
        value = SkyArt.load(context, model)
    }
    // The stored accent first and the cover's own tone a moment later turned the sky twice per game: the cover
    // gets a short head start, and until a colour is known the sky keeps the last game's.
    var patient by remember(model) { mutableStateOf(CoverTone.of(model) == null) }
    LaunchedEffect(model) {
        delay(TONE_PATIENCE_MS)
        patient = false
    }
    val tone = CoverTone.of(model) ?: fallback?.takeIf { !patient }
    val tint = remember(tone, art) { tone?.let { SkyTint(it, art = art) } }
    if (tint != null) SkyTintEffect(tint)
}

private const val TONE_PATIENCE_MS = 350L

object SkyArt {
    private val cache = LruCache<Any, ImageBitmap>(CACHE_SIZE)

    fun cached(model: Any?): ImageBitmap? = model?.let { cache.get(it) }

    suspend fun load(context: Context, model: Any?): ImageBitmap? {
        if (model == null) return null
        cache.get(model)?.let { return it }
        // Decoded readable: a hardware bitmap had its pixels copied back on the render thread, a few milliseconds
        // taken from the frame every time the selection settled.
        val result = SingletonImageLoader.get(context).execute(
            ImageRequest.Builder(context).data(model).size(COVER_REQUEST_PX).allowHardware(false).build()
        ) as? SuccessResult ?: return null
        CoverTone.learn(model, result.image)
        val baked = withContext(Dispatchers.Default) {
            runCatching { wash(result.image.toBitmap()) }.getOrNull()
        } ?: return null
        cache.put(model, baked)
        return baked
    }

    /**
     * The desktop's 72 by 44 canvas: the cover centred at 62 %, 40 %, scaled to cover 110 %, `blur(5px)
     * saturate(1.35)`. Stretched by the GPU, the blur does the rest; the oval mask is applied at full size.
     */
    internal fun wash(source: Bitmap): ImageBitmap {
        val readable = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val cover = maxOf(W.toFloat() / readable.width, H.toFloat() / readable.height) * 1.1f
        val dw = readable.width * cover
        val dh = readable.height * cover
        val left = W * 0.62f - dw / 2f
        val top = H * 0.42f - dh / 2f
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.35f) })
        }
        canvas.drawBitmap(readable, null, android.graphics.RectF(left, top, left + dw, top + dh), paint)
        val pixels = IntArray(W * H)
        out.getPixels(pixels, 0, W, 0, 0, W, H)
        gaussian(pixels)
        out.setPixels(pixels, 0, W, 0, 0, W, H)
        return out.sealed()
    }

    /** Canvas `blur(5px)`: sigma 5, the edges fading into transparency as the browser's does. */
    private fun gaussian(px: IntArray) {
        val radius = (SIGMA * 3).toInt()
        val kernel = FloatArray(radius * 2 + 1) { i ->
            val x = (i - radius).toFloat()
            kotlin.math.exp(-(x * x) / (2 * SIGMA * SIGMA))
        }
        val sum = kernel.sum()
        for (i in kernel.indices) kernel[i] /= sum
        val pre = Array(4) { FloatArray(W * H) }
        for (i in px.indices) {
            val p = px[i]
            val a = (p ushr 24) / 255f
            pre[0][i] = a
            pre[1][i] = ((p shr 16) and 0xFF) / 255f * a
            pre[2][i] = ((p shr 8) and 0xFF) / 255f * a
            pre[3][i] = (p and 0xFF) / 255f * a
        }
        val tmp = FloatArray(W * H)
        for (ch in 0 until 4) {
            val src = pre[ch]
            for (y in 0 until H) for (x in 0 until W) {
                var acc = 0f
                for (k in -radius..radius) {
                    val sx = x + k
                    if (sx in 0 until W) acc += src[y * W + sx] * kernel[k + radius]
                }
                tmp[y * W + x] = acc
            }
            for (y in 0 until H) for (x in 0 until W) {
                var acc = 0f
                for (k in -radius..radius) {
                    val sy = y + k
                    if (sy in 0 until H) acc += tmp[sy * W + x] * kernel[k + radius]
                }
                src[y * W + x] = acc
            }
        }
        for (i in px.indices) {
            val a = pre[0][i].coerceIn(0f, 1f)
            if (a <= 0.0001f) { px[i] = 0; continue }
            fun c(v: Float) = ((v / a) * 255f).roundToInt().coerceIn(0, 255)
            px[i] = ((a * 255f).roundToInt() shl 24) or (c(pre[1][i]) shl 16) or (c(pre[2][i]) shl 8) or c(pre[3][i])
        }
    }

    private const val W = 72
    private const val H = 44
    private const val SIGMA = 5f
    private const val CACHE_SIZE = 32
}
