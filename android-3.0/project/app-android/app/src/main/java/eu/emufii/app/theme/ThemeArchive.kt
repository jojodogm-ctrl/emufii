package eu.emufii.app.theme

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ThemeManifest(
    val id: String,
    val name: String,
    val author: String,
    val version: String,
    val description: String,
    val licence: String,
    val minAppVersion: Int,
    val schemaVersion: Int,
    val files: Map<String, String>?,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("format", FORMAT)
        .put("schemaVersion", schemaVersion)
        .put("id", id)
        .put("name", name)
        .put("author", author)
        .put("version", version)
        .put("description", description)
        .put("licence", licence)
        .put("minAppVersion", minAppVersion)
        .apply { if (files != null) put("files", JSONObject().apply { for ((k, v) in files.toSortedMap()) put(k, v) }) }

    companion object {
        const val FORMAT = "emufii-theme"
        private val ID = Regex("[a-z0-9][a-z0-9._-]{2,63}")

        fun parse(text: String): ThemeManifest {
            val o = runCatching { JSONObject(text) }.getOrElse { throw ThemeFormatException("manifest.json is not a JSON object") }
            if (o.optString("format") != FORMAT) throw ThemeFormatException("manifest.json: \"format\" must be \"$FORMAT\"")
            val id = o.optString("id")
            if (!ID.matches(id) || id == ThemeStore.DEFAULT_ID) throw ThemeFormatException("manifest.json: invalid \"id\"")
            fun text(key: String, max: Int, required: Boolean = false): String {
                val v = o.optString(key).trim()
                if (required && v.isEmpty()) throw ThemeFormatException("manifest.json: \"$key\" is missing")
                if (v.length > max) throw ThemeFormatException("manifest.json: \"$key\" is longer than $max characters")
                return v
            }
            val files = o.optJSONObject("files")
            return ThemeManifest(
                id = id,
                name = text("name", 40, required = true),
                author = text("author", 40, required = true),
                version = text("version", 16, required = true),
                description = text("description", 300),
                licence = text("licence", 80),
                minAppVersion = o.optInt("minAppVersion", 0),
                schemaVersion = o.optInt("schemaVersion", 0),
                files = files?.let { f -> f.keys().asSequence().associateWith { f.optString(it).lowercase() } },
            )
        }
    }
}

object ThemeArchive {
    const val MAX_PACKAGE_BYTES = 20L * 1024 * 1024
    private const val MAX_UNPACKED_BYTES = 64L * 1024 * 1024
    private const val MAX_ENTRIES = 400
    private const val MAX_FONT_BYTES = 4L * 1024 * 1024
    private const val MAX_SOUND_BYTES = 2L * 1024 * 1024
    private const val MAX_IMAGE_BYTES = 8L * 1024 * 1024

    private val PATH = Regex(
        "manifest\\.json|tokens\\.json|[a-z]+\\.schema\\.json|(LICEN[CS]E|README)(\\.(txt|md))?|" +
            "(previews|images)/[A-Za-z0-9_-][A-Za-z0-9_.-]{0,63}\\.(png|webp|jpg|jpeg)|" +
            "fonts/[A-Za-z0-9_-][A-Za-z0-9_.-]{0,63}\\.(ttf|otf)|" +
            "sounds/[A-Za-z0-9_-][A-Za-z0-9_.-]{0,63}\\.(ogg|wav|mp3)"
    )
    private val FOLDERS = setOf("previews/", "images/", "fonts/", "sounds/")

    internal fun capFor(path: String): Long = when {
        path.startsWith("fonts/") -> MAX_FONT_BYTES
        path.startsWith("sounds/") -> MAX_SOUND_BYTES
        path.startsWith("previews/") || path.startsWith("images/") -> MAX_IMAGE_BYTES
        else -> 1024L * 1024
    }

    fun sha256(file: File): String = file.inputStream().use { sha256(it) }

    fun sha256(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Unpacks [zip] into the empty folder [into] and returns its manifest. Every name is matched against a fixed list
     * before anything is written, and sizes are counted on the bytes actually inflated rather than the headers. When the
     * manifest lists hashes, every file must be listed and match. On any failure [into] may hold part of the files: the
     * caller throws the folder away.
     */
    fun unpack(zip: File, into: File, appVersion: Int): ThemeManifest {
        if (zip.length() > MAX_PACKAGE_BYTES) throw ThemeFormatException("larger than 20 MB")
        val zf = runCatching { ZipFile(zip) }.getOrElse { throw ThemeFormatException("not a zip file") }
        zf.use {
            val entries = zf.entries().toList()
            if (entries.size > MAX_ENTRIES) throw ThemeFormatException("more than $MAX_ENTRIES files")
            // Zipping the theme's folder rather than its contents puts everything under one more folder: it is dropped.
            val wrapper = entries.map { it.name.substringBefore('/', "") }.distinct().singleOrNull()
                ?.takeIf { it.isNotEmpty() && "$it/" !in FOLDERS && entries.all { e -> e.name.startsWith("$it/") } }
                ?.let { "$it/" }
            val seen = HashSet<String>()
            var total = 0L
            for (e in entries) {
                val name = if (wrapper != null) e.name.removePrefix(wrapper) else e.name
                if (name.isEmpty()) continue
                if (e.isDirectory) {
                    if (name !in FOLDERS) throw ThemeFormatException("unexpected folder \"$name\"")
                    continue
                }
                if (!PATH.matches(name)) throw ThemeFormatException("unexpected file \"$name\"")
                if (!seen.add(name.lowercase())) throw ThemeFormatException("\"$name\" appears twice")
                val out = File(into, name)
                if (!out.canonicalPath.startsWith(into.canonicalPath + File.separator)) throw ThemeFormatException("unexpected file \"$name\"")
                out.parentFile?.mkdirs()
                val cap = capFor(name)
                zf.getInputStream(e).use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var written = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            written += n
                            total += n
                            if (written > cap) throw ThemeFormatException("\"$name\" is too large")
                            if (total > MAX_UNPACKED_BYTES) throw ThemeFormatException("unpacks to more than 64 MB")
                            output.write(buf, 0, n)
                        }
                    }
                }
            }
        }
        val manifestFile = File(into, "manifest.json")
        if (!manifestFile.isFile) throw ThemeFormatException("manifest.json is missing")
        val manifest = ThemeManifest.parse(manifestFile.readText())
        if (manifest.schemaVersion !in 1..ThemeTokens.SCHEMA_VERSION || manifest.minAppVersion > appVersion) {
            throw ThemeNeedsUpdateException()
        }
        if (!File(into, "tokens.json").isFile) throw ThemeFormatException("tokens.json is missing")
        val hashes = manifest.files ?: return manifest
        val present = into.walkTopDown().filter { it.isFile }.map { it.relativeTo(into).invariantSeparatorsPath }.toSet() - "manifest.json"
        for (path in present) {
            val want = hashes[path] ?: throw ThemeFormatException("\"$path\" is not listed in manifest.json")
            if (sha256(File(into, path)) != want) throw ThemeFormatException("\"$path\" does not match its hash")
        }
        for (path in hashes.keys) if (path !in present) throw ThemeFormatException("\"$path\" is listed but missing")
        return manifest
    }

    /**
     * Writes a package from [files] (path in the zip to bytes). With [hashed] the manifest lists every file's hash;
     * without, a creator can edit the files and zip them again without recomputing anything.
     */
    fun write(out: OutputStream, manifest: ThemeManifest, files: Map<String, ByteArray>, hashed: Boolean = true) {
        val hashes = if (hashed) files.mapValues { (_, bytes) -> sha256(bytes.inputStream()) } else null
        val full = ThemeManifest(
            manifest.id, manifest.name, manifest.author, manifest.version, manifest.description, manifest.licence,
            manifest.minAppVersion, manifest.schemaVersion, hashes,
        )
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(full.toJson().toString(2).toByteArray())
            zip.closeEntry()
            for ((path, bytes) in files.toSortedMap()) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }
}

class ThemeNeedsUpdateException : Exception("made for a newer Emufii")
