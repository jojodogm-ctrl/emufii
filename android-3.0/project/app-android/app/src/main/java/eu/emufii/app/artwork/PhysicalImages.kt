package eu.emufii.app.artwork

import eu.emufii.app.appCatalogue

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

private val artworkWrites: MutableSet<File> = ConcurrentHashMap.newKeySet()
internal const val FACE_FETCH_PX = 1024

internal fun saveArtworkBitmap(
    file: File, bitmap: Bitmap, quality: Int, replace: Boolean = false, publish: (File, File) -> Unit = ::publishArtworkFile,
) = writeArtworkFile(file, replace, publish) { output ->
    val alpha = bitmap.hasAlpha()
    bitmap.compress(if (alpha) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.JPEG, if (alpha) 0 else quality, output)
}

private fun publishArtworkFile(partial: File, file: File) {
    Files.move(partial.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}

internal fun writeArtworkFile(
    file: File, replace: Boolean = false, publish: (File, File) -> Unit = ::publishArtworkFile, encode: (OutputStream) -> Boolean,
): Boolean {
    if (!artworkWrites.add(file)) return false
    try {
        return runCatching {
            if (!replace && file.isFile) return@runCatching false
            file.parentFile?.mkdirs()
            val partial = File.createTempFile("art-", ".part", file.parentFile)
            var published = false
            try {
                if (partial.outputStream().use(encode)) {
                    publish(partial, file)
                    published = true
                }
                published
            } finally {
                if (!published) partial.delete()
            }
        }.getOrDefault(false)
    } finally {
        artworkWrites.remove(file)
    }
}

/**
 * Scans as the screens draw them, kept on the device for good, out of the cache directory Android empties under
 * pressure. PSX DataCenter and Kirkland scans weigh 1 to 3 MB and reach 3,500 px: decoded once at the texture's
 * size, the reduced copy is what every later visit reads, offline too.
 * The sources never change an image at a given address, so nothing here expires; the oldest go past [MAX_BYTES].
 */
internal object PhysicalImages {
    /** The reduced copy when there is one, else the address itself. */
    fun model(context: Context, url: String, px: Int, alternatePx: Int? = null): Any =
        model(directory(context), url, px, alternatePx)

    internal fun model(directory: File, url: String, px: Int, alternatePx: Int?): Any {
        val key = manualCacheKey(url)
        fun cached(size: Int) = File(directory, "$key-$size").takeIf { it.isFile }
        return cached(px) ?: alternatePx?.let(::cached) ?: url
    }

    /** Called off the main thread with what the loader decoded at [px]; only the scan hosts' images are kept. */
    fun keep(context: Context, url: String, px: Int, bitmap: Bitmap) {
        if (!physicalArtHost(runCatching { java.net.URI(url).host }.getOrNull() ?: return)) return
        val file = File(directory(context), "${manualCacheKey(url)}-$px")
        if (file.isFile) return
        // A nearly full device keeps its last gigabyte for everything else: the scan is read from its source instead.
        if (context.applicationContext.filesDir.usableSpace < MIN_FREE_BYTES) return
        saveArtworkBitmap(file, bitmap, QUALITY, publish = ::publish)
    }

    private fun directory(context: Context) = File(context.applicationContext.filesDir, DIRECTORY)

    /** Bytes on the disk, listed once: listed at every scan kept, a library of thousands read the whole folder each time. */
    private var total = -1L

    @Synchronized
    private fun publish(partial: File, file: File) {
        publishArtworkFile(partial, file)
        val directory = file.parentFile!!
        total = if (total < 0) files(directory).sumOf(File::length) else total + file.length()
        if (total > MAX_BYTES) total = trim(directory)
    }

    private fun files(directory: File) = directory.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }.orEmpty()

    private fun trim(directory: File): Long {
        val files = files(directory)
        var left = files.sumOf(File::length)
        for (file in files.sortedBy(File::lastModified)) {
            if (left <= MAX_BYTES * 3 / 4) break
            val size = file.length()
            if (file.delete()) left -= size
        }
        return left
    }

    private const val DIRECTORY = "physical-art"
    private const val QUALITY = 92

    // The Thor's 80 games took 156 MB: room for some 1,500.
    private const val MAX_BYTES = 3L * 1024 * 1024 * 1024
    private const val MIN_FREE_BYTES = 1024L * 1024 * 1024
}

/**
 * Heroes and logos as the stage decodes them, kept in the app's files. A SteamGridDB hero or logo is a 2 to 14 MB
 * PNG: on the Thor, 88 games' worth filled the loader's 512 MB cache and the oldest were fetched again at the next
 * launch, then decoded from the full PNG. The reduced copy is 0.1 to 0.4 MB and decodes in a few milliseconds.
 * The listing is read once, so asking costs no disk access on the frame.
 */
internal object StageImages {
    enum class Kind(val suffix: String) { HERO("h"), LOGO("l") }

    private val known = ConcurrentHashMap<String, File>()
    private val names = ConcurrentHashMap<String, String>()
    private var total = -1L
    @Volatile
    private var listed = false

    /** The reduced copy when there is one, else the address itself. */
    fun model(context: Context, url: String, kind: Kind): Any = known[listedName(context, url, kind)] ?: url

    fun has(context: Context, url: String, kind: Kind): Boolean = known.containsKey(listedName(context, url, kind))

    fun list(context: Context) {
        if (listed) return
        synchronized(this) {
            if (listed) return
            directory(context).listFiles()?.forEach { if (it.isFile && !it.name.endsWith(".part")) known[it.name] = it }
            listed = true
        }
    }

    /** Off the main thread, with the bitmap decoded by the stage's own request. */
    fun keep(context: Context, url: String, kind: Kind, bitmap: Bitmap): Boolean {
        val name = listedName(context, url, kind)
        if (known.containsKey(name)) return true
        val file = File(directory(context), name)
        saveArtworkBitmap(file, bitmap, QUALITY, publish = ::publish)
        return known.containsKey(name)
    }

    private fun listedName(context: Context, url: String, kind: Kind): String {
        list(context)
        return names.getOrPut("${kind.suffix}|$url") { stageImageName(url, kind.suffix) }
    }

    @Synchronized
    private fun publish(partial: File, file: File) {
        publishArtworkFile(partial, file)
        if (total < 0L) total = known.values.sumOf(File::length)
        known[file.name] = file
        total += file.length()
        if (total <= MAX_BYTES) return
        for (old in known.values.sortedBy(File::lastModified)) {
            if (total <= MAX_BYTES * 3 / 4) break
            val size = old.length()
            if (old.delete()) {
                known.remove(old.name)
                total -= size
            }
        }
    }

    private fun directory(context: Context) = File(context.applicationContext.filesDir, DIRECTORY)

    private const val DIRECTORY = "stage-art"
    private const val QUALITY = 90
    private const val MAX_BYTES = 512L * 1024 * 1024
}

internal fun stageImageName(url: String, suffix: String): String = "${manualCacheKey(url)}-$suffix"

/** Every picture the loader fetches, so a host can tell who asks. */
internal val ART_USER_AGENT = "Emufii/${eu.emufii.app.BuildConfig.VERSION_NAME} (Android)"

internal fun isScanMiss(key: String): Boolean =
    key.startsWith("https://") && physicalArtHost(key.substringAfter("://").substringBefore('/'))

internal object MissingArtwork {
    private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
    @Volatile private var ready = false

    private fun prefs(context: Context): SharedPreferences {
        val prefs = context.getSharedPreferences("artwork_not_found", Context.MODE_PRIVATE)
        if (!ready) synchronized(this) {
            if (!ready) {
                val revision = PhysicalMediaCatalogue.revision(context)
                if (prefs.getString(CATALOGUE_REVISION, null) != revision) {
                    val editor = prefs.edit()
                    prefs.all.keys.filter(::isScanMiss).forEach(editor::remove)
                    editor.putString(CATALOGUE_REVISION, revision).apply()
                }
                ready = true
            }
        }
        return prefs
    }

    fun contains(context: Context, url: String): Boolean =
        System.currentTimeMillis() - prefs(context).getLong(url, 0L) < WEEK_MS

    fun record(context: Context, url: String) {
        prefs(context).edit().putLong(url, System.currentTimeMillis()).apply()
    }
}

/** Sent to every host the scans and manuals come from, so their owners can tell who asks and how often. */
internal val PHYSICAL_USER_AGENT = "Emufii/${eu.emufii.app.BuildConfig.VERSION_NAME} (Android; box art and manuals)"

internal object ScanTransfers {
    private class Watch {
        val progress = MutableStateFlow(0f)
        var users = 0
    }

    private val watched = mutableMapOf<HttpUrl, Watch>()

    suspend fun <T> observe(url: String, onProgress: (Float) -> Unit, load: suspend () -> T): T = coroutineScope {
        val address = url.toHttpUrlOrNull() ?: return@coroutineScope load()
        val watch = synchronized(watched) { watched.getOrPut(address, ::Watch).also { it.users++ } }
        val updates = launch { watch.progress.collect { if (it > 0f) onProgress(it) } }
        try {
            load()
        } finally {
            updates.cancel()
            synchronized(watched) { if (--watch.users == 0) watched.remove(address) }
        }
    }

    fun progress(address: HttpUrl): MutableStateFlow<Float>? = synchronized(watched) { watched[address]?.progress }
}

/** The hosts whose scans the app draws straight from the source: two transfers at a time each, never more. */
internal fun physicalArtHost(host: String): Boolean = host == "art.gametdb.com" || host.endsWith("psxdatacenter.com") ||
    host == "images.launchbox-app.com" || host == "thumbnails.libretro.com" || host == "raw.githubusercontent.com" ||
    host == "archive.org" || host.endsWith(".archive.org")

/**
 * At most [PER_HOST] transfers at once to each scan host (LaunchBox's CDN a few more), held until the body is read,
 * with the user agent: GameTDB blocks an address that asks it many things in parallel. Every other host keeps the
 * loader's own limits.
 */
internal class PhysicalHostGate : Interceptor {
    private val gates = ConcurrentHashMap<String, Semaphore>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        if (appCatalogue.blocked(host, request.url.encodedPath)) throw java.io.IOException("Unavailable artwork source")
        val gate = if (physicalArtHost(host)) gates.getOrPut(host) { Semaphore(perHost(host)) } else null
        val progress = ScanTransfers.progress(request.url)
        if (gate == null && progress == null) return chain.proceed(request)
        gate?.acquire()
        val response = try {
            chain.proceed(if (gate == null) request else request.newBuilder().header("User-Agent", PHYSICAL_USER_AGENT).build())
        } catch (failure: Throwable) {
            gate?.release()
            throw failure
        }
        val body = response.body ?: return response.also { gate?.release() }
        val length = body.contentLength()
        val transfer = progress?.takeIf { length > 0 && response.isSuccessful }
        if (gate == null && transfer == null) return response
        val released = AtomicBoolean()
        val source = object : ForwardingSource(body.source()) {
            private var received = 0L
            private var reported = 0

            override fun read(sink: Buffer, byteCount: Long): Long {
                val count = super.read(sink, byteCount)
                if (transfer != null && count > 0) {
                    received += count
                    val step = (received.toDouble() / length * 32).toInt().coerceAtMost(32)
                    if (step > reported) {
                        reported = step
                        transfer.update { maxOf(it, step / 32f) }
                    }
                }
                return count
            }

            override fun close() {
                if (released.compareAndSet(false, true)) gate?.release()
                super.close()
            }
        }
        return response.newBuilder().body(source.buffer().asResponseBody(body.contentType(), length)).build()
    }

    private companion object {
        const val PER_HOST = 2
        // LaunchBox's image CDN serves most heroes, logos and faces of a library; two at a time, a first launch's
        // hundreds of them queued for a minute behind each other.
        const val LAUNCHBOX = "images.launchbox-app.com"
        const val LAUNCHBOX_PER_HOST = 6
        // archive.org sends each scan at about 200 KB/s whatever the link: only more of them at once shortens the wait.
        const val ARCHIVE_PER_HOST = 4
    }

    private fun perHost(host: String) = when {
        host == LAUNCHBOX -> LAUNCHBOX_PER_HOST
        host == "archive.org" || host.endsWith(".archive.org") -> ARCHIVE_PER_HOST
        else -> PER_HOST
    }
}
