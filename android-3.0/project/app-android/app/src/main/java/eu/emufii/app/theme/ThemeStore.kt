package eu.emufii.app.theme

import android.app.Activity
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.text.font.FontFamily
import eu.emufii.app.BuildConfig
import eu.emufii.app.R
import eu.emufii.app.ui.ScreenFade
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.theme.DefaultTypography
import eu.emufii.app.ui.theme.ThemeRegistry
import eu.emufii.app.ui.theme.ThemeSpec
import eu.emufii.app.ui.theme.withFamilies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Themes unpacked in `files/themes/<id>/`, and which one each part of the look comes from. Applying never touches the
 * player's own settings (light/dark, sound pack, sound folder): a theme only changes what those settings draw with,
 * and the default comes back by putting every part on Emufii.
 */
object ThemeStore {
    const val DEFAULT_ID = "emufii.default"
    private const val TAG = "ThemeStore"
    private const val PREFS = "themes"
    private const val KEY_EARLY_CRASHES = "early_crashes"
    private const val KEY_FELL_BACK = "fell_back"
    // A crash this soon after the screen opened is counted against the theme; two in a row put Emufii's back.
    private const val EARLY_MS = 30_000L
    private const val STARTUP_WAIT_MS = 500L
    private const val STORE_MARK = ".store-sha256"
    private const val IMPORT_MARK = ".imported"

    class Installed(
        val id: String,
        val name: String,
        val author: String,
        val version: String,
        val description: String,
        val parts: Set<ThemePart>,
        val warnings: List<String>,
        val preview: File?,
        /** Every picture of `previews/`, the card first: what the store shows of the theme once it is published. */
        val previews: List<File> = listOfNotNull(preview),
        /** The package's hash when it came from the store: a different one there is an update. */
        val storeSha: String?,
        /** Converted from another launcher's pack: its pictures are not the player's to publish. */
        val imported: Boolean = false,
    )

    private val _installed = MutableStateFlow<List<Installed>>(emptyList())
    val installed: StateFlow<List<Installed>> = _installed.asStateFlow()

    private val _mix = MutableStateFlow<Map<ThemePart, String>>(emptyMap())
    val mix: StateFlow<Map<ThemePart, String>> = _mix.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var app: Context? = null
    private val startup = CountDownLatch(1)
    @Volatile private var startupSpec: ThemeSpec? = null
    // From the activity, not the process: on the Thor the accessibility service brings the process back right after a
    // crash, with no screen, and a timer started there cleared the count before the next launch could add to it.
    @Volatile private var uiSince = 0L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun root(context: Context) = File(context.filesDir, "themes").apply { mkdirs() }

    /** From Application.onCreate: reads the mix and builds its spec on a thread of its own while the activity starts. */
    fun init(context: Context) {
        val ctx = context.applicationContext
        app = ctx
        val prefs = prefs(ctx)
        if (prefs.getInt(KEY_EARLY_CRASHES, 0) >= 2) {
            prefs.edit().clear().putBoolean(KEY_FELL_BACK, true).apply()
        }
        _mix.value = readMix(ctx)
        kotlin.concurrent.thread(name = "theme-load") {
            try {
                _installed.value = scan(ctx)
                if (_mix.value.isNotEmpty()) startupSpec = build(ctx, _mix.value)
            } catch (t: Throwable) {
                Log.w(TAG, "startup theme", t)
            } finally {
                startup.countDown()
            }
        }
    }

    /** Before the first frame: a theme drawn after it would flash Emufii's colours first. Nothing to wait for without one. */
    fun awaitStartup() {
        if (uiSince == 0L) {
            uiSince = SystemClock.elapsedRealtime()
            val ctx = app
            if (ctx != null && _mix.value.isNotEmpty()) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                prefs(ctx).edit().putInt(KEY_EARLY_CRASHES, 0).apply()
            }, EARLY_MS)
        }
        if (_mix.value.isEmpty()) return
        startup.await(STARTUP_WAIT_MS, TimeUnit.MILLISECONDS)
        startupSpec?.let(ThemeRegistry::publish)
        startupSpec = null
    }

    /** True once, after the crash guard put Emufii's theme back. */
    fun takeFellBack(context: Context): Boolean {
        val p = prefs(context)
        if (!p.getBoolean(KEY_FELL_BACK, false)) return false
        p.edit().remove(KEY_FELL_BACK).apply()
        return true
    }

    /** From the uncaught-exception handler, so written at once. A process with no screen yet draws nothing a theme sets. */
    fun noteCrash(context: Context) {
        val since = uiSince
        if (_mix.value.isEmpty() || since == 0L || SystemClock.elapsedRealtime() - since > EARLY_MS) return
        val p = prefs(context)
        p.edit().putInt(KEY_EARLY_CRASHES, p.getInt(KEY_EARLY_CRASHES, 0) + 1).commit()
    }

    private fun readMix(context: Context): Map<ThemePart, String> {
        val p = prefs(context)
        return ThemePart.entries.mapNotNull { part ->
            p.getString("mix_${part.key}", null)?.takeIf { it != DEFAULT_ID }?.let { part to it }
        }.toMap()
    }

    private fun writeMix(context: Context, mix: Map<ThemePart, String>) {
        val e = prefs(context).edit()
        for (part in ThemePart.entries) {
            val id = mix[part]
            if (id == null || id == DEFAULT_ID) e.remove("mix_${part.key}") else e.putString("mix_${part.key}", id)
        }
        e.apply()
        _mix.value = mix.filterValues { it != DEFAULT_ID }
    }

    private var slots: Map<String, Long>? = null

    /** The colour slots this build draws and their defaults, from the asset ThemeSlotsTest keeps in step with the code. */
    fun colorSlots(context: Context): Map<String, Long> = slots ?: run {
        val o = JSONObject(context.assets.open("theme/color-slots.json").bufferedReader().use { it.readText() })
        o.keys().asSequence().associateWith { java.lang.Long.decode(o.getString(it)) }.also { slots = it }
    }

    private fun read(context: Context, dir: File): ThemeData =
        ThemeTokens.parse(File(dir, "tokens.json").readText(), colorSlots(context).keys)

    private fun scan(context: Context): List<Installed> =
        root(context).listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.mapNotNull { dir ->
            runCatching {
                val m = ThemeManifest.parse(File(dir, "manifest.json").readText())
                val data = read(context, dir)
                val previews = previewsIn(dir)
                val storeSha = File(dir, STORE_MARK).takeIf { it.isFile }?.readText()?.trim()
                Installed(m.id, m.name, m.author, m.version, m.description, data.parts, data.warnings, previews.firstOrNull(), previews, storeSha, File(dir, IMPORT_MARK).isFile)
            }.onFailure { Log.w(TAG, "skipping ${dir.name}", it) }.getOrNull()
        }.sortedBy { it.name.lowercase() }

    /** In the store's order: `card` first, then by name. */
    private fun previewsIn(dir: File): List<File> =
        File(dir, "previews").listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in setOf("png", "webp", "jpg", "jpeg") }
            .sortedWith(compareBy<File> { it.nameWithoutExtension != "card" }.thenBy { it.name })

    /**
     * Pictures the creator picks for the theme [id], written to its `previews/` as JPEG at most [SHOT_SIDE] px wide, up
     * to [PREVIEWS_MAX] in all. A manifest that lists hashes lists the new files too, or the package would be refused.
     * Returns how many were added.
     */
    suspend fun addPreviews(context: Context, id: String, uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        val dir = File(root(context), id)
        if (!dir.isDirectory) return@withContext 0
        val folder = File(dir, "previews").apply { mkdirs() }
        var added = 0
        for (uri in uris) {
            if (previewsIn(dir).size >= PREVIEWS_MAX) break
            val bytes = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= SHOT_SIDE) sample *= 2
                val source = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: return@runCatching null
                val scale = minOf(1f, SHOT_SIDE.toFloat() / source.width)
                val fitted = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(source, (source.width * scale).toInt(), (source.height * scale).toInt(), true) else source
                java.io.ByteArrayOutputStream().also { fitted.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
            }.getOrNull() ?: continue
            var n = 1
            while (File(folder, "shot-%02d.jpg".format(n)).exists()) n++
            val file = File(folder, "shot-%02d.jpg".format(n))
            File(folder, "${file.name}.tmp").apply { writeBytes(bytes) }.renameTo(file)
            added++
        }
        if (added > 0) relist(context, dir)
        added
    }

    /** Takes back the pictures [addPreviews] wrote; the theme's own are left. */
    suspend fun clearAddedPreviews(context: Context, id: String) = withContext(Dispatchers.IO) {
        val dir = File(root(context), id)
        File(dir, "previews").listFiles().orEmpty().filter { it.name.matches(ADDED_SHOT) }.forEach { it.delete() }
        relist(context, dir)
    }

    private fun relist(context: Context, dir: File) {
        runCatching {
            val file = File(dir, "manifest.json")
            val manifest = JSONObject(file.readText())
            val listed = manifest.optJSONObject("files")
            if (listed != null) {
                listed.keys().asSequence().filter { it.startsWith("previews/") }.toList().forEach { listed.remove(it) }
                for (f in File(dir, "previews").listFiles().orEmpty().filter { it.isFile }) listed.put("previews/${f.name}", ThemeArchive.sha256(f))
                file.writeText(manifest.toString(2))
            }
        }.onFailure { Log.w(TAG, "relist ${dir.name}", it) }
        _installed.value = scan(context)
    }

    const val PREVIEWS_MAX = 6
    private const val SHOT_SIDE = 1280
    private val ADDED_SHOT = Regex("shot-[0-9]{2}\\.jpg")

    private fun typeface(file: File): FontFamily? =
        runCatching { Typeface.Builder(file).build() }.getOrNull()?.let { FontFamily(it) }

    /** The spec for [mix], every file read here: on the main thread nothing is decoded when it is published. */
    private fun build(context: Context, mix: Map<ThemePart, String>): ThemeSpec {
        val cache = HashMap<String, ThemeData?>()
        fun data(part: ThemePart): Pair<File, ThemeData>? {
            val id = mix[part]?.takeIf { it != DEFAULT_ID } ?: return null
            val dir = File(root(context), id)
            val d = cache.getOrPut(id) { runCatching { read(context, dir) }.getOrNull() } ?: return null
            return dir to d
        }
        var spec = ThemeSpec.Default
        data(ThemePart.COLORS)?.let { (_, d) -> spec = ThemeTokens.withColors(spec, d) }
        data(ThemePart.BACKDROP)?.let { (_, d) -> spec = ThemeTokens.withBackdrop(spec, d) }
        data(ThemePart.MATERIAL)?.let { (_, d) -> spec = ThemeTokens.withMaterial(spec, d) }
        data(ThemePart.SURFACES)?.let { (dir, d) ->
            d.surfaces?.let { s ->
                val there = { m: Map<String, eu.emufii.app.ui.theme.SurfaceImage> ->
                    m.mapValues { it.value.copy(path = File(dir, it.value.path).absolutePath) }.filterValues { File(it.path).isFile }
                }
                spec = spec.copy(surfaces = eu.emufii.app.ui.theme.SurfaceSpec(there(s.day), there(s.night)))
            }
        }
        data(ThemePart.LAYOUT)?.let { (_, d) -> d.layout?.let { spec = spec.copy(layout = it) } }
        data(ThemePart.SOUNDS)?.let { (dir, d) ->
            spec = spec.copy(sounds = d.sounds.mapValues { File(dir, it.value).absolutePath }.filterValues { File(it).isFile })
        }
        data(ThemePart.FONTS)?.let { (dir, d) ->
            val body = d.bodyFont?.let { typeface(File(dir, it)) }
            val titles = d.titleFont?.let { typeface(File(dir, it)) }
            if (body != null || titles != null) {
                val base = DefaultTypography
                spec = spec.copy(typography = base.withFamilies(body ?: base.bodyLarge.fontFamily!!, titles ?: body ?: base.titleLarge.fontFamily!!))
            }
        }
        return spec.copy(id = mix.entries.sortedBy { it.key }.joinToString(";") { "${it.key.key}=${it.value}" }.ifEmpty { DEFAULT_ID })
    }

    private fun show(activity: Activity, moving: Boolean, mix: Map<ThemePart, String>) {
        scope.launch {
            val spec = withContext(Dispatchers.IO) { build(activity.applicationContext, mix) }
            ScreenFade.around(activity, moving, change = {
                ThemeRegistry.publish(spec)
                Sfx.themeChanged(activity)
            })
        }
    }

    fun setPart(activity: Activity, moving: Boolean, part: ThemePart, id: String) {
        val next = _mix.value.toMutableMap().apply { if (id == DEFAULT_ID) remove(part) else put(part, id) }
        writeMix(activity, next)
        show(activity, moving, _mix.value)
    }

    /** Every part [id] carries comes from it; the parts it leaves out go back to Emufii's. */
    fun applyAll(activity: Activity, moving: Boolean, id: String) {
        val parts = _installed.value.firstOrNull { it.id == id }?.parts.orEmpty()
        writeMix(activity, if (id == DEFAULT_ID) emptyMap() else parts.associateWith { id })
        show(activity, moving, _mix.value)
    }

    fun reset(activity: Activity, moving: Boolean) = applyAll(activity, moving, DEFAULT_ID)

    fun delete(activity: Activity, moving: Boolean, id: String) {
        val wasUsed = id in _mix.value.values
        if (wasUsed) writeMix(activity, _mix.value.filterValues { it != id })
        scope.launch {
            withContext(Dispatchers.IO) {
                File(root(activity), id).deleteRecursively()
                _installed.value = scan(activity)
            }
            if (wasUsed) show(activity, moving, _mix.value)
        }
    }

    sealed interface InstallResult {
        class Done(val theme: Installed, val replaced: Boolean, val left: Set<CocoonPack.Left> = emptySet()) : InstallResult
        class Refused(val reason: String) : InstallResult
        data object TooNew : InstallResult
    }

    /**
     * A file the player picked: copied aside, then installed as a store package is. A Cocoon pack is far larger than a
     * theme for the music it carries, so the copy stops at its cap and a theme's own is checked when it is unpacked.
     */
    suspend fun install(context: Context, uri: Uri): InstallResult = withContext(Dispatchers.IO) {
        val zip = File(context.cacheDir, "theme-incoming-${System.nanoTime()}")
        try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                zip.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var n = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        n += r
                        if (n > CocoonPack.MAX_PACK_BYTES) throw ThemeFormatException("larger than 256 MB")
                        out.write(buf, 0, r)
                    }
                }
                true
            } ?: false
            if (!copied) throw ThemeFormatException("the file could not be read")
            if (CocoonPack.holds(zip)) installCocoon(context, zip) else installZip(context, zip, storeSha = null)
        } catch (e: ThemeFormatException) {
            InstallResult.Refused(e.message ?: "")
        } catch (e: java.io.IOException) {
            InstallResult.Refused(e.message ?: "")
        } finally {
            zip.delete()
        }
    }

    private suspend fun installCocoon(context: Context, pack: File): InstallResult {
        val converted = CocoonPack.read(pack)
        val zip = File(context.cacheDir, "theme-converted-${System.nanoTime()}")
        try {
            zip.outputStream().use { ThemeArchive.write(it, converted.manifest, converted.files) }
            val result = installZip(context, zip, storeSha = null, imported = true)
            return if (result is InstallResult.Done) InstallResult.Done(result.theme, result.replaced, converted.left) else result
        } finally {
            zip.delete()
        }
    }

    /**
     * Unpacks [zip] into a staging folder, checks every file there, then moves the folder into place in one rename: a
     * theme is either all there or not there at all. [storeSha] marks a store package, for its updates.
     */
    suspend fun installZip(context: Context, zip: File, storeSha: String?, imported: Boolean = false): InstallResult = withContext(Dispatchers.IO) {
        val root = root(context)
        val stamp = System.nanoTime()
        val staging = File(root, ".staging-$stamp").apply { mkdirs() }
        try {
            val manifest = ThemeArchive.unpack(zip, staging, BuildConfig.VERSION_CODE)
            checkMedia(staging)
            read(context, staging)
            val target = File(root, manifest.id)
            val replaced = target.exists()
            val old = File(root, ".old-$stamp")
            if (replaced && !target.renameTo(old)) throw ThemeFormatException("the installed version could not be replaced")
            if (!staging.renameTo(target)) {
                if (replaced) old.renameTo(target)
                throw ThemeFormatException("the theme could not be moved into place")
            }
            old.deleteRecursively()
            if (storeSha != null) File(target, STORE_MARK).writeText(storeSha)
            if (imported) File(target, IMPORT_MARK).writeText("cocoon")
            _installed.value = scan(context)
            val installed = _installed.value.first { it.id == manifest.id }
            InstallResult.Done(installed, replaced)
        } catch (e: ThemeNeedsUpdateException) {
            InstallResult.TooNew
        } catch (e: ThemeFormatException) {
            InstallResult.Refused(e.message ?: "")
        } catch (e: java.io.IOException) {
            InstallResult.Refused(e.message ?: "")
        } finally {
            staging.deleteRecursively()
        }
    }

    /**
     * A theme the store has withdrawn (shocking content): its parts go back to Emufii's and its files are deleted, with
     * no fade, since no screen asked for it. True when it was installed.
     */
    suspend fun revoke(context: Context, id: String): Boolean {
        val dir = File(root(context), id)
        if (!dir.exists()) return false
        val wasUsed = id in _mix.value.values
        if (wasUsed) {
            writeMix(context, _mix.value.filterValues { it != id })
            val spec = withContext(Dispatchers.IO) { build(context, _mix.value) }
            ThemeRegistry.publish(spec)
            Sfx.themeChanged(context)
        }
        withContext(Dispatchers.IO) {
            dir.deleteRecursively()
            _installed.value = scan(context)
        }
        return true
    }

    // Read before any decode: a 20 MB PNG can still claim 30000×30000 pixels and take the process down when drawn.
    private const val MAX_IMAGE_SIDE = 4096

    private fun checkMedia(dir: File) {
        for (f in dir.walkTopDown().filter { it.isFile }) {
            val path = f.relativeTo(dir).invariantSeparatorsPath
            when {
                path.startsWith("previews/") || path.startsWith("images/") -> {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.absolutePath, o)
                    if (o.outWidth <= 0 || o.outHeight <= 0) throw ThemeFormatException("\"$path\" is not an image")
                    if (o.outWidth > MAX_IMAGE_SIDE || o.outHeight > MAX_IMAGE_SIDE) throw ThemeFormatException("\"$path\" is larger than ${MAX_IMAGE_SIDE}px")
                }
                path.startsWith("fonts/") -> {
                    if (runCatching { Typeface.Builder(f).build() }.getOrNull() == null) throw ThemeFormatException("\"$path\" is not a font")
                }
            }
        }
    }

    /** An installed theme zipped as it stands, to send to the store: null when it is gone or over [maxBytes]. */
    suspend fun pack(context: Context, id: String, maxBytes: Int): ByteArray? = withContext(Dispatchers.IO) {
        val dir = File(root(context), id)
        if (!dir.isDirectory) return@withContext null
        runCatching {
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { zip ->
                dir.walkTopDown().filter { it.isFile && !it.name.startsWith(".") }.sortedBy { it.path }.forEach { f ->
                    zip.putNextEntry(java.util.zip.ZipEntry(f.relativeTo(dir).invariantSeparatorsPath))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    if (out.size() > maxBytes) throw java.io.IOException("over $maxBytes bytes")
                }
            }
            out.toByteArray().takeIf { it.size <= maxBytes }
        }.getOrNull()
    }

    /** Emufii's own look as a complete package: the starting point a creator edits. */
    suspend fun exportTemplate(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val raws = mapOf(
                "hover" to (R.raw.sfx_hover to "mp3"), "click" to (R.raw.sfx_click to "mp3"),
                "confirm" to (R.raw.sfx_confirm to "mp3"), "pop" to (R.raw.sfx_pop to "mp3"),
                "notify" to (R.raw.sfx_notify to "wav"), "toggle" to (R.raw.sfx_toggle to "mp3"),
                "tick" to (R.raw.sfx_tick to "mp3"), "card_touch" to (R.raw.sfx_card_touch to "wav"),
                "card_seat" to (R.raw.sfx_card_seat to "wav"), "disc_draw" to (R.raw.sfx_disc_draw to "wav"),
                "notch_open" to (R.raw.sfx_notch_open to "wav"), "notch_close" to (R.raw.sfx_notch_close to "wav"),
            )
            val files = LinkedHashMap<String, ByteArray>()
            val sounds = LinkedHashMap<String, String>()
            for ((slot, raw) in raws) {
                val path = "sounds/$slot.${raw.second}"
                files[path] = context.resources.openRawResource(raw.first).use { it.readBytes() }
                sounds[slot] = path
            }
            val slotList = colorSlots(context).entries.sortedBy { it.key }.map { it.key to it.value }
            files["tokens.json"] = ThemeTokens.template(ThemeSpec.Default, slotList, sounds).toString(2).toByteArray()
            for (doc in listOf("README.md", "manifest.schema.json", "tokens.schema.json")) {
                files[doc] = context.assets.open("theme/$doc").use { it.readBytes() }
            }
            val manifest = ThemeManifest(
                id = "emufii.template", name = "Emufii template", author = "Emufii", version = "1.0",
                description = "Emufii's own look, every value written out.", licence = "",
                minAppVersion = BuildConfig.VERSION_CODE, schemaVersion = ThemeTokens.SCHEMA_VERSION, files = emptyMap(),
            )
            context.contentResolver.openOutputStream(uri, "wt")?.use { ThemeArchive.write(it, manifest, files, hashed = false) } != null
        }.onFailure { Log.w(TAG, "export", it) }.getOrDefault(false)
    }
}
