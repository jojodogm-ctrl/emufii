package eu.emufii.app.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import eu.emufii.app.ui.theme.BackdropSpec
import eu.emufii.app.ui.theme.CursorSpec
import eu.emufii.app.ui.theme.Glow
import eu.emufii.app.ui.theme.GlowSource
import eu.emufii.app.ui.theme.PlateMaterial
import eu.emufii.app.ui.theme.ShelfFills
import eu.emufii.app.ui.theme.ThemeSpec
import org.json.JSONArray
import org.json.JSONObject

/** The pieces a player can take from different themes. [key] is written in the mix and in the docs. */
enum class ThemePart(val key: String) {
    COLORS("colors"),
    BACKDROP("backdrop"),
    SOUNDS("sounds"),
    FONTS("fonts"),
    MATERIAL("material"),
    SURFACES("surfaces"),
    LAYOUT("layout"),
}

/** Everything a tokens.json sets, checked and bounded. File paths stay relative to the theme's folder. */
class ThemeData(
    val palette: Map<String, Color>,
    val colors: Map<String, Color>,
    val backdrop: BackdropSpec?,
    val material: PlateMaterial?,
    val shelf: ShelfFills?,
    val cursor: CursorSpec?,
    val bodyFont: String?,
    val titleFont: String?,
    val sounds: Map<String, String>,
    val warnings: List<String>,
    val surfaces: eu.emufii.app.ui.theme.SurfaceSpec? = null,
    val layout: eu.emufii.app.ui.theme.LayoutSpec? = null,
) {
    val parts: Set<ThemePart> get() = buildSet {
        if (palette.isNotEmpty() || colors.isNotEmpty()) add(ThemePart.COLORS)
        if (backdrop != null) add(ThemePart.BACKDROP)
        if (sounds.isNotEmpty()) add(ThemePart.SOUNDS)
        if (bodyFont != null || titleFont != null) add(ThemePart.FONTS)
        if (material != null || shelf != null || cursor != null) add(ThemePart.MATERIAL)
        if (surfaces != null) add(ThemePart.SURFACES)
        if (layout != null) add(ThemePart.LAYOUT)
    }
}

class ThemeFormatException(message: String) : Exception(message)

object ThemeTokens {
    const val SCHEMA_VERSION = 1

    val SOUND_SLOTS = listOf(
        "hover", "click", "confirm", "pop", "notify", "toggle", "tick",
        "card_touch", "card_seat", "disc_draw", "notch_open", "notch_close",
    )

    private class Tok(val name: String, val get: (ThemeSpec) -> Color, val set: (ThemeSpec, Color) -> ThemeSpec)

    private val PALETTE = listOf(
        Tok("shell.light", { it.shell.light }) { s, c -> s.copy(shell = s.shell.copy(light = c)) },
        Tok("shell.light-low", { it.shell.lightLow }) { s, c -> s.copy(shell = s.shell.copy(lightLow = c)) },
        Tok("shell.dark", { it.shell.dark }) { s, c -> s.copy(shell = s.shell.copy(dark = c)) },
        Tok("shell.dark-low", { it.shell.darkLow }) { s, c -> s.copy(shell = s.shell.copy(darkLow = c)) },
        Tok("shell.oled", { it.shell.oled }) { s, c -> s.copy(shell = s.shell.copy(oled = c)) },
        Tok("plate.light", { it.plate.light }) { s, c -> s.copy(plate = s.plate.copy(light = c)) },
        Tok("plate.light-low", { it.plate.lightLow }) { s, c -> s.copy(plate = s.plate.copy(lightLow = c)) },
        Tok("plate.dark", { it.plate.dark }) { s, c -> s.copy(plate = s.plate.copy(dark = c)) },
        Tok("plate.dark-low", { it.plate.darkLow }) { s, c -> s.copy(plate = s.plate.copy(darkLow = c)) },
        Tok("plate.oled", { it.plate.oled }) { s, c -> s.copy(plate = s.plate.copy(oled = c)) },
        Tok("plate.oled-low", { it.plate.oledLow }) { s, c -> s.copy(plate = s.plate.copy(oledLow = c)) },
        Tok("edge.light", { it.edge.light }) { s, c -> s.copy(edge = s.edge.copy(light = c)) },
        Tok("edge.dark", { it.edge.dark }) { s, c -> s.copy(edge = s.edge.copy(dark = c)) },
        Tok("edge.oled", { it.edge.oled }) { s, c -> s.copy(edge = s.edge.copy(oled = c)) },
        Tok("ink.text", { it.ink.text }) { s, c -> s.copy(ink = s.ink.copy(text = c)) },
        Tok("ink.text-muted", { it.ink.textMuted }) { s, c -> s.copy(ink = s.ink.copy(textMuted = c)) },
        Tok("ink.dark-text", { it.ink.darkText }) { s, c -> s.copy(ink = s.ink.copy(darkText = c)) },
        Tok("ink.dark-text-muted", { it.ink.darkTextMuted }) { s, c -> s.copy(ink = s.ink.copy(darkTextMuted = c)) },
        Tok("play.bright", { it.teal.bright }) { s, c -> s.copy(teal = s.teal.copy(bright = c)) },
        Tok("play.deep", { it.teal.deep }) { s, c -> s.copy(teal = s.teal.copy(deep = c)) },
        Tok("play.ink", { it.teal.ink }) { s, c -> s.copy(teal = s.teal.copy(ink = c)) },
        Tok("play.dark-bright", { it.teal.darkBright }) { s, c -> s.copy(teal = s.teal.copy(darkBright = c)) },
        Tok("play.on-bright", { it.teal.onBright }) { s, c -> s.copy(teal = s.teal.copy(onBright = c)) },
        Tok("social.bright", { it.coral.bright }) { s, c -> s.copy(coral = s.coral.copy(bright = c)) },
        Tok("social.deep", { it.coral.deep }) { s, c -> s.copy(coral = s.coral.copy(deep = c)) },
        Tok("social.ink", { it.coral.ink }) { s, c -> s.copy(coral = s.coral.copy(ink = c)) },
        Tok("social.dark-bright", { it.coral.darkBright }) { s, c -> s.copy(coral = s.coral.copy(darkBright = c)) },
        Tok("social.on-bright", { it.coral.onBright }) { s, c -> s.copy(coral = s.coral.copy(onBright = c)) },
        Tok("depth.light", { it.violet }) { s, c -> s.copy(violet = c) },
        Tok("depth.dark", { it.violetDark }) { s, c -> s.copy(violetDark = c) },
        Tok("sky.night-top", { it.skyNightTop }) { s, c -> s.copy(skyNightTop = c) },
        Tok("semantic.good-light", { it.semantic.goodLight }) { s, c -> s.copy(semantic = s.semantic.copy(goodLight = c)) },
        Tok("semantic.good-dark", { it.semantic.goodDark }) { s, c -> s.copy(semantic = s.semantic.copy(goodDark = c)) },
        Tok("semantic.warn-light", { it.semantic.warnLight }) { s, c -> s.copy(semantic = s.semantic.copy(warnLight = c)) },
        Tok("semantic.warn-dark", { it.semantic.warnDark }) { s, c -> s.copy(semantic = s.semantic.copy(warnDark = c)) },
        Tok("semantic.error-light", { it.semantic.errorLight }) { s, c -> s.copy(semantic = s.semantic.copy(errorLight = c)) },
        Tok("semantic.error-dark", { it.semantic.errorDark }) { s, c -> s.copy(semantic = s.semantic.copy(errorDark = c)) },
        Tok("semantic.info-light", { it.semantic.infoLight }) { s, c -> s.copy(semantic = s.semantic.copy(infoLight = c)) },
        Tok("semantic.info-dark", { it.semantic.infoDark }) { s, c -> s.copy(semantic = s.semantic.copy(infoDark = c)) },
        Tok("night.floor", { it.night.floor }) { s, c -> s.copy(night = s.night.copy(floor = c)) },
        Tok("night.floor-low", { it.night.floorLow }) { s, c -> s.copy(night = s.night.copy(floorLow = c)) },
        Tok("night.plate", { it.night.plate }) { s, c -> s.copy(night = s.night.copy(plate = c)) },
        Tok("night.plate-low", { it.night.plateLow }) { s, c -> s.copy(night = s.night.copy(plateLow = c)) },
        Tok("night.hairline", { it.night.hairline }) { s, c -> s.copy(night = s.night.copy(hairline = c)) },
        Tok("night.ink", { it.night.ink }) { s, c -> s.copy(night = s.night.copy(ink = c)) },
        Tok("night.ink-secondary", { it.night.inkSecondary }) { s, c -> s.copy(night = s.night.copy(inkSecondary = c)) },
        Tok("night.ink-tertiary", { it.night.inkTertiary }) { s, c -> s.copy(night = s.night.copy(inkTertiary = c)) },
        Tok("night.label", { it.night.label }) { s, c -> s.copy(night = s.night.copy(label = c)) },
        Tok("night.panel", { it.night.panel }) { s, c -> s.copy(night = s.night.copy(panel = c)) },
        Tok("day.floor", { it.day.floor }) { s, c -> s.copy(day = s.day.copy(floor = c)) },
        Tok("day.floor-low", { it.day.floorLow }) { s, c -> s.copy(day = s.day.copy(floorLow = c)) },
        Tok("day.plate", { it.day.plate }) { s, c -> s.copy(day = s.day.copy(plate = c)) },
        Tok("day.hairline", { it.day.hairline }) { s, c -> s.copy(day = s.day.copy(hairline = c)) },
        Tok("day.ink", { it.day.ink }) { s, c -> s.copy(day = s.day.copy(ink = c)) },
        Tok("day.ink-secondary", { it.day.inkSecondary }) { s, c -> s.copy(day = s.day.copy(inkSecondary = c)) },
        Tok("day.ink-tertiary", { it.day.inkTertiary }) { s, c -> s.copy(day = s.day.copy(inkTertiary = c)) },
        Tok("day.rail", { it.day.rail }) { s, c -> s.copy(day = s.day.copy(rail = c)) },
        Tok("oled.plate", { it.oled.plate }) { s, c -> s.copy(oled = s.oled.copy(plate = c)) },
        Tok("oled.plate-low", { it.oled.plateLow }) { s, c -> s.copy(oled = s.oled.copy(plateLow = c)) },
        Tok("oled.hairline", { it.oled.hairline }) { s, c -> s.copy(oled = s.oled.copy(hairline = c)) },
    )

    val paletteNames: List<String> = PALETTE.map { it.name }

    fun palette(spec: ThemeSpec): Map<String, Color> = PALETTE.associate { it.name to it.get(spec) }

    private val GLOW_SOURCES = mapOf(
        "cover-a" to GlowSource.CoverA, "cover-b" to GlowSource.CoverB,
        "play" to GlowSource.Play, "social" to GlowSource.Social, "depth" to GlowSource.Depth,
    )
    private const val MAX_GLOWS = 6

    /** `#RRGGBB` or `#AARRGGBB`, Android's order. */
    fun parseColor(text: String): Color? {
        val hex = text.trim().removePrefix("#")
        if (!hex.matches(Regex("[0-9A-Fa-f]{6}|[0-9A-Fa-f]{8}"))) return null
        val v = hex.toLong(16)
        return Color(if (hex.length == 6) 0xFF000000L or v else v)
    }

    fun formatColor(c: Color): String {
        val argb = c.toArgb().toLong() and 0xFFFFFFFFL
        return if (argb ushr 24 == 0xFFL) "#%06X".format(argb and 0xFFFFFFL) else "#%08X".format(argb)
    }

    /**
     * Reads a tokens.json. A value out of its bounds is clamped, an unknown name skipped, each with a warning; only a
     * file that is not a JSON object fails. [knownSlots] are the colour slots this build draws.
     */
    fun parse(text: String, knownSlots: Set<String>): ThemeData {
        val root = runCatching { JSONObject(text) }.getOrElse { throw ThemeFormatException("tokens.json is not a JSON object") }
        val warnings = mutableListOf<String>()

        fun colorsOf(obj: JSONObject?, known: (String) -> Boolean, what: String): Map<String, Color> {
            obj ?: return emptyMap()
            val out = LinkedHashMap<String, Color>()
            for (k in obj.keys()) {
                if (!known(k)) { warnings += "unknown $what \"$k\""; continue }
                val c = parseColor(obj.optString(k))
                if (c == null) warnings += "$what \"$k\": not a colour" else out[k] = c
            }
            return out
        }

        val names = paletteNames.toSet()
        val palette = colorsOf(root.optJSONObject("palette"), { it in names }, "palette token")
        val colors = colorsOf(root.optJSONObject("colors"), { it in knownSlots }, "colour slot")

        fun num(obj: JSONObject, key: String, default: Float, min: Float, max: Float): Float {
            if (!obj.has(key)) return default
            val v = obj.optDouble(key, Double.NaN)
            if (v.isNaN()) { warnings += "\"$key\": not a number"; return default }
            val f = v.toFloat()
            if (f < min || f > max) warnings += "\"$key\": $f clamped to $min..$max"
            return f.coerceIn(min, max)
        }

        val backdrop = root.optJSONObject("backdrop")?.let { b ->
            fun glows(key: String, default: List<Glow>): List<Glow> {
                val arr = b.optJSONArray(key) ?: return default
                if (arr.length() > MAX_GLOWS) warnings += "backdrop.$key: only the first $MAX_GLOWS glows are drawn"
                return (0 until minOf(arr.length(), MAX_GLOWS)).mapNotNull { i ->
                    val g = arr.optJSONObject(i) ?: return@mapNotNull null
                    val source = GLOW_SOURCES[g.optString("source")]
                    if (source == null) { warnings += "backdrop.$key[$i]: unknown source"; return@mapNotNull null }
                    Glow(
                        x = num(g, "x", 0.5f, -0.5f, 1.5f), y = num(g, "y", 0.5f, -0.5f, 1.5f),
                        rx = num(g, "rx", 0.4f, 0.05f, 1.5f), ry = num(g, "ry", 0.4f, 0.05f, 1.5f),
                        source = source,
                        alpha = num(g, "alpha", 0.15f, 0f, 0.6f),
                    )
                }
            }
            val d = BackdropSpec()
            BackdropSpec(day = glows("day", d.day), night = glows("night", d.night))
        }

        val base = ThemeSpec.Default
        val m = root.optJSONObject("material")
        val material = m?.let {
            val d = base.material
            PlateMaterial(
                shadowInk = it.optString("shadow-ink").takeIf { s -> s.isNotEmpty() }?.let(::parseColor)?.copy(alpha = 1f) ?: d.shadowInk,
                reach = num(it, "reach", d.reach, 0f, 6f),
                spotLight = num(it, "spot-light", d.spotLight, 0f, 1f),
                spotDark = num(it, "spot-dark", d.spotDark, 0f, 1f),
                spotTintLight = num(it, "spot-tint-light", d.spotTintLight, 0f, 1f),
                spotTintDark = num(it, "spot-tint-dark", d.spotTintDark, 0f, 1f),
                ambientLight = num(it, "ambient-light", d.ambientLight, 0f, 1f),
                ambientDark = num(it, "ambient-dark", d.ambientDark, 0f, 1f),
                ambientTintLight = num(it, "ambient-tint-light", d.ambientTintLight, 0f, 1f),
                ambientTintDark = num(it, "ambient-tint-dark", d.ambientTintDark, 0f, 1f),
            )
        }
        val shelf = m?.takeIf { it.has("shelf-light") || it.has("shelf-dark") || it.has("shelf-oled") }?.let {
            val d = base.shelf
            ShelfFills(
                light = num(it, "shelf-light", d.light, 0f, 0.5f),
                dark = num(it, "shelf-dark", d.dark, 0f, 0.5f),
                oled = num(it, "shelf-oled", d.oled, 0f, 0.5f),
            )
        }

        val cursor = root.optJSONObject("cursor")?.let { c ->
            val d = CursorSpec()
            // Opaque whatever the file says: a see-through ring is a lost cursor.
            fun solid(key: String) = c.optString(key).takeIf { it.isNotEmpty() && it != "null" }?.let { parseColor(it)?.copy(alpha = 1f) }
            CursorSpec(
                startLight = solid("start-light"), startDark = solid("start-dark"), end = solid("end"),
                band = num(c, "band", d.band, 0.06f, 0.3f),
                haloFar = num(c, "halo-far", d.haloFar, 0f, 1f),
                haloNear = num(c, "halo-near", d.haloNear, 0f, 1f),
                haloCore = num(c, "halo-core", d.haloCore, 0.2f, 1f),
                edgeTop = num(c, "edge-top", d.edgeTop, 0f, 1f),
                edgeBottom = num(c, "edge-bottom", d.edgeBottom, 0f, 1f),
                edgeInner = num(c, "edge-inner", d.edgeInner, 0f, 1f),
                breathMs = num(c, "breath-ms", d.breathMs.toFloat(), 600f, 4000f).toDouble(),
            )
        }

        val fonts = root.optJSONObject("fonts")
        fun path(obj: JSONObject?, key: String, folder: String, ext: Regex): String? {
            val p = obj?.optString(key)?.takeIf { it.isNotEmpty() && it != "null" } ?: return null
            if (!p.startsWith("$folder/") || p.contains("..") || !ext.matches(p.substringAfterLast('.').lowercase())) {
                warnings += "\"$key\": \"$p\" must be a file in $folder/"
                return null
            }
            return p
        }
        val fontExt = Regex("ttf|otf")
        val bodyFont = path(fonts, "body", "fonts", fontExt)
        val titleFont = path(fonts, "titles", "fonts", fontExt)

        val soundObj = root.optJSONObject("sounds")
        val sounds = LinkedHashMap<String, String>()
        soundObj?.keys()?.forEach { k ->
            if (k !in SOUND_SLOTS) { warnings += "unknown sound slot \"$k\""; return@forEach }
            path(soundObj, k, "sounds", Regex("ogg|wav|mp3"))?.let { sounds[k] = it }
        }

        val surfaces = ThemeSurfaceTokens.parse(root, warnings)
        val layout = ThemeLayoutTokens.parse(root, warnings)
        val data = ThemeData(palette, colors, backdrop, material, shelf, cursor, bodyFont, titleFont, sounds, warnings, surfaces, layout)
        return if (palette.isEmpty() || readable(withColors(base, data))) data
        else ThemeData(emptyMap(), emptyMap(), backdrop, material, shelf, cursor, bodyFont, titleFont, sounds,
            warnings + "colours: text would be unreadable on the plates, Emufii's colours are kept", surfaces, layout)
    }

    fun withColors(base: ThemeSpec, data: ThemeData): ThemeSpec {
        var s = base
        for (t in PALETTE) data.palette[t.name]?.let { s = t.set(s, it) }
        return s.copy(colors = data.colors)
    }

    fun withBackdrop(base: ThemeSpec, data: ThemeData) = data.backdrop?.let { base.copy(backdrop = it) } ?: base

    fun withMaterial(base: ThemeSpec, data: ThemeData) = base.copy(
        material = data.material ?: base.material,
        shelf = data.shelf ?: base.shelf,
        cursor = data.cursor ?: base.cursor,
    )

    /** WCAG 2 contrast ratio of [fg] drawn over an opaque [bg]. */
    fun contrast(fg: Color, bg: Color): Float {
        val solid = bg.copy(alpha = 1f)
        val f = fg.compositeOver(solid).luminance()
        val b = solid.luminance()
        return (maxOf(f, b) + 0.05f) / (minOf(f, b) + 0.05f)
    }

    /** Body text on every plate it is set on, and the primary action's label on its fill. */
    fun readable(s: ThemeSpec): Boolean {
        val nightPlate = s.night.plate.compositeOver(s.night.floor)
        val dayPlate = s.day.plate.compositeOver(s.day.floor)
        return contrast(s.night.ink, nightPlate) >= 4.5f &&
            contrast(s.day.ink, dayPlate) >= 4.5f &&
            contrast(s.ink.text, s.plate.light) >= 4.5f &&
            contrast(s.ink.darkText, s.plate.dark) >= 4.5f &&
            contrast(s.teal.onBright, s.teal.bright) >= 3f
    }

    // Float.toString keeps the digits a creator wrote: 0.78f as a double would be written 0.7799999713897705.
    private fun d(f: Float): Double = f.toString().toDouble()

    /** A complete tokens.json for [spec]: every palette token, every slot at its drawn default, the material, the light. */
    fun template(spec: ThemeSpec, slots: List<Pair<String, Long>>, sounds: Map<String, String>): JSONObject {
        val palette = JSONObject()
        for ((k, v) in palette(spec)) palette.put(k, formatColor(v))
        val colors = JSONObject()
        for ((k, v) in slots) colors.put(k, formatColor(Color(v)))
        fun glows(list: List<Glow>) = JSONArray().apply {
            for (g in list) put(JSONObject()
                .put("x", d(g.x)).put("y", d(g.y)).put("rx", d(g.rx)).put("ry", d(g.ry))
                .put("source", GLOW_SOURCES.entries.first { it.value == g.source }.key)
                .put("alpha", d(g.alpha)))
        }
        val m = spec.material
        val c = spec.cursor
        return JSONObject()
            .put("palette", palette)
            .put("colors", colors)
            .put("backdrop", JSONObject().put("day", glows(spec.backdrop.day)).put("night", glows(spec.backdrop.night)))
            .put("material", JSONObject()
                .put("shadow-ink", formatColor(m.shadowInk)).put("reach", d(m.reach))
                .put("spot-light", d(m.spotLight)).put("spot-dark", d(m.spotDark))
                .put("spot-tint-light", d(m.spotTintLight)).put("spot-tint-dark", d(m.spotTintDark))
                .put("ambient-light", d(m.ambientLight)).put("ambient-dark", d(m.ambientDark))
                .put("ambient-tint-light", d(m.ambientTintLight)).put("ambient-tint-dark", d(m.ambientTintDark))
                .put("shelf-light", d(spec.shelf.light)).put("shelf-dark", d(spec.shelf.dark))
                .put("shelf-oled", d(spec.shelf.oled)))
            .put("cursor", JSONObject()
                .put("start-light", c.startLight?.let(::formatColor) ?: JSONObject.NULL)
                .put("start-dark", c.startDark?.let(::formatColor) ?: JSONObject.NULL)
                .put("end", c.end?.let(::formatColor) ?: JSONObject.NULL)
                .put("band", d(c.band)).put("halo-far", d(c.haloFar)).put("halo-near", d(c.haloNear))
                .put("halo-core", d(c.haloCore)).put("edge-top", d(c.edgeTop))
                .put("edge-bottom", d(c.edgeBottom)).put("edge-inner", d(c.edgeInner))
                .put("breath-ms", c.breathMs.toInt()))
            .put("fonts", JSONObject().put("body", JSONObject.NULL).put("titles", JSONObject.NULL))
            .put("sounds", JSONObject().apply { for ((k, v) in sounds) put(k, v) })
    }
}
