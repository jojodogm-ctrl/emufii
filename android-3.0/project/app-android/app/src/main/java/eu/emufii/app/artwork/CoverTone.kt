package eu.emufii.app.artwork

import android.graphics.Bitmap
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import coil3.Image
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object CoverTone {

    /** Plain map plus a counter created at app start: a state born during composition crashed the lazy list prefetch. */
    private val tones = ConcurrentHashMap<Any, Color>()
    private val pending: MutableSet<Any> = ConcurrentHashMap.newKeySet()
    private val arrived = Snapshot.global { mutableIntStateOf(0) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var app: android.content.Context? = null

    /**
     * Called from `EmufiiApplication.onCreate`, so the counter exists before any screen. The tones learnt on earlier
     * launches come back from the disk: the sky and the tiles had their colour only once each cover had decoded.
     */
    fun warm(context: android.content.Context) {
        app = context.applicationContext
        scope.launch {
            val read = runCatching { readTones(file(context.applicationContext).readText()) }.getOrDefault(emptyMap())
            if (read.isEmpty()) return@launch
            read.forEach { (model, argb) -> tones.putIfAbsent(model, Color(argb)) }
            synchronized(arrived) { arrived.intValue++ }
        }
    }

    /** For a draw lambda: subscribes the redraw to arrivals. Null until decoded, or for a grey cover. */
    fun of(model: Any?): Color? {
        arrived.intValue
        return model?.let { tones[it] }
    }

    fun learn(model: Any?, image: Image) {
        if (model == null || tones.containsKey(model) || !pending.add(model)) return
        scope.launch {
            // A hardware bitmap cannot be read, and copying it back ran on the render thread, the whole cover, every
            // new one the carousel scrolled in: a small readable decode of the same model instead, off that thread.
            val tone = runCatching {
                val source = image.toBitmap()
                val readable = if (source.config == Bitmap.Config.HARDWARE) small(model) ?: return@runCatching null else source
                dominant(Bitmap.createScaledBitmap(readable, SAMPLE, SAMPLE, true))
            }.getOrNull()
            if (tone != null) store(model, tone)
        }
    }

    /** From a software bitmap of the cover already in hand, off the main thread. */
    fun learn(model: Any?, bitmap: Bitmap) {
        if (model == null || tones.containsKey(model) || !pending.add(model)) return
        runCatching { dominant(Bitmap.createScaledBitmap(bitmap, SAMPLE, SAMPLE, true)) }.getOrNull()?.let { store(model, it) }
    }

    /**
     * The tone of a cover in hand, now: a print made after it cannot wait for [learn], nor be made again when the tone
     * lands. Kept under [model]; null for a grey cover. Off the main thread.
     */
    fun read(model: Any?, bitmap: Bitmap): Color? {
        model?.let { tones[it] }?.let { return it }
        val tone = runCatching { dominant(Bitmap.createScaledBitmap(bitmap, SAMPLE, SAMPLE, true)) }.getOrNull()
        if (model == null || tone == null) return tone
        store(model, tone)
        return tones[model] ?: tone
    }

    private fun store(model: Any, tone: Color) {
        if (tones.putIfAbsent(model, tone) != null) return
        // Straight into the global snapshot: nested per-decode snapshots failed to apply when two covers landed together.
        synchronized(arrived) { arrived.intValue++ }
        saveLater()
    }

    private var saving: kotlinx.coroutines.Job? = null

    private fun saveLater() = synchronized(this) {
        if (saving?.isActive == true) return@synchronized
        saving = scope.launch {
            kotlinx.coroutines.delay(SAVE_DELAY_MS)
            val context = app ?: return@launch
            runCatching {
                val target = file(context)
                val tmp = java.io.File(target.path + ".tmp")
                tmp.writeText(writeTones(tones.entries.take(MAX_SAVED).associate { it.key to it.value.toArgb() }))
                if (!tmp.renameTo(target)) tmp.delete()
            }
        }
    }

    private fun file(context: android.content.Context) = java.io.File(context.filesDir, FILE)

    private suspend fun small(model: Any): Bitmap? {
        val context = app ?: return null
        val request = coil3.request.ImageRequest.Builder(context).data(model).size(SAMPLE * 4)
            .allowHardware(false).memoryCachePolicy(coil3.request.CachePolicy.DISABLED).build()
        return (coil3.SingletonImageLoader.get(context).execute(request) as? coil3.request.SuccessResult)?.image?.toBitmap()
    }

    /** Dominant hue, weighted by saturation squared, so a small vivid logo does not win. */
    private fun dominant(bitmap: Bitmap): Color? {
        val weight = FloatArray(BUCKETS)
        val sums = Array(BUCKETS) { FloatArray(3) }
        val hsv = FloatArray(3)
        var coloured = 0f
        var counted = 0
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            val p = bitmap.getPixel(x, y)
            if (android.graphics.Color.alpha(p) < 128) continue
            counted++
            android.graphics.Color.colorToHSV(p, hsv)
            if (hsv[1] < 0.25f || hsv[2] < 0.18f) continue
            val w = hsv[1] * hsv[1]
            val b = ((hsv[0] / 360f) * BUCKETS).toInt().coerceIn(0, BUCKETS - 1)
            weight[b] += w
            coloured += hsv[1]
            sums[b][0] += android.graphics.Color.red(p) * w
            sums[b][1] += android.graphics.Color.green(p) * w
            sums[b][2] += android.graphics.Color.blue(p) * w
        }
        if (counted == 0 || coloured < counted * MIN_COLOURED) return null
        // A hue pooled with its two neighbours, so a gradient is not split in three.
        fun pooled(b: Int) =
            weight[b] + 0.5f * (weight[(b + BUCKETS - 1) % BUCKETS] + weight[(b + 1) % BUCKETS])
        val best = (0 until BUCKETS).maxByOrNull { pooled(it) } ?: return null
        var r = 0f; var g = 0f; var bl = 0f; var w = 0f
        for (d in -1..1) {
            val k = (best + d + BUCKETS) % BUCKETS
            r += sums[k][0]; g += sums[k][1]; bl += sums[k][2]; w += weight[k]
        }
        if (w <= 0f) return null
        val rgb = android.graphics.Color.rgb((r / w).toInt(), (g / w).toInt(), (bl / w).toInt())
        android.graphics.Color.colorToHSV(rgb, hsv)
        // Lifted a little so it reads as light, never pushed to neon.
        hsv[1] = hsv[1].coerceIn(0.45f, 0.85f)
        hsv[2] = hsv[2].coerceAtLeast(0.70f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    private const val SAMPLE = 24
    private const val BUCKETS = 18
    private const val FILE = "cover-tones.tsv"
    private const val SAVE_DELAY_MS = 3_000L
    private const val MAX_SAVED = 8_000

    /** Under this share of the picture in real colour, the cover is essentially grey. */
    private const val MIN_COLOURED = 0.06f
}

/** One line per cover: `u` and its address, or `f` and a file path, then the tone as ARGB. */
internal fun writeTones(tones: Map<Any, Int>): String = buildString {
    for ((model, argb) in tones) {
        val (tag, value) = when (model) {
            is String -> "u" to model
            is java.io.File -> "f" to model.path
            else -> continue
        }
        if (value.any { it == '\t' || it == '\n' }) continue
        append(tag).append('\t').append(value).append('\t').append(argb).append('\n')
    }
}

internal fun readTones(text: String): Map<Any, Int> = text.lineSequence().mapNotNull { line ->
    val parts = line.split('\t')
    if (parts.size != 3) return@mapNotNull null
    val argb = parts[2].toIntOrNull() ?: return@mapNotNull null
    when (parts[0]) {
        "u" -> parts[1] to argb
        "f" -> java.io.File(parts[1]) to argb
        else -> null
    }
}.toMap()

/** One fixed size everywhere: it makes Coil's memory-cache lookup synchronous and shared (no white flash). */
const val COVER_REQUEST_PX = 640
