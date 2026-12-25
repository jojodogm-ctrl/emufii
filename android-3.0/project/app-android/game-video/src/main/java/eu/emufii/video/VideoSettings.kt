package eu.emufii.video

import android.content.Context
import android.os.Build

const val EXTRA_VIDEO_GAME = "eu.emufii.video.game"

enum class VideoScaling { Original, Pixel, Adaptive }
enum class VideoFilter { None, Scanlines, Lcd, Crt }
enum class FrameGeneration { Off, X2 }
enum class VideoBorder(val matte: Int?, val frame: Int? = null) {
    Original(null),
    Black(0xff000000.toInt()),
    Graphite(0xff141820.toInt(), 0xff53616f.toInt()),
    Cabinet(0xff1c1513.toInt(), 0xff94765c.toInt()),
}

data class VideoSettings(
    val scaling: VideoScaling = VideoScaling.Original,
    val filter: VideoFilter = VideoFilter.None,
    val filterStrength: Int = 50,
    val border: VideoBorder = VideoBorder.Original,
) {
    val hasEffects: Boolean
        get() = supportsEffects && (scaling != VideoScaling.Original ||
            filter != VideoFilter.None && filterStrength > 0)

    companion object {
        val supportsEffects: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }
}

class VideoPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("game-video", Context.MODE_PRIVATE)

    private fun prefix(console: String?, game: String?): String = when {
        console == null -> ""
        game == null -> "$console."
        else -> "game.$console.$game."
    }

    fun hasOverride(console: String, game: String? = null): Boolean =
        prefs.contains(prefix(console, game) + "scaling")

    fun read(console: String? = null, game: String? = null): VideoSettings {
        val prefix = when {
            console == null -> ""
            game != null && hasOverride(console, game) -> prefix(console, game)
            hasOverride(console) -> prefix(console, null)
            else -> ""
        }
        return VideoSettings(
            scaling = VideoScaling.entries.firstOrNull { it.name == prefs.getString("${prefix}scaling", null) }
                ?: VideoScaling.Original,
            filter = VideoFilter.entries.firstOrNull { it.name == prefs.getString("${prefix}filter", null) }
                ?: VideoFilter.None,
            filterStrength = prefs.getInt("${prefix}strength", 50).coerceIn(0, 100),
            border = VideoBorder.entries.firstOrNull { it.name == prefs.getString("${prefix}border", null) }
                ?: VideoBorder.Original,
        )
    }

    fun save(settings: VideoSettings, console: String? = null, game: String? = null) {
        val prefix = prefix(console, game)
        prefs.edit()
            .putString("${prefix}scaling", settings.scaling.name)
            .putString("${prefix}filter", settings.filter.name)
            .putInt("${prefix}strength", settings.filterStrength.coerceIn(0, 100))
            .putString("${prefix}border", settings.border.name)
            .apply()
    }

    fun inherit(console: String, game: String? = null) {
        val prefix = prefix(console, game)
        prefs.edit().remove(prefix + "scaling").remove(prefix + "filter")
            .remove(prefix + "strength").remove(prefix + "border").apply()
    }

    fun adoptGame(console: String, from: String, to: String) {
        if (hasOverride(console, from) && !hasOverride(console, to)) save(read(console, from), console, to)
        if (frameGenerationOverride(console, to) == null) {
            frameGenerationOverride(console, from)?.let { saveFrameGeneration(it, console, to) }
        }
    }

    fun frameGenerationOverride(console: String? = null, game: String? = null): FrameGeneration? {
        val value = prefs.getString(prefix(console, game) + "frames", null)
        return FrameGeneration.entries.firstOrNull { it.name == value }
    }

    fun frameGeneration(console: String? = null, game: String? = null): FrameGeneration =
        (if (game != null) frameGenerationOverride(console, game) else null)
            ?: (if (console != null) frameGenerationOverride(console) else null)
            ?: frameGenerationOverride()
            ?: FrameGeneration.Off

    fun saveFrameGeneration(value: FrameGeneration?, console: String? = null, game: String? = null) {
        val key = prefix(console, game) + "frames"
        val edit = prefs.edit()
        if (value == null) edit.remove(key) else edit.putString(key, value.name)
        edit.apply()
    }
}
