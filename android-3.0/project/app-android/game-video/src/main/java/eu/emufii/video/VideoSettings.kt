package eu.emufii.video

import android.content.Context
import android.os.Build

enum class VideoScaling { Original, Pixel, Adaptive }
enum class VideoFilter { None, Scanlines, Lcd, Crt }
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

    fun hasOverride(console: String): Boolean = prefs.contains("$console.scaling")

    fun read(console: String? = null): VideoSettings {
        val prefix = if (console != null && hasOverride(console)) "$console." else ""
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

    fun save(settings: VideoSettings, console: String? = null) {
        val prefix = if (console == null) "" else "$console."
        prefs.edit()
            .putString("${prefix}scaling", settings.scaling.name)
            .putString("${prefix}filter", settings.filter.name)
            .putInt("${prefix}strength", settings.filterStrength.coerceIn(0, 100))
            .putString("${prefix}border", settings.border.name)
            .apply()
    }

    fun useGlobal(console: String) {
        prefs.edit().remove("$console.scaling").remove("$console.filter")
            .remove("$console.strength").remove("$console.border").apply()
    }
}
