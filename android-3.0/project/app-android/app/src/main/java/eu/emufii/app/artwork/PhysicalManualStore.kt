package eu.emufii.app.artwork

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import androidx.core.content.edit
import eu.emufii.app.appCatalogue
import eu.emufii.app.library.Rom
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/** Downloads are host-owned and opt-in. The renderer can read only PDFs granted to this inspector. */
internal class PhysicalManualStore(context: Context) {
    private val app = context.applicationContext
    // Out of the cache directory: Android empties that one under pressure, and a manual opened once must open offline.
    private val directory = File(app.filesDir, "physical-manuals").also { kept ->
        File(app.cacheDir, "physical-manuals").takeIf { it.isDirectory && !kept.exists() }?.renameTo(kept)
    }
    private val prefs = app.getSharedPreferences("physical-manual-imports", Context.MODE_PRIVATE)
    private val permitted = ConcurrentHashMap<String, File>()

    suspend fun available(rom: Rom): List<PhysicalManual> = withContext(Dispatchers.IO) {
        val imported = imported(rom).mapNotNull(::importedManual)
        if (appCatalogue.release) return@withContext imported.distinctBy { it.id }
        val catalogue = runCatching {
            app.assets.open("physical-media/manuals.json").bufferedReader().use { reader ->
                val array = JSONObject(reader.readText()).optJSONArray("manuals") ?: JSONArray()
                (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let { item -> parsePhysicalManual(item) } }
            }
        }.getOrDefault(emptyList())
        val attached = PhysicalMediaCatalogue.forRom(app, rom)?.manuals.orEmpty()
        val console = physicalConsole(rom.console)
        val region = physicalRomRegion(rom)
        val language = physicalLanguage(app)
        val code = physicalReleaseCode(rom)
        (imported + matchingPhysicalManuals(attached, console, rom.displayName, code, region, identityMatched = true, language = language) +
            matchingPhysicalManuals(catalogue, console, rom.displayName, code, region, language = language)).distinctBy { it.id }
    }

    suspend fun prepare(manual: PhysicalManual, rom: Rom): JSONObject = withTimeout(90_000) {
        withContext(Dispatchers.IO) {
            cacheLock.withLock {
                check(manual.url.startsWith("import:") || physicalManualDownloadUrl(manual.url)) { "Unsupported PDF source" }
                directory.mkdirs()
                val key = if (manual.url.startsWith("import:")) manual.url.removePrefix("import:") else manualCacheKey(manual.url)
                check(key.matches(Regex("[a-f0-9]{64}")))
                val file = File(directory, "$key.pdf")
                if (!validCachedManual(file)) {
                    file.delete()
                    reserveSpace()
                    val partial = File(directory, "$key.part")
                    try {
                        if (manual.url.startsWith("import:")) {
                            val entry = imported(rom).firstOrNull { it.optString("id") == manual.id } ?: error("Imported PDF is no longer available")
                            val uri = Uri.parse(entry.getString("sourceUri"))
                            check(uri.scheme == "content")
                            val job = currentCoroutineContext()[Job]
                            app.contentResolver.openInputStream(uri)?.use { input ->
                                partial.outputStream().use { output -> copyValidatedManual(input, output) { job?.ensureActive() } }
                            } ?: error("Cannot open imported PDF")
                        } else download(manual.url, partial)
                        currentCoroutineContext().ensureActive()
                        check(partial.renameTo(file)) { "Cannot store PDF" }
                    } finally { partial.delete() }
                }
                grant(manual, key, file)
            }
        }
    }

    suspend fun importPdf(rom: Rom, uri: Uri): Pair<PhysicalManual, JSONObject> = withContext(Dispatchers.IO) {
        check(uri.scheme == "content")
        cacheLock.withLock {
            directory.mkdirs()
            val key = manualCacheKey("${physicalConsole(rom.console)}:${rom.productCode ?: rom.filename}:$uri")
            val file = File(directory, "$key.pdf")
            val partial = File(directory, "$key.part")
            val manual = PhysicalManual("import-$key", rom.displayName, physicalConsole(rom.console), "import:$key", "instruction-booklet",
                regions = listOfNotNull(physicalRomRegion(rom)), productCodes = listOfNotNull(rom.productCode),
                source = JSONObject().put("provider", "local-import"), match = if (rom.productCode == null) "title" else "product-code")
            try {
                reserveSpace()
                val job = currentCoroutineContext()[Job]
                app.contentResolver.openInputStream(uri)?.use { input ->
                    partial.outputStream().use { output -> copyValidatedManual(input, output) { job?.ensureActive() } }
                } ?: error("Cannot open selected PDF")
                currentCoroutineContext().ensureActive()
                check(partial.renameTo(file)) { "Cannot store PDF" }
                val records = imported(rom).filter { it.optString("id") != manual.id }.takeLast(7) +
                    manual.json().put("sourceUri", uri.toString())
                prefs.edit { putString(gameKey(rom), JSONArray(records).toString()) }
                manual to grant(manual, key, file)
            } finally { partial.delete() }
        }
    }

    fun response(address: String): WebResourceResponse? {
        val key = manualUrlKey(address) ?: return null
        val file = permitted[key] ?: return null
        return runCatching {
            file.setLastModified(System.currentTimeMillis())
            WebResourceResponse("application/pdf", null, 200, "OK", mapOf(
                "Content-Length" to file.length().toString(), "Cache-Control" to "private, max-age=86400",
                "X-Content-Type-Options" to "nosniff",
            ), file.inputStream())
        }.getOrNull()
    }

    fun close() { permitted.clear() }

    private fun grant(manual: PhysicalManual, key: String, file: File): JSONObject {
        file.setLastModified(System.currentTimeMillis())
        permitted[key] = file
        return manual.json(includeUrl = false).put("url", "$MANUAL_ORIGIN/physical-media/manual/$key.pdf")
    }

    private fun gameKey(rom: Rom) = manualCacheKey("${physicalConsole(rom.console)}:${rom.productCode ?: rom.filename}")
    private fun imported(rom: Rom): List<JSONObject> = runCatching {
        val array = JSONArray(prefs.getString(gameKey(rom), "[]"))
        (0 until array.length()).mapNotNull(array::optJSONObject)
    }.getOrDefault(emptyList())

    private fun reserveSpace() {
        // A single global writer owns partials; abandoned transfers never survive into the next one.
        directory.listFiles()?.filter { it.name.matches(Regex("[a-f0-9]{64}\\.part")) }?.forEach(File::delete)
        trimManualCache(directory, MAX_MANUAL_CACHE_BYTES - MAX_MANUAL_BYTES)
    }

    private suspend fun download(initial: String, destination: File) = coroutineScope {
        val active = AtomicReference<HttpURLConnection?>()
        val cancellation = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { active.getAndSet(null)?.disconnect() }
        }
        try {
            var address = initial
            var complete = false
            repeat(6) {
                if (complete) return@repeat
                currentCoroutineContext().ensureActive()
                check(physicalManualDownloadUrl(address)) { "Unsupported PDF source or redirect" }
                val connection = (URL(address).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12_000; readTimeout = 15_000; instanceFollowRedirects = false
                    setRequestProperty("Accept", "application/pdf")
                    setRequestProperty("User-Agent", PHYSICAL_USER_AGENT)
                }
                active.set(connection)
                try {
                    currentCoroutineContext().ensureActive()
                    when (connection.responseCode) {
                        301, 302, 303, 307, 308 -> {
                            val location = connection.getHeaderField("Location") ?: error("Missing redirect")
                            address = URL(URL(address), location).toString()
                        }
                        200 -> {
                            if (connection.contentLengthLong > MAX_MANUAL_BYTES) throw ManualTooLarge()
                            val job = currentCoroutineContext()[Job]
                            connection.inputStream.use { input -> destination.outputStream().use { output ->
                                copyValidatedManual(input, output) { job?.ensureActive() }
                            } }
                            complete = true
                        }
                        else -> error("PDF download failed (${connection.responseCode})")
                    }
                } finally { active.compareAndSet(connection, null); connection.disconnect() }
            }
            check(complete) { "Too many PDF redirects" }
        } finally { cancellation.cancel() }
    }

    companion object { private val cacheLock = Mutex() }
}
