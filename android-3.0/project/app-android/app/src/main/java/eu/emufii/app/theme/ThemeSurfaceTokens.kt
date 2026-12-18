package eu.emufii.app.theme

import eu.emufii.app.ui.theme.SurfaceFit
import eu.emufii.app.ui.theme.SurfaceImage
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.SurfaceSpec
import org.json.JSONObject

/** Reads the `surfaces` object of a tokens.json: paths stay relative to the theme's folder. */
internal object ThemeSurfaceTokens {
    /** The file names [ThemeArchive] lets into `images/`: a name it refused is a file that is not there. */
    private val IMAGE = Regex("images/[A-Za-z0-9_-][A-Za-z0-9_.-]{0,63}\\.(png|webp|jpg|jpeg)")
    private val FITS = SurfaceFit.entries.associateBy { it.key }
    private val MODES = listOf("day", "night")

    fun parse(root: JSONObject, warnings: MutableList<String>): SurfaceSpec? {
        if (!root.has("surfaces")) return null
        val obj = root.optJSONObject("surfaces")
        if (obj == null) { warnings += "\"surfaces\": not an object"; return null }
        for (k in obj.keys()) if (k !in MODES) warnings += "surfaces: unknown mode \"$k\""
        val spec = SurfaceSpec(day = mode(obj, "day", warnings), night = mode(obj, "night", warnings))
        return spec.takeUnless { it.isEmpty }
    }

    private fun mode(surfaces: JSONObject, mode: String, warnings: MutableList<String>): Map<String, SurfaceImage> {
        if (!surfaces.has(mode)) return emptyMap()
        val obj = surfaces.optJSONObject(mode)
        if (obj == null) { warnings += "surfaces.$mode: not an object"; return emptyMap() }
        val out = LinkedHashMap<String, SurfaceImage>()
        for (name in obj.keys()) {
            if (name !in SurfaceNames.ALL) { warnings += "unknown surface \"$name\""; continue }
            val where = "surfaces.$mode.$name"
            val s = obj.optJSONObject(name)
            if (s == null) { warnings += "$where: not an object"; continue }
            val path = s.optString("image").takeIf { it.isNotEmpty() && it != "null" }
            if (path == null) { warnings += "$where: no \"image\""; continue }
            if (!IMAGE.matches(path)) { warnings += "$where: \"image\": \"$path\" must be a file in images/"; continue }
            out[name] = SurfaceImage(path, fit(s, where, warnings), opacity(s, where, warnings), tint(s, where, warnings))
        }
        return out
    }

    private fun fit(s: JSONObject, where: String, warnings: MutableList<String>): SurfaceFit {
        if (!s.has("fit")) return SurfaceFit.COVER
        val key = s.optString("fit")
        return FITS[key] ?: SurfaceFit.COVER.also { warnings += "$where: unknown fit \"$key\", cover is used" }
    }

    private fun opacity(s: JSONObject, where: String, warnings: MutableList<String>): Float {
        if (!s.has("opacity")) return 1f
        val v = s.optDouble("opacity", Double.NaN)
        if (v.isNaN()) { warnings += "$where: \"opacity\": not a number"; return 1f }
        val f = v.toFloat()
        if (f < 0f || f > 1f) warnings += "$where: \"opacity\": $f clamped to 0.0..1.0"
        return f.coerceIn(0f, 1f)
    }

    private fun tint(s: JSONObject, where: String, warnings: MutableList<String>) =
        s.optString("tint").takeIf { it.isNotEmpty() && it != "null" }?.let { text ->
            ThemeTokens.parseColor(text).also { if (it == null) warnings += "$where: \"tint\": not a colour" }
        }
}
