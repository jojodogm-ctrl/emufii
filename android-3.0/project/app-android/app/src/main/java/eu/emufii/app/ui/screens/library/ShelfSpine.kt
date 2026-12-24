package eu.emufii.app.ui.screens.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import eu.emufii.app.ImageWork
import eu.emufii.app.R
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.CoverTone
import eu.emufii.app.artwork.GameArt
import eu.emufii.app.artwork.PhysicalMediaArtwork
import eu.emufii.app.artwork.saveArtworkBitmap
import eu.emufii.app.library.Rom
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The sleeve with the spine its case wears. One made here stays apart from a printed one: the release is still asked
 * for its scan ([ShelfSleeve.hasPrintedSpine]), which then takes its place, and its file never speaks for a scan.
 */
internal fun ShelfSleeve.withSpine(context: Context, rom: Rom, jacket: ShelfSleeve?, own: String?): ShelfSleeve {
    val printed = faces["spine"]
    if (printed != null && own != null && sources["spine"] == own) return this
    val model = shelfModel(rom.console)
    val spine = resolveSpine<Pair<Bitmap, Any>>(
        own = {
            own?.let { url ->
                ownSpine(url)?.let { scan ->
                    val length = min(max(scan.width, scan.height), FACE_PX)
                    spinePicture(scan, spineWidth(model, length), length, cover = false).also { scan.recycle() } to url
                }
            }
        },
        printed = { printed?.let { it to Unit } },
        made = {
            val source = sources["front"] ?: sources["full"]
            val tone = front?.let { CoverTone.read(source, it)?.toArgb() } ?: rom.accentArgb
            val design = rom.spineDesign(tone)
            val file = madeSpineFile(context, design)
            val cached = jacket?.takeIf { it.spineMade && it.sources["spine"] == file }?.faces?.get("spine")
            (cached ?: madeSpine(context, design)) to file
        },
    ) ?: return this
    if (spine.source == SpineSource.Printed) return if (sources["spine"] is File) copy(sources = sources - "spine") else this
    val (face, source) = spine.image
    return copy(faces = faces + ("spine" to face), sources = sources + ("spine" to source), spineMade = spine.source == SpineSource.Made)
}

/**
 * [this] for a case the shelf did not cut: the player's own spine over the release's, and one made like the box where
 * the release has neither a spine nor a wrap to take it from. [front] is where the front comes from, its tone read.
 */
internal suspend fun JSONObject.withSpine(context: Context, rom: Rom, front: Any? = null): JSONObject {
    val spine = withContext(ImageWork) {
        resolveSpine(
            own = { ArtworkStore(context).spineFor(rom)?.let(::ownSpine)?.let(PhysicalMediaArtwork::encode) },
            printed = { optString("spine").ifEmpty { null } ?: optString("full").ifEmpty { null } },
            made = {
                val source = front ?: optJSONObject("sources")?.optJSONObject("front")?.optString("url")
                val cover = source?.let { loadSpineImage(context, it, 160) }
                PhysicalMediaArtwork.encode(madeSpine(context, rom, source, cover))
            },
        )
    }
    if (spine == null || spine.source == SpineSource.Printed) return this
    return JSONObject(this, keys().asSequence().toList().toTypedArray()).put("spine", spine.image)
}

/** The spine made for [rom] after its [front], whose tone is kept under [source]. */
private fun loadTone(rom: Rom, source: Any?, front: Bitmap?): Int? =
    (front?.let { CoverTone.read(source, it) } ?: CoverTone.of(source))?.toArgb() ?: rom.accentArgb

internal fun madeSpine(context: Context, rom: Rom, source: Any?, front: Bitmap?): Bitmap =
    madeSpine(context, rom.spineDesign(loadTone(rom, source, front)))

/** [spine], a scan or a strip of any size, as [model]'s case shows it, [height] long. */
internal fun spineThumbnail(spine: Bitmap, model: String, height: Int): Bitmap =
    spinePicture(spine, spineWidth(model, height), height, cover = false)

/**
 * A picture of the player's as [rom]'s spine. Cut to the spine's shape here, once: the shelf and the box viewer
 * refuse a spine wider than half its length.
 */
internal suspend fun importSpine(context: Context, rom: Rom, picture: Uri): Boolean = withContext(Dispatchers.IO) {
    val image = loadSpineImage(context, picture, FACE_PX) ?: return@withContext false
    saveSpine(context, rom, image)
}

internal fun saveSpine(context: Context, rom: Rom, image: Bitmap): Boolean {
    val spine = spinePicture(image, spineWidth(shelfModel(rom.console), FACE_PX), FACE_PX, cover = true)
    val dir = File(context.filesDir, "art")
    val name = GameArt.keyOf(rom).replace(Regex("[^A-Za-z0-9._-]"), "_") + "-spine-"
    val target = File(dir, name + UUID.randomUUID())
    return try {
        if (!saveArtworkBitmap(target, spine, IMPORT_QUALITY)) false
        else {
            ArtworkStore(context).chooseSpine(rom, Uri.fromFile(target).toString())
            true
        }
    } finally {
        spine.recycle()
    }
}

private suspend fun loadSpineImage(context: Context, model: Any, size: Int): Bitmap? {
    val request = ImageRequest.Builder(context).data(model).size(size).allowHardware(false)
        .memoryCachePolicy(CachePolicy.DISABLED).build()
    return (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
}

private fun Rom.spineDesign(tone: Int?) =
    SpineDesign(shelfModel(console), console.shortLabel.uppercase(Locale.ROOT), displayName, tone, FACE_PX)

private fun ownSpine(url: String): Bitmap? =
    Uri.parse(url).takeIf { it.scheme == "file" }?.path?.let(::File)?.takeIf(File::isFile)?.let { BitmapFactory.decodeFile(it.path) }

/** Made once per design and kept: [SpineDesign.key] names it, so another name, cover or box makes another. */
private fun madeSpine(context: Context, design: SpineDesign): Bitmap {
    val file = madeSpineFile(context, design)
    if (file.isFile) BitmapFactory.decodeFile(file.path)?.let { return it }
    return drawSpine(context, design).also { saveArtworkBitmap(file, it, 100) }
}

private fun madeSpineFile(context: Context, design: SpineDesign) = File(File(context.cacheDir, "spines"), design.key)

private fun drawSpine(context: Context, design: SpineDesign): Bitmap {
    val width = design.width.toFloat()
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold(context) }
    val layout = spineLayout(design.width, design.height, design.console, design.title) { text, size ->
        paint.textSize = size
        paint.measureText(text)
    }
    val inks = design.inks
    return Bitmap.createBitmap(design.width, design.height, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = Canvas(bitmap)
        fun line(text: SpineText, ink: Int, x: Float, middle: Float) {
            paint.color = ink
            paint.textSize = text.size
            canvas.drawText(text.text, x, middle - (paint.ascent() + paint.descent()) / 2f, paint)
        }
        canvas.drawColor(inks.paper)
        paint.color = inks.band
        canvas.drawRect(0f, 0f, width, layout.band, paint)
        paint.textAlign = Paint.Align.CENTER
        if (layout.across) line(layout.label, inks.label, width / 2f, layout.band / 2f)
        // As the shelf's own scans read: from the head of the case down.
        canvas.rotate(90f)
        if (!layout.across) line(layout.label, inks.label, layout.band / 2f, -width / 2f)
        paint.textAlign = Paint.Align.LEFT
        line(layout.title, inks.title, layout.titleStart, -width / 2f)
    }
}

private fun spinePicture(image: Bitmap, width: Int, height: Int, cover: Boolean): Bitmap {
    val fit = spineFit(image.width, image.height, width, height, cover)
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { out ->
        out.setHasAlpha(image.hasAlpha())
        val transform = Matrix().apply {
            setTranslate(-image.width / 2f, -image.height / 2f)
            if (fit.turned) postRotate(90f)
            postScale(fit.scale, fit.scale)
            postTranslate(width / 2f, height / 2f)
        }
        Canvas(out).drawPaint(Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(transform) }
        })
    }
}

@Volatile
private var boldFace: Typeface? = null

private fun bold(context: Context): Typeface = boldFace
    ?: Typeface.create(ResourcesCompat.getFont(context, R.font.figtree) ?: Typeface.DEFAULT, 800, false).also { boldFace = it }

private const val IMPORT_QUALITY = 92
