package eu.emufii.app.ui.sky

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import eu.emufii.app.artwork.rememberHeroArt
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.SurfacePage
import eu.emufii.app.ui.theme.themeSurfacePaint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** The home's picture, its hero or without one its cover, blurred once into a few pixels: what the menus stand on. */
internal object HomePicture {
    private val cache = LruCache<Any, ImageBitmap>(CACHED)

    fun cached(model: Any): ImageBitmap? = cache.get(model)

    suspend fun load(context: Context, model: Any): ImageBitmap? {
        cached(model)?.let { return it }
        val result = SingletonImageLoader.get(context).execute(
            ImageRequest.Builder(context).data(model).size(WIDTH * 2, HEIGHT * 2).allowHardware(false).build()
        ) as? SuccessResult ?: return null
        return withContext(Dispatchers.Default) { runCatching { bake(result.image.toBitmap()) }.getOrNull() }?.also { cache.put(model, it) }
    }

    private fun bake(source: Bitmap): ImageBitmap {
        val out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val scale = maxOf(WIDTH.toFloat() / source.width, HEIGHT.toFloat() / source.height)
        val w = source.width * scale
        val h = source.height * scale
        val left = (WIDTH - w) / 2f
        val top = (HEIGHT - h) / 2f
        android.graphics.Canvas(out).drawBitmap(source, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        val pixels = IntArray(WIDTH * HEIGHT)
        out.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        soften(pixels, WIDTH, HEIGHT, REACH)
        out.setPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        return out.sealed()
    }

    private const val WIDTH = 240
    private const val HEIGHT = 135
    private const val REACH = 3
    private const val CACHED = 4
}

/** Three box passes each way, a gaussian to the eye. The edges are held: faded out, they framed the window in black. */
internal fun soften(pixels: IntArray, width: Int, height: Int, reach: Int) {
    val line = IntArray(maxOf(width, height))
    repeat(3) {
        for (y in 0 until height) boxed(pixels, line, y * width, 1, width, reach)
        for (x in 0 until width) boxed(pixels, line, x, width, height, reach)
    }
}

private fun boxed(pixels: IntArray, line: IntArray, from: Int, step: Int, count: Int, reach: Int) {
    for (i in 0 until count) line[i] = pixels[from + i * step]
    var red = 0
    var green = 0
    var blue = 0
    for (i in -reach..reach) {
        val c = line[i.coerceIn(0, count - 1)]
        red += c shr 16 and 0xFF
        green += c shr 8 and 0xFF
        blue += c and 0xFF
    }
    val window = reach * 2 + 1
    for (i in 0 until count) {
        pixels[from + i * step] = (0xFF shl 24) or (red / window shl 16) or (green / window shl 8) or (blue / window)
        val gone = line[(i - reach).coerceAtLeast(0)]
        val next = line[(i + reach + 1).coerceAtMost(count - 1)]
        red += (next shr 16 and 0xFF) - (gone shr 16 and 0xFF)
        green += (next shr 8 and 0xFF) - (gone shr 8 and 0xFF)
        blue += (next and 0xFF) - (gone and 0xFF)
    }
}

/** Keeps the sky's picture on [rom], the game the home shows; with none the last one stays. */
@Composable
internal fun HomePictureEffect(rom: Rom?) {
    val sky = LocalSky.current ?: return
    val context = LocalContext.current
    val model by rememberHeroArt(rom)
    LaunchedEffect(sky, model) {
        val shown = model ?: return@LaunchedEffect
        HomePicture.cached(shown)?.let {
            sky.picture = it
            return@LaunchedEffect
        }
        delay(SETTLE_MS)
        HomePicture.load(context, shown)?.let { sky.picture = it }
    }
}

/** The picture a page of menus wears here: none on OLED's black, nor where the theme hangs its own on [surface]. */
@Composable
internal fun homePicture(surface: String): ImageBitmap? {
    if (oledInk() || themeSurfacePaint(surface, LocalEmufiiDarkTheme.current) != null) return null
    return LocalSky.current?.picture
}

@Composable
internal fun HomePictureFace(picture: ImageBitmap, modifier: Modifier = Modifier, shown: () -> Float = { 1f }) {
    Canvas(modifier.fillMaxSize().graphicsLayer { alpha = shown(); compositingStrategy = CompositingStrategy.ModulateAlpha }) {
        val scale = maxOf(size.width / picture.width, size.height / picture.height)
        val w = picture.width * scale
        val h = picture.height * scale
        drawImage(
            picture,
            dstOffset = IntOffset(((size.width - w) / 2f).roundToInt(), ((size.height - h) / 2f).roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()),
            filterQuality = FilterQuality.Low,
        )
    }
}

/**
 * Over the picture for the eye alone, never in the pane the plates frost: their ink laid over a picture already dimmed
 * gave near-black menus.
 */
@Composable
internal fun HomePictureVeil(modifier: Modifier = Modifier, shown: () -> Float = { 1f }) {
    val night = LocalEmufiiDarkTheme.current
    Canvas(modifier.fillMaxSize().graphicsLayer { alpha = shown(); compositingStrategy = CompositingStrategy.ModulateAlpha }) {
        if (night) {
            drawRect(Color.Black.copy(alpha = 0.40f))
            drawRect(Brush.verticalGradient(0f to VeilInk.copy(alpha = 0.30f), 0.4f to VeilInk.copy(alpha = 0.12f), 1f to VeilInk.copy(alpha = 0.34f)))
        } else drawRect(Color.White.copy(alpha = 0.18f))
    }
}

/** Where a page of menus stands in a window the sky does not reach: the home's picture recorded into [pane], or its own [room]. */
@Composable
internal fun MenuRoom(surface: String, pane: LayerBackdrop, room: @Composable (Modifier) -> Unit) {
    val picture = homePicture(surface) ?: return room(Modifier.layerBackdrop(pane))
    HomePictureFace(picture, Modifier.layerBackdrop(pane))
    HomePictureVeil()
}

/** How much of the picture the sky shows: whole on every page but the library, which paints its own. */
@Composable
internal fun skyPicture(): State<Float> {
    val sky = LocalSky.current
    val worn = sky?.pictured == true && homePicture(SurfacePage.current) != null
    return animateFloatAsState(if (worn) 1f else 0f, beat(PICTURE_MS), label = "sky-picture")
}

private val VeilInk = Color(0xFF161028)
private const val SETTLE_MS = 500L
private const val PICTURE_MS = 450
