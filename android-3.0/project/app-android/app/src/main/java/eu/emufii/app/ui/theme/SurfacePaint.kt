package eu.emufii.app.ui.theme

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawOutline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Where a picture's pixels land on a surface: scaled, then moved, in the surface's pixels. */
data class SurfacePlacement(val scaleX: Float, val scaleY: Float, val dx: Float, val dy: Float)

/** [sample] is how many of the file's pixels one decoded pixel stands for: a tile keeps the file's size, one of its pixels on one of the screen's. */
fun surfacePlacement(fit: SurfaceFit, srcW: Int, srcH: Int, dstW: Float, dstH: Float, sample: Int): SurfacePlacement = when (fit) {
    SurfaceFit.TILE -> SurfacePlacement(sample.toFloat(), sample.toFloat(), 0f, 0f)
    SurfaceFit.STRETCH -> SurfacePlacement(dstW / srcW, dstH / srcH, 0f, 0f)
    SurfaceFit.COVER -> {
        val s = maxOf(dstW / srcW, dstH / srcH)
        SurfacePlacement(s, s, (dstW - srcW * s) / 2f, (dstH - srcH * s) / 2f)
    }
}

/** The power of two a file is read at: no side over [SURFACE_MAX_SIDE], and no more than fills [wantW] by [wantH] unless tiled. */
fun surfaceSample(w: Int, h: Int, fit: SurfaceFit, wantW: Int, wantH: Int): Int {
    var s = 1
    while (w / s > SURFACE_MAX_SIDE || h / s > SURFACE_MAX_SIDE) s *= 2
    if (fit != SurfaceFit.TILE && wantW > 0 && wantH > 0) while (w / (s * 2) >= wantW && h / (s * 2) >= wantH) s *= 2
    return s
}

const val SURFACE_MAX_SIDE = 2048

/** The page the shell shows, as a surface name: the backdrop is drawn outside the pages and cannot ask them. */
object SurfacePage {
    var current by mutableStateOf(SurfaceNames.PAGE)
}

internal class SurfacePicture(val image: ImageBitmap, val sample: Int)

/** The decoded pictures of the active theme, by file. Composition and draw only: the main thread. */
internal object SurfacePictures {
    class Slot(val wantW: Int, val wantH: Int) {
        var picture by mutableStateOf<SurfacePicture?>(null)
        @Volatile var stamp = 0L
    }

    private data class Key(val path: String, val tiled: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var owner: SurfaceSpec? = null
    private val slots = HashMap<Key, Slot>()
    private val former = HashMap<Key, Slot>()

    fun release() {
        if (owner == null) return
        owner = null
        slots.clear()
        former.clear()
    }

    fun slot(spec: SurfaceSpec, image: SurfaceImage): Slot {
        if (owner !== spec) {
            owner = spec
            // Only what the new theme names again is kept, for a file that has not changed: the rest goes with the old theme.
            val named = (spec.day.values + spec.night.values).mapTo(HashSet()) { it.path }
            former.clear()
            for ((k, v) in slots) if (k.path in named && v.picture != null) former[k] = v
            slots.clear()
        }
        val key = Key(image.path, image.fit == SurfaceFit.TILE)
        return slots.getOrPut(key) {
            val screen = Resources.getSystem().displayMetrics
            val slot = Slot(screen.widthPixels, screen.heightPixels)
            val before = former.remove(key)
            scope.launch {
                val stamp = File(image.path).lastModified()
                val kept = before?.takeIf { it.stamp == stamp && it.wantW == slot.wantW && it.wantH == slot.wantH }?.picture
                val picture = kept ?: decode(image.path, image.fit, slot.wantW, slot.wantH)
                slot.stamp = stamp
                withContext(Dispatchers.Main) { slot.picture = picture }
            }
            slot
        }
    }

    private fun decode(path: String, fit: SurfaceFit, wantW: Int, wantH: Int): SurfacePicture? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null
        else {
            val sample = surfaceSample(bounds.outWidth, bounds.outHeight, fit, wantW, wantH)
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.HARDWARE
            }
            BitmapFactory.decodeFile(path, options)?.let { SurfacePicture(it.asImageBitmap(), sample) }
        }
    } catch (_: Throwable) { // OutOfMemoryError too: the surface is then drawn as with no picture
        null
    }
}

/** One surface's picture at one place on screen. Draws nothing until the file is decoded. */
class SurfacePaint internal constructor(private val spec: SurfaceImage, private val slot: SurfacePictures.Slot) {
    private var brush: ShaderBrush? = null
    private var shown: SurfacePicture? = null
    private var width = 0f
    private var height = 0f
    // SrcOver puts the tint on the picture inside the one draw: laid as a second draw, the opacity applied to each apart.
    private val filter = spec.tint?.let { ColorFilter.tint(it, BlendMode.SrcOver) }

    /** Over the surface's fill, which the caller has drawn. With no [outline] the whole box: the caller's layer clips it. */
    fun draw(scope: DrawScope, outline: Outline? = null, alpha: Float = 1f) {
        val picture = slot.picture ?: return
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 0f || h <= 0f || spec.opacity <= 0f) return
        var b = brush
        if (b == null || shown !== picture || (spec.fit != SurfaceFit.TILE && (w != width || h != height))) {
            val at = surfacePlacement(spec.fit, picture.image.width, picture.image.height, w, h, picture.sample)
            val mode = if (spec.fit == SurfaceFit.TILE) TileMode.Repeated else TileMode.Clamp
            val shader = ImageShader(picture.image, mode, mode)
            shader.setLocalMatrix(Matrix().apply {
                setScale(at.scaleX, at.scaleY)
                postTranslate(at.dx, at.dy)
            })
            b = ShaderBrush(shader)
            brush = b
            shown = picture
            width = w
            height = h
        }
        if (outline == null) scope.drawRect(b, alpha = spec.opacity * alpha, colorFilter = filter)
        else scope.drawOutline(outline, b, alpha = spec.opacity * alpha, colorFilter = filter)
    }
}

/** Null when the active theme lays no picture on [name] in this mode, its fallbacks included: the caller then draws as ever. */
@Composable
fun themeSurfacePaint(name: String, night: Boolean? = null): SurfacePaint? {
    val surfaces = ThemeRegistry.active.surfaces
    if (surfaces.isEmpty) {
        SurfacePictures.release()
        return null
    }
    val dark = night ?: (LocalEmufiiDarkTheme.current || LocalEmufiiOledTheme.current)
    val image = surfaces.resolve(name, dark) ?: return null
    val slot = SurfacePictures.slot(surfaces, image)
    return remember(image, slot) { SurfacePaint(image, slot) }
}

/** After the surface's own fill in the chain. [shape] only where no layer already clips to it. */
@Composable
fun Modifier.themeSurface(name: String, shape: Shape? = null, night: Boolean? = null): Modifier {
    val paint = themeSurfacePaint(name, night) ?: return this
    if (shape == null) return drawBehind { paint.draw(this) }
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind { paint.draw(this, outline) }
    }
}
