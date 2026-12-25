package eu.emufii.app.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import eu.emufii.app.R
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.artwork.saveArtworkBitmap
import eu.emufii.app.gameart.WorkshopModel
import eu.emufii.app.gameart.hasTag
import eu.emufii.app.gameart.glbMesh
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class ArtScreen { Main, Panel }
internal enum class ArtSurface { Background, Foreground, Page, Card }
internal enum class ArtMotion { Still, Float, Spin, Snow, Burst, Appear, Walk, Fly, Bounce, Follow, Hide, Jump }
internal enum class ArtTrigger { Auto, Enter, Change, Idle, Touch, Hour, Month, Contact }

internal data class ThemeArtAsset(val id: String, val label: String, val source: String?, val ext: String = "webp", val ticks: List<Int> = emptyList())

internal data class ThemeArtLayer(
    val label: String,
    val theme: String,
    val screen: ArtScreen = ArtScreen.Main,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 0.3f,
    val id: String = UUID.randomUUID().toString(),
    val asset: String = id,
    val surface: ArtSurface = ArtSurface.Background,
    val motion: ArtMotion = ArtMotion.Still,
    val game: String? = null,
    val order: Int = 0,
    val duration: Int = 800,
    val intensity: Int = 12,
    val fill: Boolean = false,
    val trigger: ArtTrigger = ArtTrigger.Auto,
    val delayMs: Int = 0,
    val condition: Int = 0,
    val sound: String? = null,
    val target: String? = null,
    val travel: Float = 0.3f,
    val repeat: Boolean = false,
    val steps: List<List<ArtMotion>> = emptyList(),
) {
    val loops get() = repeat || steps.isEmpty() && trigger == ArtTrigger.Auto && motion in
        listOf(ArtMotion.Float, ArtMotion.Spin, ArtMotion.Walk, ArtMotion.Fly, ArtMotion.Bounce)
}

internal data class ThemeArtProject(val assets: List<ThemeArtAsset>, val layers: List<ThemeArtLayer>) {
    fun asset(id: String): ThemeArtAsset? = assets.firstOrNull { it.id == id }
}

internal class ThemeArtStore private constructor(private val context: Context) {
    private val dir = File(context.filesDir, "theme-art")
    private val prefs = context.getSharedPreferences("theme_art", Context.MODE_PRIVATE)
    private val writing = Mutex()
    private val state = MutableStateFlow(read())
    val project = state.asStateFlow()

    fun picture(asset: ThemeArtAsset): File = File(dir, "${asset.id}.${asset.ext}")

    suspend fun keep(label: String, source: String?, key: String, bitmap: Bitmap, ticks: List<Int> = emptyList()): ThemeArtAsset? =
        withContext(Dispatchers.IO) {
            val id = UUID.nameUUIDFromBytes(key.toByteArray()).toString()
            writing.withLock {
                val current = state.value
                current.asset(id)?.let { return@withLock it }
                val asset = ThemeArtAsset(id, label, source, ticks = ticks)
                val file = picture(asset)
                if (!saveArtworkBitmap(file, bitmap, 100, replace = true)) return@withLock null
                if (write(current.copy(assets = current.assets + asset))) asset else {
                    file.delete()
                    null
                }
            }
        }

    suspend fun keepSound(label: String, source: String?, bytes: ByteArray): ThemeArtAsset? = withContext(Dispatchers.IO) {
        if (bytes.size !in 45..2_000_000 || !bytes.hasTag(0, "RIFF") || !bytes.hasTag(8, "WAVE")) return@withContext null
        val id = UUID.nameUUIDFromBytes(bytes).toString()
        writing.withLock {
            val current = state.value
            current.asset(id)?.let { return@withLock it }
            val asset = ThemeArtAsset(id, label, source, "wav")
            val file = picture(asset)
            if (!artworkResult { dir.mkdirs(); file.writeBytes(bytes); write(current.copy(assets = current.assets + asset)) }
                    .getOrDefault(false)) {
                file.delete()
                return@withLock null
            }
            asset
        }
    }

    suspend fun importImage(uri: Uri, model: Boolean = false, source: String? = null): ThemeArtAsset? = withContext(Dispatchers.IO) {
        artworkResult {
            val resolver = context.contentResolver
            val label = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                ?.substringBeforeLast('.')?.take(100)?.takeIf(String::isNotBlank)
                // Android's own picker names a photo by its number.
                ?.let { name -> if (name.all(Char::isDigit)) context.getString(R.string.page_kind_picture) else name }
                ?: return@artworkResult null
            dir.mkdirs()
            val staging = File.createTempFile("import-", ".part", dir)
            try {
                resolver.openInputStream(uri)?.use { source ->
                    staging.outputStream().use { out ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > if (model) WorkshopModel.MAX_BYTES else MAX_PHOTO_BYTES) return@artworkResult null
                            out.write(buffer, 0, count)
                        }
                    }
                } ?: return@artworkResult null
                val ext = if (model) {
                    if (staging.inputStream().use { it.read() } == 'g'.code && staging.readBytes().hasTag(0, "glTF")) {
                        val mesh = glbMesh(staging.readBytes()) ?: return@artworkResult null
                        staging.writeText(mesh)
                    }
                    if (staging.reader().use(WorkshopModel::read) == null) return@artworkResult null
                    "obj"
                } else {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(staging.path, options)
                    if (options.outWidth < 1 || options.outHeight < 1) return@artworkResult null
                    val format = when (options.outMimeType) {
                        "image/png" -> "png"
                        "image/jpeg" -> "jpg"
                        "image/webp" -> "webp"
                        "image/gif" -> "gif"
                        else -> return@artworkResult null
                    }
                    val fits = maxOf(options.outWidth, options.outHeight) <= MAX_SIDE && staging.length() <= MAX_BYTES
                    if (fits && !(format == "jpg" && turned(staging))) format
                    else if (format != "gif" && redraw(staging)) "webp" else return@artworkResult null
                }
                val id = staging.inputStream().use { input ->
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                    UUID.nameUUIDFromBytes(digest.digest()).toString()
                }
                writing.withLock {
                    val current = state.value
                    current.asset(id)?.let { return@withLock it }
                    val asset = ThemeArtAsset(id, label, source, ext)
                    val target = picture(asset)
                    if (!staging.renameTo(target)) return@withLock null
                    if (write(current.copy(assets = current.assets + asset))) asset else {
                        target.delete()
                        null
                    }
                }
            } finally {
                staging.delete()
            }
        }.getOrNull()
    }

    /** A phone writes its photos as the sensor saw them, with the way up beside: only some of what draws them reads it. */
    private fun turned(photo: File): Boolean =
        ExifInterface(photo.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) > ExifInterface.ORIENTATION_NORMAL

    private fun redraw(photo: File): Boolean {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(photo)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val fit = minOf(1f, MAX_SIDE / maxOf(info.size.width, info.size.height).toFloat())
            decoder.setTargetSize((info.size.width * fit).toInt().coerceAtLeast(1), (info.size.height * fit).toInt().coerceAtLeast(1))
        }
        return try { saveArtworkBitmap(photo, bitmap, 92, replace = true) } finally { bitmap.recycle() }
    }

    suspend fun put(layer: ThemeArtLayer): Boolean = putLayers(listOf(layer))

    suspend fun putLayers(changes: List<ThemeArtLayer>): Boolean = withContext(Dispatchers.IO) {
        writing.withLock {
            val current = state.value
            val next = current.layers.toMutableList()
            for (layer in changes) {
                if (current.asset(layer.asset) == null || (current.asset(layer.asset)?.ext == "wav" && layer.asset != layer.sound)) return@withLock false
                if (layer.sound != null && current.asset(layer.sound)?.ext != "wav") return@withLock false
                if (layer.target != null && current.layers.none { it.id == layer.target && it.id != layer.id }) return@withLock false
                val index = next.indexOfFirst { it.id == layer.id }
                if (index < 0) next.add(layer) else next[index] = layer
            }
            write(current.copy(layers = next))
        }
    }

    suspend fun installWinter(theme: String, cardScreen: ArtScreen, preset: String, snow: String, burst: String, badge: String): Boolean {
        val flake = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val arm = listOf(7 to 1, 7 to 2, 7 to 3, 7 to 4, 7 to 5, 7 to 6, 6 to 3, 8 to 3, 5 to 2, 9 to 2,
            3 to 3, 4 to 4, 5 to 5, 6 to 6, 3 to 5, 5 to 3)
        val star = arm.flatMap { (x, y) -> listOf(x to y, 14 - x to 14 - y, 14 - y to x, y to 14 - x) }
        for ((x, y) in star) {
            for ((rx, ry) in listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) flake.setPixel(rx, ry, 0xFF4FB4E6.toInt())
        }
        for ((x, y) in star) flake.setPixel(x, y, 0xFFE9F9FF.toInt())
        flake.setPixel(7, 7, 0xFF80DFFF.toInt())
        val asset = try { keep(preset, null, "emufii:workshop:winter:snowflake", flake) } finally { flake.recycle() }
        asset ?: return false
        fun id(which: String) = UUID.nameUUIDFromBytes("emufii:workshop:winter:$theme:$which".toByteArray()).toString()
        val extras = listOf(
            ThemeArtLayer(snow, theme, x = 0.5f, y = 0.5f, scale = 0.13f, id = id("snow"), asset = asset.id,
                motion = ArtMotion.Snow, duration = 950, intensity = 24, order = -4),
            ThemeArtLayer(burst, theme, x = 0.48f, y = 0.72f, scale = 0.15f, id = id("burst"), asset = asset.id,
                surface = ArtSurface.Foreground, motion = ArtMotion.Burst, duration = 900, intensity = 16, order = 4),
            ThemeArtLayer(badge, theme, screen = cardScreen, x = 0.94f, y = 0.93f, scale = 0.13f,
                id = id("card-${cardScreen.name}"), asset = asset.id, surface = ArtSurface.Card, motion = ArtMotion.Appear),
        )
        return addLayers(extras)
    }

    suspend fun installPolar(theme: String, cardScreen: ArtScreen): Boolean = withContext(Dispatchers.IO) {
        val assets = PolarArt.entries.associateWith { art ->
            val bitmap = art.bitmap()
            try {
                keep(context.getString(art.label), context.getString(R.string.polar_night), "polar:${art.name}", bitmap)
                    ?: return@withContext false
            } finally {
                bitmap.recycle()
            }
        }
        fun layer(
            art: PolarArt, x: Float, y: Float, size: Float, motion: ArtMotion = ArtMotion.Still,
            surface: ArtSurface = ArtSurface.Background, order: Int = -10, slot: String = art.name,
        ): ThemeArtLayer {
            val asset = assets.getValue(art)
            val screen = if (surface == ArtSurface.Card) cardScreen else ArtScreen.Main
            val id = UUID.nameUUIDFromBytes("polar:$theme:$screen:$slot".toByteArray()).toString()
            return ThemeArtLayer(asset.label, theme, screen, x, y, size, id, asset.id, surface, motion,
                order = order, duration = if (motion == ArtMotion.Float) 2100 else 850, fill = art == PolarArt.Valley)
        }
        addLayers(listOf(
            layer(PolarArt.Valley, 0.5f, 0.5f, 1f, order = -50),
            layer(PolarArt.Moon, 0.82f, 0.23f, 0.17f),
            layer(PolarArt.Cloud, 0.77f, 0.30f, 0.19f, ArtMotion.Float),
            layer(PolarArt.Cabin, 0.15f, 0.62f, 0.21f),
            layer(PolarArt.Pine, 0.067f, 0.61f, 0.27f),
            layer(PolarArt.Pine, 0.90f, 0.60f, 0.30f, slot = "east"),
            layer(PolarArt.Fox, 0.825f, 0.69f, 0.13f, ArtMotion.Float),
            layer(PolarArt.Spark, 0.52f, 0.60f, 0.11f, ArtMotion.Burst, ArtSurface.Foreground, 5),
            layer(PolarArt.Lantern, 0.07f, 0.92f, 0.14f, ArtMotion.Appear, ArtSurface.Card, 5),
        ))
    }

    private suspend fun addLayers(extras: List<ThemeArtLayer>): Boolean = withContext(Dispatchers.IO) {
        writing.withLock {
            val current = state.value
            if (extras.any { current.asset(it.asset) == null }) return@withLock false
            val added = extras.filter { candidate -> current.layers.none { it.id == candidate.id } }
            added.isEmpty() || write(current.copy(layers = current.layers + added))
        }
    }

    suspend fun saveCanvas(theme: String, before: List<ThemeArtLayer>, after: List<ThemeArtLayer>): Boolean =
        withContext(Dispatchers.IO) {
            writing.withLock {
                val current = state.value
                if (current.layers.filter { it.theme == theme } != before) return@withLock false
                if (after.any { it.theme != theme || current.asset(it.asset) == null ||
                        it.sound != null && current.asset(it.sound)?.ext != "wav" }) return@withLock false
                val ids = after.map { it.id }.toSet()
                val kept = after.map {
                    if (it.target != null && it.target !in ids) it.copy(trigger = ArtTrigger.Auto, target = null) else it
                }
                write(current.copy(layers = current.layers.filterNot { it.theme == theme } + kept))
            }
        }

    suspend fun remove(layer: ThemeArtLayer): Boolean = withContext(Dispatchers.IO) {
        writing.withLock {
            val current = state.value
            write(current.copy(layers = current.layers.filterNot { it.id == layer.id }.map {
                if (it.target == layer.id) it.copy(target = null, trigger = ArtTrigger.Auto) else it
            }))
        }
    }

    suspend fun remove(asset: ThemeArtAsset): Boolean = withContext(Dispatchers.IO) {
        writing.withLock {
            val current = state.value
            if (current.layers.any { it.asset == asset.id || it.sound == asset.id }) return@withLock false
            if (!write(current.copy(assets = current.assets.filterNot { it.id == asset.id }))) return@withLock false
            picture(asset).delete()
            true
        }
    }

    private fun write(next: ThemeArtProject): Boolean {
        val assets = JSONArray()
        for (asset in next.assets) assets.put(JSONObject().put("id", asset.id).put("label", asset.label)
            .put("source", asset.source).put("ext", asset.ext).put("ticks", JSONArray(asset.ticks)))
        val layers = JSONArray()
        for (layer in next.layers) layers.put(JSONObject()
            .put("id", layer.id).put("label", layer.label).put("theme", layer.theme).put("asset", layer.asset)
            .put("steps", layer.steps.encodeSteps())
            .put("trigger", layer.trigger.name).put("condition", layer.condition).put("delay", layer.delayMs)
            .put("sound", layer.sound).put("target", layer.target).put("repeat", layer.repeat).put("travel", layer.travel.toDouble())
            .put("screen", layer.screen.name).put("x", layer.x.toDouble()).put("y", layer.y.toDouble())
            .put("scale", layer.scale.toDouble()).put("surface", layer.surface.name).put("motion", layer.motion.name)
            .put("game", layer.game).put("order", layer.order).put("duration", layer.duration).put("intensity", layer.intensity).put("fill", layer.fill))
        if (!prefs.edit().putString("assets", assets.toString()).putString("layers", layers.toString()).commit()) return false
        state.value = next
        return true
    }

    private fun items(key: String): List<JSONObject> {
        val json = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrNull() ?: return emptyList()
        return (0 until json.length()).mapNotNull(json::optJSONObject)
    }

    private fun read(): ThemeArtProject {
        val assets = LinkedHashMap<String, ThemeArtAsset>()
        for (item in items("assets")) {
            val id = item.optString("id")
            val ext = item.optString("ext")
            if (!ID.matches(id) || ext !in IMAGE_FORMATS) continue
            val timing = item.optJSONArray("ticks")
            val ticks = if (timing == null || timing.length() !in 2..64) emptyList()
                else List(timing.length()) { timing.optInt(it).coerceIn(1, 3600) }
            val asset = ThemeArtAsset(id, item.optString("label"), item.optString("source").ifEmpty { null }, ext, ticks)
            if (picture(asset).isFile) assets[id] = asset
        }
        val layers = items("layers").mapNotNull { item ->
            val id = item.optString("id")
            if (!ID.matches(id)) return@mapNotNull null
            val screen = ArtScreen.entries.find { it.name == item.optString("screen") } ?: return@mapNotNull null
            val asset = item.optString("asset").ifEmpty {
                // Older placements own a WebP named after their layer ID.
                val original = ThemeArtAsset(id, item.optString("label"), null)
                if (picture(original).isFile) assets.putIfAbsent(id, original)
                id
            }
            if (asset !in assets) return@mapNotNull null
            ThemeArtLayer(
                id = id, label = item.optString("label"), theme = item.optString("theme"), screen = screen, asset = asset,
                x = item.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                y = item.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
                scale = item.optDouble("scale", 0.3).toFloat().coerceIn(0.05f, 1f),
                surface = ArtSurface.entries.find { it.name == item.optString("surface") } ?: ArtSurface.Background,
                motion = ArtMotion.entries.find { it.name == item.optString("motion") } ?: ArtMotion.Still,
                game = item.optString("game").ifEmpty { null },
                order = item.optInt("order").coerceIn(-50, 50),
                duration = item.optInt("duration", 800).coerceIn(200, 3000),
                trigger = ArtTrigger.entries.find { it.name == item.optString("trigger") } ?: ArtTrigger.Auto,
                condition = item.optInt("condition").coerceIn(0, 60),
                delayMs = item.optInt("delay").coerceIn(0, 10000),
                sound = item.optString("sound").takeIf { assets[it]?.ext == "wav" },
                target = item.optString("target").takeIf { ID.matches(it) },
                repeat = item.optBoolean("repeat"),
                steps = decodeSteps(item.optString("steps")),
                travel = item.optDouble("travel", 0.3).toFloat().coerceIn(0f, 1f),
                fill = item.optBoolean("fill"),
                intensity = item.optInt("intensity", 12).coerceIn(2, 32),
            ).takeIf { it.x.isFinite() && it.y.isFinite() && it.scale.isFinite() }
        }
        return ThemeArtProject(assets.values.toList(), layers)
    }

    companion object {
        private val ID = Regex("[0-9a-f-]{36}")
        private val IMAGE_FORMATS = setOf("png", "jpg", "webp", "gif", "obj", "wav")
        private const val MAX_SIDE = 2048
        private const val MAX_BYTES = 16 * 1024 * 1024
        private const val MAX_PHOTO_BYTES = 64 * 1024 * 1024
        @Volatile private var instance: ThemeArtStore? = null

        fun backdrop(mix: Map<ThemePart, String>): String =
            mix[ThemePart.BACKDROP] ?: mix[ThemePart.SURFACES] ?: ThemeStore.DEFAULT_ID

        fun get(context: Context): ThemeArtStore = instance ?: synchronized(this) {
            instance ?: ThemeArtStore(context.applicationContext).also { instance = it }
        }
    }
}
