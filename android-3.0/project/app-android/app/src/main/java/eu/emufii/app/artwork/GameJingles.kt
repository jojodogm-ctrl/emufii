package eu.emufii.app.artwork

import android.content.Context
import android.content.SharedPreferences
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.edit
import eu.emufii.app.appCatalogue
import eu.emufii.app.library.Console
import eu.emufii.app.library.GameOverrides
import eu.emufii.app.library.Rom
import eu.emufii.app.library.displayNameFromFilename
import eu.emufii.app.library.ownTitleFromFilename
import eu.emufii.app.settings.Atmosphere
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.BufferedSource
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

internal object GameJingles {
    enum class Result(val saved: Boolean, val failed: Boolean) {
        Saved(true, false), Partial(true, true), Missing(false, false), Failed(false, true),
    }

    data class Tracks(val native: Uri? = null, val community: Uri? = null)
    data class Pending(val rom: Rom, val native: Boolean, val community: Boolean)

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()
    private data class CachedPack(val repository: String, val pack: JinglePack, val loaded: Long)
    private val indexLock = Mutex()
    private var cached: CachedPack? = null
    // The library scan and card actions share a cache. Serialize writes and removal for the same game.
    private val cacheLocks = List(32) { Mutex() }

    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()
    private val _wiiImports = MutableStateFlow(0L)
    val wiiImports = _wiiImports.asStateFlow()

    fun sourceChanged() = _revision.update { it + 1 }

    fun wiiKeyImported(context: Context) = synchronized(_wiiImports) {
        val misses = misses(context)
        val next = misses.getLong(WII_IMPORT, 0L) + 1
        misses.edit { putLong(WII_IMPORT, next) }
        _wiiImports.update { it + 1 }
    }

    fun local(context: Context, rom: Rom): Tracks? {
        val files = files(context, rom)
        val native = files.native?.localUri()
        val community = files.community?.localUri()
        if (community != null) return Tracks(native, community)
        if (!appCatalogue.release) files.legacy.localUri()?.let { legacy ->
            return Tracks(native = native.takeUnless { hasBannerJingle(rom.console) }, community = legacy)
        }
        return native?.let { Tracks(native = it) }
    }

    fun needsScrape(context: Context, rom: Rom, pack: JinglePack?): Boolean {
        if (GameOverrides.music(rom) != null) return false
        val files = files(context, rom)
        return files.native?.isFile == false || (files.community?.isFile == false && communityPath(context, rom, pack) != null)
    }

    fun pending(context: Context, rom: Rom, repository: String): Pending? {
        if (GameOverrides.music(rom) != null) return null
        val files = files(context, rom, repository)
        if (files.removed.isFile) return null
        val misses = misses(context)
        val native = files.native?.let { misses.needsNative(it, rom) } == true
        val community = files.community?.let { misses.needs(it, it.communityKey(rom, repository)) } == true
        return if (native || community) Pending(rom, native, community) else null
    }

    suspend fun prepareNativeForSelection(context: Context, rom: Rom, browseDelay: () -> Long = { 0L }) {
        if (!preparesOnSelection(rom.console)) return
        withContext(Dispatchers.IO) {
            val files = files(context, rom)
            val native = files.native ?: return@withContext
            if (native.isFile) return@withContext
            val misses = misses(context)
            fun wanted() = !files.removed.isFile && GameOverrides.music(rom) == null &&
                misses.needsNative(native, rom, SELECTION_RETRY_MS)
            if (EmulatedJingle.supports(rom.console)) {
                if (!wanted()) return@withContext
                awaitJingleIdle(browseDelay)
            }
            files.lock.withLock {
                if (!wanted()) return@withLock
                if (saveNative(context, rom, native, onlyMissing = true) == Result.Saved) {
                    _revision.update { it + 1 }
                }
            }
        }
    }

    suspend fun remove(context: Context, rom: Rom): Boolean = withContext(Dispatchers.IO) {
        val files = files(context, rom)
        files.lock.withLock {
            // Remember a deliberate removal when the player returns to this game in the library.
            if (files.legacy.parentFile?.isDirectory == true) {
                if (attempt { files.removed.createNewFile() || files.removed.isFile } != true) return@withLock false
            }
            val versions = files.legacy.parentFile?.listFiles { _, name ->
                name.startsWith(files.nativePrefix) || (appCatalogue.release && name.startsWith(files.packPrefix))
            }.orEmpty()
            var deleted = false
            var success = true
            val previous = if (appCatalogue.release) emptyList() else listOfNotNull(files.legacy, files.community)
            for (file in previous.distinct() + versions) {
                if (!file.exists()) continue
                if (file.delete()) deleted = true else success = false
            }
            if (deleted) _revision.update { it + 1 }
            success
        }
    }

    suspend fun load(context: Context, repository: String, refresh: Boolean = false): JinglePack? = withContext(Dispatchers.IO) {
        indexLock.withLock {
            if (repository.isBlank() || repository != Atmosphere.get(context).jingleSource) return@withLock null
            cached?.takeIf { !refresh && it.repository == repository && SystemClock.elapsedRealtime() - it.loaded < INDEX_TTL }
                ?.let { return@withLock it.pack }
            attempt {
                val json = fetch(context, repository, "index.json", MAX_INDEX) { source ->
                    val bytes = Buffer()
                    copy(source, MAX_INDEX) { buffer, count -> bytes.write(buffer, count) }
                    JSONObject(bytes.readUtf8())
                }
                JinglePack.parse(json).also { cached = CachedPack(repository, it, SystemClock.elapsedRealtime()) }
            }
        }
    }

    suspend fun scrape(
        context: Context, rom: Rom, repository: String, pack: JinglePack?, onlyMissing: Boolean = false,
        automatic: Boolean = false,
    ): Result = withContext(Dispatchers.IO) {
        val files = files(context, rom, repository)
        files.lock.withLock {
            if (GameOverrides.music(rom) != null || (automatic && files.removed.isFile)) return@withLock Result.Missing
            val keep = onlyMissing || automatic
            val misses = misses(context)
            val target = files.community
            val migrated = !appCatalogue.release && files.native != null && target != null &&
                migrateLegacyCommunity(files.legacy, target, rom.console)
            var native = Result.Missing
            var community = Result.Missing
            try {
                if (files.native != null && (!automatic || misses.needsNative(files.native, rom))) {
                    native = saveNative(context, rom, files.native, keep)
                }
                if (target != null && pack != null && repository == Atmosphere.get(context).jingleSource) {
                    val key = target.communityKey(rom, repository)
                    val needed = if (automatic) misses.needs(target, key) else !keep || !target.isFile
                    if (needed) {
                        val path = communityPath(context, rom, pack)
                        if (path == null) misses.edit { putLong(key, System.currentTimeMillis()) }
                        else community = saveTrack(
                            target, keep, validate = ::validate,
                            publish = { Atmosphere.get(context).publishJingle(repository, it) },
                        ) { partial ->
                            fetch(context, repository, path, MAX_AUDIO) { source ->
                                partial.outputStream().use { output ->
                                    copy(source, MAX_AUDIO) { buffer, count -> output.write(buffer.readByteArray(count)) }
                                }
                            }
                            repository == Atmosphere.get(context).jingleSource
                        }
                    }
                }
                val saved = migrated || native == Result.Saved || community == Result.Saved
                val failed = native == Result.Failed || community == Result.Failed
                when {
                    failed && saved -> Result.Partial
                    failed -> Result.Failed
                    saved -> Result.Saved
                    else -> Result.Missing
                }
            } finally {
                if (migrated || native == Result.Saved || community == Result.Saved) {
                    if (!automatic) files.removed.delete()
                    _revision.update { it + 1 }
                }
            }
        }
    }

    private suspend fun saveNative(context: Context, rom: Rom, target: File, onlyMissing: Boolean): Result {
        val misses = misses(context)
        val key = target.missKey(rom)
        val generation = misses.wiiImport(rom)
        // A key can be imported while the disc is being read. Commit the file or the miss only for that generation.
        fun publish(action: () -> Unit): Boolean {
            if (rom.console != Console.WII) {
                action()
                return true
            }
            return synchronized(_wiiImports) {
                if (misses.wiiImport(rom) != generation) return@synchronized false
                action()
                true
            }
        }
        val result = saveTrack(target, onlyMissing, validate = ::validate, publish = ::publish) { partial ->
            RomJingle.extract(context, rom, partial)
        }
        if (result == Result.Missing && !target.isFile) publish {
            misses.edit {
                putLong(key, System.currentTimeMillis())
                if (generation != 0L) putLong("$key:wii", generation)
            }
        }
        if (result == Result.Saved) misses.edit {
            remove(key)
            if (generation != 0L) remove("$key:wii")
        }
        return result
    }

    private fun misses(context: Context) = context.getSharedPreferences("jingle_misses", Context.MODE_PRIVATE)
    private fun File.missKey(rom: Rom) = "${name}:${rom.addedAt}:${rom.size}"
    private fun File.communityKey(rom: Rom, repository: String) = "${name}:$repository:${rom.artworkTitle}"
    private fun SharedPreferences.wiiImport(rom: Rom) = if (rom.console == Console.WII) getLong(WII_IMPORT, 0L) else 0L
    private fun SharedPreferences.needsNative(file: File, rom: Rom, ttl: Long = MISS_TTL_MS) =
        needs(file, file.missKey(rom), ttl, wiiImport(rom))
    private fun SharedPreferences.needs(file: File, key: String, ttl: Long = MISS_TTL_MS, generation: Long = 0L): Boolean {
        val missedWith = if (generation == 0L) 0L else getLong("$key:wii", 0L)
        return needsJingleTrack(file, getLong(key, 0L), System.currentTimeMillis(), ttl, missedWith, generation)
    }

    internal suspend fun saveTrack(
        target: File,
        onlyMissing: Boolean,
        validate: (File) -> Unit,
        publish: (() -> Unit) -> Boolean = { it(); true },
        write: suspend (File) -> Boolean,
    ): Result = attempt {
        if (onlyMissing && target.isFile) return@attempt Result.Missing
        val directory = requireNotNull(target.parentFile)
        if ((!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) || directory.usableSpace < MIN_FREE) {
            throw IOException("No room for jingle")
        }
        val partial = File.createTempFile("jingle-", ".part", directory)
        try {
            if (!write(partial)) return@attempt Result.Missing
            validate(partial)
            currentCoroutineContext().ensureActive()
            if (publish { commitTrack(partial, target) }) Result.Saved else Result.Missing
        } finally {
            partial.delete()
        }
    } ?: Result.Failed

    private fun hasBannerJingle(console: Console) = console == Console.THREE_DS || console == Console.WII

    internal fun preparesOnSelection(console: Console) = hasBannerJingle(console) || EmulatedJingle.supports(console)

    internal fun migrateLegacyCommunity(legacy: File, community: File, console: Console): Boolean = attempt {
        if (!legacy.isFile || community.isFile) return@attempt false
        val ambiguous = hasBannerJingle(console) && DataInputStream(legacy.inputStream()).use { input ->
            val tag = input.readInt()
            input.readInt()
            tag == 0x52494646 && input.readInt() == 0x57415645 // RIFF .... WAVE
        }
        if (ambiguous) return@attempt false
        commitTrack(legacy, community)
        true
    } ?: false

    private fun commitTrack(source: File, target: File) {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun validate(file: File) {
        MediaMetadataRetriever().use { media ->
            media.setDataSource(file.path)
            require(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
            require((media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) > 0)
        }
    }

    private fun File.localUri(): Uri? = takeIf(File::isFile)?.let(Uri::fromFile)

    private fun communityPath(context: Context, rom: Rom, pack: JinglePack?): String? {
        if (pack == null) return null
        val dumps = (listOf(rom) + rom.versions).distinctBy { it.libraryKey }
        val titles = dumps.flatMap { dump ->
            jingleLookupTitles(dump.filename, dump.displayName, if (dump.ownName) null else dump.sourceDisplayName)
        }.distinct()
        return pack.find(rom.console, titles) {
            sequence {
                val ids = dumps.filterNot { it.ownName }.flatMap {
                    physicalArtworkKeys(it.console, it.productCode, it.titleIdHex)
                }.distinct()
                val releases = JingleTitleIndex.forConsole(context, rom.console).titles(ids, titles)
                yieldAll(releases)
                for (title in (releases + titles).distinct()) {
                    yieldAll(LaunchBoxDb.regionalTitles(rom.console, title))
                }
            }
        }
    }

    private data class CacheFiles(val legacy: File, val native: File?, val community: File?) {
        val packPrefix get() = legacy.name + ".pack-"
        val nativePrefix get() = legacy.name + ".native-"
        val removed get() = File(legacy.parentFile, legacy.name + ".removed")
        val lock get() = cacheLocks[(legacy.hashCode() and Int.MAX_VALUE) % cacheLocks.size]
    }

    private fun files(context: Context, rom: Rom, repository: String = Atmosphere.get(context).jingleSource): CacheFiles {
        val directory = File(context.noBackupFilesDir, "jingles")
        val key = manualCacheKey(rom.console.wireName + ":" + rom.preferenceKey)
        val legacy = File(directory, key)
        val native = if (RomJingle.supports(rom)) {
            File(directory, key + ".native-" + manualCacheKey(rom.libraryKey) + ".wav")
        } else null
        return CacheFiles(legacy, native, jinglePackFile(legacy, native != null, repository))
    }

    private suspend fun <T> fetch(
        context: Context, repository: String, path: String, maxBytes: Long, read: suspend (BufferedSource) -> T,
    ): T {
        val slug = jingleRepository(repository)?.takeIf { it == Atmosphere.get(context).jingleSource }
            ?: throw IOException("Invalid jingle repository")
        val url = HttpUrl.Builder().scheme("https").host("raw.githubusercontent.com")
            .addPathSegments(slug).addPathSegment("HEAD").apply {
                path.split('/').forEach { addPathSegment(it) }
            }.build()
        return fetch(url, maxBytes, read)
    }

    private suspend fun <T> fetch(url: HttpUrl, maxBytes: Long, read: suspend (BufferedSource) -> T): T {
        val request = Request.Builder().url(url).build()
        return client.newCall(request).execute().use { response ->
            val body = response.body
            if (!response.isSuccessful || body == null || body.contentLength() > maxBytes) {
                throw IOException("Jingle request failed: " + response.code)
            }
            read(body.source())
        }
    }

    private suspend fun copy(source: BufferedSource, limit: Long, write: (Buffer, Long) -> Unit) {
        val buffer = Buffer()
        var remaining = limit
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = source.read(buffer, minOf(remaining + 1, 8192))
            if (read == -1L) return
            if (read > remaining) throw IOException("Jingle download is too large")
            remaining -= read
            write(buffer, read)
        }
    }

    private inline fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }

    private const val MAX_INDEX = 8L * 1024 * 1024
    private const val MAX_AUDIO = 16L * 1024 * 1024
    private const val MIN_FREE = 128L * 1024 * 1024
    private const val INDEX_TTL = 5 * 60 * 1000L
    private const val MISS_TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val WII_IMPORT = "wii_key_import"
    private const val SELECTION_RETRY_MS = 5 * 60 * 1000L
}

internal fun jinglePackFile(legacy: File, native: Boolean, repository: String): File? = when {
    !appCatalogue.release -> if (native) File(legacy.parentFile, legacy.name + ".community") else legacy
    repository.isBlank() -> null
    else -> File(legacy.parentFile, legacy.name + ".pack-" + manualCacheKey(repository))
}

internal fun jingleLookupTitles(filename: String, displayName: String, sourceDisplayName: String?): List<String> {
    val fileTitle = ownTitleFromFilename(filename)
    val truncated = displayNameFromFilename(filename).takeUnless { it == fileTitle }
    return listOfNotNull(sourceDisplayName, displayName, fileTitle).filterNot { it == truncated }.distinct()
}

internal fun needsJingleTrack(
    file: File, lastMiss: Long, now: Long, retryMs: Long, missedWith: Long = 0L, generation: Long = 0L,
): Boolean = !file.isFile && (missedWith != generation || lastMiss == 0L || now - lastMiss !in 0 until retryMs)
