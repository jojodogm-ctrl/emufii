package eu.emufii.app.theme

import android.content.Context
import android.graphics.Bitmap
import eu.emufii.app.artwork.saveArtworkBitmap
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

internal data class ThemeArtLayer(
    val label: String,
    val theme: String,
    val screen: ArtScreen = ArtScreen.Main,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 0.3f,
    val id: String = UUID.randomUUID().toString(),
)

internal class ThemeArtStore private constructor(context: Context) {
    private val dir = File(context.filesDir, "theme-art")
    private val prefs = context.getSharedPreferences("theme_art", Context.MODE_PRIVATE)
    private val writing = Mutex()
    private val state = MutableStateFlow(read())
    val layers = state.asStateFlow()

    fun picture(layer: ThemeArtLayer): File = File(dir, "${layer.id}.webp")

    suspend fun put(layer: ThemeArtLayer, image: Bitmap?): Boolean = withContext(Dispatchers.IO) {
        writing.withLock {
            val current = state.value
            val index = current.indexOfFirst { it.id == layer.id }
            val file = picture(layer)
            if (index < 0 && (image == null || !saveArtworkBitmap(file, image, 100))) return@withLock false
            val next = current.toMutableList()
            if (index < 0) next.add(layer) else next[index] = layer
            if (write(next)) true else {
                if (index < 0) file.delete()
                false
            }
        }
    }

    suspend fun remove(layer: ThemeArtLayer): Boolean = withContext(Dispatchers.IO) {
        writing.withLock {
            if (!write(state.value.filterNot { it.id == layer.id })) return@withLock false
            picture(layer).delete()
            true
        }
    }

    private fun write(next: List<ThemeArtLayer>): Boolean {
        val json = JSONArray()
        for (layer in next) json.put(JSONObject()
            .put("id", layer.id).put("label", layer.label).put("theme", layer.theme)
            .put("screen", layer.screen.name).put("x", layer.x.toDouble()).put("y", layer.y.toDouble())
            .put("scale", layer.scale.toDouble()))
        if (!prefs.edit().putString("layers", json.toString()).commit()) return false
        state.value = next
        return true
    }

    private fun read(): List<ThemeArtLayer> {
        val items = runCatching { JSONArray(prefs.getString("layers", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id")
            val screen = ArtScreen.entries.find { it.name == item.optString("screen") } ?: return@mapNotNull null
            if (!ID.matches(id)) return@mapNotNull null
            ThemeArtLayer(
                id = id, label = item.optString("label"), theme = item.optString("theme"), screen = screen,
                x = item.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                y = item.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
                scale = item.optDouble("scale", 0.3).toFloat().coerceIn(0.05f, 1f),
            ).takeIf { it.x.isFinite() && it.y.isFinite() && it.scale.isFinite() && picture(it).isFile }
        }
    }

    companion object {
        private val ID = Regex("[0-9a-f-]{36}")
        @Volatile private var instance: ThemeArtStore? = null

        fun backdrop(mix: Map<ThemePart, String>): String =
            mix[ThemePart.BACKDROP] ?: mix[ThemePart.SURFACES] ?: ThemeStore.DEFAULT_ID

        fun get(context: Context): ThemeArtStore = instance ?: synchronized(this) {
            instance ?: ThemeArtStore(context.applicationContext).also { instance = it }
        }
    }
}
