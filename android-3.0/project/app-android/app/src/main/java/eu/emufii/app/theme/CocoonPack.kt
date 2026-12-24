package eu.emufii.app.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.ThemeSpec
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * A Cocoon theme pack read as an Emufii theme: its colours, its two wallpapers, its preview and the sounds that have a
 * slot here. Nothing is unpacked by name: the few files wanted are read in memory under [ThemeArchive]'s caps and
 * written back under names chosen here. What Emufii has no place for is named in [Converted.left].
 */
object CocoonPack {
    const val MAX_PACK_BYTES = 256L * 1024 * 1024
    private const val MAX_TEXT_BYTES = 1024L * 1024
    private const val MAX_README_CHARS = 16_000

    // A little over the 4.5 and 3 ThemeTokens.readable asks for: the colours are rounded to eight bits when written.
    private const val READ = 4.6f
    private const val CLEAR = 3.1f
    private const val STEPS = 32

    enum class Left { MUSIC, FOLDER_ICONS, WALLPAPER, SOUNDS }

    class Converted(val manifest: ThemeManifest, val files: Map<String, ByteArray>, val left: Set<Left>)

    private val SOUNDS = mapOf("navigate" to "hover", "select" to "click", "launch" to "confirm", "pop" to "pop", "notification" to "notify")
    private val SOUND_EXT = setOf("ogg", "wav", "mp3")
    private val WALLPAPERS = listOf("wallpaper_main" to SurfaceNames.PAGE, "wallpaper_external" to SurfaceNames.PANEL)

    /** A zip with a Cocoon `theme.json` at its root or in the one folder it was zipped with, and no Emufii manifest beside it. */
    fun holds(zip: File): Boolean = runCatching { ZipFile(zip).use { describing(entries(it).keys) != null } }.getOrDefault(false)

    fun read(zip: File): Converted {
        if (zip.length() > MAX_PACK_BYTES) throw ThemeFormatException("larger than 256 MB")
        val zf = runCatching { ZipFile(zip) }.getOrElse { throw ThemeFormatException("not a zip file") }
        zf.use {
            val entries = entries(zf)
            val described = describing(entries.keys) ?: throw ThemeFormatException("theme.json is missing")
            val root = described.removeSuffix("theme.json")
            fun bytes(path: String, cap: Long): ByteArray? = entries[path]?.let { read(zf, it, cap) }
            fun inside(folder: String) = entries.keys.filter { it.startsWith(root + folder) && '/' !in it.removePrefix(root + folder) }.sorted()

            val text = bytes(described, MAX_TEXT_BYTES)?.toString(Charsets.UTF_8)?.removePrefix("\uFEFF")
            val json = runCatching { JSONObject(text.orEmpty()) }.getOrElse { throw ThemeFormatException("theme.json is not a JSON object") }
            fun said(key: String) = json.optString(key).trim().takeIf { it.isNotEmpty() && it != "null" }

            val files = LinkedHashMap<String, ByteArray>()
            val left = sortedSetOf<Left>()
            var room = ThemeArchive.MAX_PACKAGE_BYTES - MAX_TEXT_BYTES
            fun keep(path: String, data: ByteArray): Boolean {
                if (data.size > room) return false
                room -= data.size
                files[path] = data
                return true
            }
            fun picture(paths: List<String>): Pair<String, ByteArray>? = paths.firstNotNullOfOrNull { path ->
                bytes(path, ThemeArchive.capFor("images/"))?.let { data -> stillImage(data)?.let { it to data } }
            }

            val tokens = JSONObject()
            palette(json.optJSONObject("color_scheme"))?.let { tokens.put("palette", it) }

            val surfaces = JSONObject()
            for ((key, surface) in WALLPAPERS) {
                val wanted = said(key)?.replace('\\', '/')?.substringAfterLast('/')?.lowercase() ?: continue
                val named = inside("wallpapers/").filter { it.substringAfterLast('/') == wanted } +
                    inside("wallpapers/").filter { stem(it) == stem(wanted) }
                val found = picture(named)
                val path = found?.let { "images/${key.removePrefix("wallpaper_")}.${it.first}" }
                if (found != null && path != null && keep(path, found.second)) surfaces.put(surface, JSONObject().put("image", path))
                else left += Left.WALLPAPER
            }
            if (surfaces.length() > 0) tokens.put("surfaces", JSONObject().put("day", surfaces))

            picture(inside("").filter { stem(it) == "preview" })?.let { keep("previews/card.${it.first}", it.second) }

            val sounds = JSONObject()
            for (path in inside("sounds/")) {
                val slot = SOUNDS[stem(path)]
                val ext = path.substringAfterLast('.', "")
                val data = if (slot != null && ext in SOUND_EXT && !sounds.has(slot)) bytes(path, ThemeArchive.capFor("sounds/")) else null
                if (slot != null && data != null && keep("sounds/$slot.$ext", data)) sounds.put(slot, "sounds/$slot.$ext")
                else left += Left.SOUNDS
            }
            if (sounds.length() > 0) tokens.put("sounds", sounds)

            if (tokens.length() == 0) throw ThemeFormatException("nothing in this Cocoon pack has a place in Emufii")
            if (said("music_playlist") != null || entries.keys.any { it.startsWith(root + "music/") }) left += Left.MUSIC
            if (entries.keys.any { it.startsWith(root + "smart_folders/") || it.startsWith(root + "icon_overlays/") }) left += Left.FOLDER_ICONS

            val name = said("name") ?: "Cocoon theme"
            val author = said("author") ?: "Unknown"
            val readme = inside("").firstOrNull { stem(it) == "readme" }?.let { bytes(it, MAX_TEXT_BYTES) }?.toString(Charsets.UTF_8)
            files["README.txt"] = listOfNotNull(
                "$name, by $author",
                "Converted on this console from a Cocoon theme pack, for personal use. The pack's own terms still apply.",
                said("credits")?.let { "Credits: $it" },
                said("description"),
                readme?.removePrefix("\uFEFF")?.trim()?.take(MAX_README_CHARS)?.takeIf { it.isNotEmpty() },
            ).joinToString("\n\n").toByteArray()
            files["tokens.json"] = tokens.toString(2).toByteArray()

            val manifest = ThemeManifest(
                id = id(name, author),
                name = name.take(40),
                author = author.take(40),
                version = said("version")?.take(16) ?: "1.0",
                description = said("description")?.take(300).orEmpty(),
                licence = "Personal use, imported from a Cocoon pack",
                minAppVersion = 0,
                schemaVersion = ThemeTokens.SCHEMA_VERSION,
                files = null,
            )
            return Converted(manifest, files, left)
        }
    }

    private fun entries(zip: ZipFile): Map<String, ZipEntry> =
        zip.entries().asSequence().filter { !it.isDirectory }.associateBy { it.name.replace('\\', '/').lowercase() }

    private fun describing(names: Set<String>): String? =
        names.filter { it.substringAfterLast('/') == "theme.json" && it.count { c -> c == '/' } <= 1 }
            .filter { it.split('/').none { part -> part.startsWith(".") || part == "__macosx" } }
            .filter { it.removeSuffix("theme.json") + "manifest.json" !in names }
            .minWithOrNull(compareBy<String> { it.count { c -> c == '/' } }.thenBy { it })

    private fun stem(path: String): String = path.substringAfterLast('/').substringBeforeLast('.')

    private fun read(zip: ZipFile, entry: ZipEntry, cap: Long): ByteArray? {
        if (entry.size > cap) return null
        val out = ByteArrayOutputStream()
        zip.getInputStream(entry).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > cap) return null
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    /** The extension a still picture's bytes call for, whatever its name says: packs ship JPEG and WebP named `.png`. */
    private fun stillImage(data: ByteArray): String? {
        fun at(offset: Int, text: String) = data.size >= offset + text.length && text.indices.all { data[offset + it] == text[it].code.toByte() }
        return when {
            at(1, "PNG") && data[0] == 0x89.toByte() -> "png"
            data.size > 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() && data[2] == 0xFF.toByte() -> "jpg"
            at(0, "RIFF") && at(8, "WEBP") -> "webp"
            else -> null
        }
    }

    /** Stable from one version of a pack to the next, and still an id when the name has no Latin letter. */
    private fun id(name: String, author: String): String {
        val slug = name.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("")
            .split('-').filter { it.isNotEmpty() }.joinToString("-").take(40).trimEnd('-')
        val hash = ThemeArchive.sha256("$name\n$author".byteInputStream()).take(6)
        return "cocoon." + if (slug.isEmpty()) hash else "$slug-$hash"
    }

    /**
     * A pack has one scheme and Emufii one set of tokens for each of light and dark: the scheme fills the set its
     * background belongs to. The same ink is set on the floor and on the plates here, so a card on the far side of
     * the text from the background is drawn back toward it until the text reads on both.
     */
    private fun palette(scheme: JSONObject?): JSONObject? {
        scheme ?: return null
        fun said(vararg keys: String): Color? = keys.firstNotNullOfOrNull { ThemeTokens.parseColor(scheme.optString(it)) }
        val floor = said("background_gradient_start", "background_gradient_end")?.copy(alpha = 1f) ?: return null
        val ink = said("text_primary")?.compositeOver(floor)?.takeIf { ThemeTokens.contrast(it, floor) >= READ } ?: sharpest(floor)
        val dark = ink.luminance() > floor.luminance()
        fun reads(ground: Color) = ThemeTokens.contrast(ink, ground) >= READ && (ink.luminance() > ground.luminance()) == dark
        fun ground(key: String, otherwise: Color) = toward((said(key) ?: otherwise).compositeOver(floor), floor, ::reads)
        val floorLow = ground("background_gradient_end", floor)
        val plate = ground("card_gradient_start", floor)
        val plateLow = ground("card_gradient_end", plate)
        val grounds = listOf(floor, floorLow, plate, plateLow)
        val soft = toward((said("text_secondary") ?: ink).compositeOver(floor), ink) { c -> grounds.all { ThemeTokens.contrast(c, it) >= READ } }

        val base = ThemeSpec.Default
        val out = JSONObject()
        fun put(name: String, c: Color) = out.put(name, ThemeTokens.formatColor(c))
        if (dark) {
            put("shell.dark", floor); put("shell.dark-low", floorLow)
            put("plate.dark", plate); put("plate.dark-low", plateLow)
            put("edge.dark", ink.copy(alpha = base.edge.dark.alpha))
            put("ink.dark-text", ink); put("ink.dark-text-muted", soft)
            put("sky.night-top", floorLow)
            put("night.floor", floor); put("night.floor-low", floorLow)
            put("night.plate", plate.copy(alpha = base.night.plate.alpha))
            put("night.plate-low", plateLow.copy(alpha = base.night.plateLow.alpha))
            put("night.hairline", ink.copy(alpha = base.night.hairline.alpha))
            put("night.ink", ink); put("night.ink-secondary", soft); put("night.ink-tertiary", soft)
            put("night.label", plateLow); put("night.panel", plateLow)
        } else {
            put("shell.light", floor); put("shell.light-low", floorLow)
            put("plate.light", plate); put("plate.light-low", plateLow)
            put("edge.light", ink.copy(alpha = base.edge.light.alpha))
            put("ink.text", ink); put("ink.text-muted", soft)
            put("day.floor", floor); put("day.floor-low", floorLow)
            put("day.plate", plate.copy(alpha = base.day.plate.alpha))
            put("day.hairline", ink.copy(alpha = base.day.hairline.alpha))
            put("day.ink", ink); put("day.ink-secondary", soft); put("day.ink-tertiary", soft)
            put("day.rail", plate.copy(alpha = base.day.rail.alpha))
        }

        // The accent is one for both modes: each cut is checked against the pack's plate in its mode, Emufii's in the other.
        said("accent_gradient_start", "accent_gradient_end", "selection_gradient_start")?.copy(alpha = 1f)?.let { bright ->
            val lightPlate = if (dark) base.plate.light else plate
            val darkPlate = if (dark) plate else base.plate.dark
            val lit = toward(bright, Color.White) { ThemeTokens.contrast(Color.Black, it) >= READ && ThemeTokens.contrast(it, darkPlate) >= CLEAR }
            put("play.bright", bright)
            put("play.on-bright", sharpest(bright))
            put("play.deep", toward(bright, Color.Black) { ThemeTokens.contrast(Color.White, it) >= CLEAR && ThemeTokens.contrast(it, lightPlate) >= CLEAR })
            put("play.dark-bright", lit)
            put("play.ink", toward(bright, Color.Black) { ThemeTokens.contrast(it, lit) >= READ })
        }
        return out
    }

    private fun sharpest(on: Color): Color = listOf(Color.White, Color.Black).maxBy { ThemeTokens.contrast(it, on) }

    /** The first colour on the way from [from] to [to] that [fits], as it will be written; [to] when none does. */
    private fun toward(from: Color, to: Color, fits: (Color) -> Boolean): Color {
        for (i in 0 until STEPS) {
            val c = Color(lerp(from, to, i / STEPS.toFloat()).toArgb())
            if (fits(c)) return c
        }
        return Color(to.toArgb())
    }
}
