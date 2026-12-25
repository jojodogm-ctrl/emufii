package eu.emufii.app.ui.wallpaper

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import eu.emufii.app.theme.ThemeArtAsset
import eu.emufii.app.theme.ThemeArtProject
import eu.emufii.app.theme.ThemeArtStore
import eu.emufii.app.ui.rememberAnimationsEnabled
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberArtBank(): ThemeArtProject {
    val context = LocalContext.current
    val bank by remember(context) { ThemeArtStore.get(context) }.project.collectAsStateWithLifecycle()
    return bank
}

/** A picture's proportions, whether it is small enough for its pixels to be the drawing, and whether it leaves none of its rectangle clear. */
internal class ArtFrame(val aspect: Float, val pixels: Boolean, val solid: Boolean) {
    companion object {
        private val known = ConcurrentHashMap<String, ArtFrame>()

        fun known(asset: ThemeArtAsset): ArtFrame? = if (asset.ext == "obj") MODEL else known[asset.id]

        fun read(asset: ThemeArtAsset, file: File): ArtFrame? = known(asset) ?: run {
            val head = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, head)
            if (head.outWidth <= 0 || head.outHeight <= 0) return null
            val width = head.outWidth / asset.ticks.size.coerceAtLeast(1)
            ArtFrame((width / head.outHeight.toFloat()).coerceIn(ASPECT_MIN, 1f / ASPECT_MIN), maxOf(width, head.outHeight) <= PIXELS_MAX, head.outMimeType == "image/jpeg")
                .also { known[asset.id] = it }
        }

        private val MODEL = ArtFrame(1f, pixels = false, solid = false)
        private const val ASPECT_MIN = 0.1f
        private const val PIXELS_MAX = 256
    }
}

/** Null until its file has been looked at. */
@Composable
internal fun rememberArtFrame(asset: ThemeArtAsset): ArtFrame? {
    val context = LocalContext.current
    val frame by produceState(ArtFrame.known(asset), asset) {
        if (value == null) value = withContext(Dispatchers.IO) { ArtFrame.read(asset, ThemeArtStore.get(context).picture(asset)) }
    }
    return frame
}

/** Any picture of the bank: a strip plays, a model stands in relief. A sound has none. */
@Composable
internal fun ArtPicture(asset: ThemeArtAsset, modifier: Modifier, label: String? = null, pixels: Boolean = true) {
    val context = LocalContext.current
    val file = remember(asset) { ThemeArtStore.get(context).picture(asset) }
    when {
        asset.ticks.isNotEmpty() -> SavedStrip(file, asset.ticks, modifier, rememberAnimationsEnabled())
        asset.ext == "obj" -> ModelArt(file, modifier)
        else -> AsyncImage(file, label, modifier, filterQuality = if (pixels) FilterQuality.None else FilterQuality.Medium)
    }
}
