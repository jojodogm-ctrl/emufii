package eu.emufii.app.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import org.json.JSONObject

data class FrameEntry(val id: String, val names: Map<String, String>, val order: Int, val avatarFraction: Float) {
    fun name(language: String): String = names[language] ?: names["en"] ?: names.values.firstOrNull() ?: id
}

/** `shared/profile-frames/frames.json`; an id the app has no picture for is still known, so it is never shown as unknown. */
internal fun parseFrameCatalogue(text: String): List<FrameEntry> {
    val json = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
    val shared = fractionOf(json.optJSONObject("avatar")) ?: DEFAULT_FRACTION
    val frames = json.optJSONArray("frames") ?: return emptyList()
    return (0 until frames.length()).mapNotNull { index ->
        val entry = frames.optJSONObject(index) ?: return@mapNotNull null
        val id = entry.optString("id").takeIf { FRAME_ID.matches(it) } ?: return@mapNotNull null
        val names = entry.optJSONObject("name")?.let { n ->
            n.keys().asSequence().mapNotNull { k -> n.optString(k).takeIf { it.isNotBlank() }?.let { k to it.take(40) } }.toMap()
        } ?: emptyMap()
        FrameEntry(id, names, entry.optInt("order", index + 1), fractionOf(entry.optJSONObject("avatar")) ?: shared)
    }.distinctBy { it.id }.sortedBy { it.order }
}

private fun fractionOf(avatar: JSONObject?): Float? =
    avatar?.optDouble("size", Double.NaN)?.toFloat()?.takeIf { it in MIN_FRACTION..1f }

private val FRAME_ID = Regex("[a-z0-9_-]{1,32}")
private const val DEFAULT_FRACTION = 0.75f
// Below this the avatar would be a dot in a frame drawn for it at three quarters.
private const val MIN_FRACTION = 0.3f

object ProfileFrames {
    @Volatile
    private var catalogue: List<FrameEntry>? = null

    fun catalogue(context: Context): List<FrameEntry> = catalogue ?: synchronized(this) {
        catalogue ?: runCatching {
            context.assets.open("$DIR/frames.json").use { String(it.readBytes(), Charsets.UTF_8) }
        }.map(::parseFrameCatalogue).getOrDefault(emptyList()).also { catalogue = it }
    }

    fun entry(context: Context, id: String?): FrameEntry? = id?.let { wanted -> catalogue(context).firstOrNull { it.id == wanted } }

    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val missing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Rounded up to a power of two: a list of 34 dp faces shares one bitmap, a frame is never upscaled. */
    internal fun bucket(px: Int): Int {
        var side = MIN_SIDE
        while (side < px && side < SOURCE_SIDE) side *= 2
        return side
    }

    fun cached(id: String, px: Int): Bitmap? = cache.get("$id@${bucket(px)}")

    /** Off the main thread: decodes the 512 px source down to the bucket once, then serves it from memory. */
    fun load(context: Context, id: String, px: Int): Bitmap? {
        val side = bucket(px)
        val key = "$id@$side"
        cache.get(key)?.let { return it }
        if (id in missing) return null
        val bitmap = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.assets.open("$DIR/$id.png").use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= side) sample *= 2
            val decoded = context.assets.open("$DIR/$id.png").use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null
            if (decoded.width == side) decoded
            else Bitmap.createScaledBitmap(decoded, side, side, true).also { if (it !== decoded) decoded.recycle() }
        }.getOrNull()
        if (bitmap == null) {
            missing += id
            return null
        }
        cache.put(key, bitmap)
        return bitmap
    }

    private const val DIR = "profile-frames"
    private const val MIN_SIDE = 64
    private const val SOURCE_SIDE = 512
    private const val CACHE_BYTES = 8 * 1024 * 1024
}
