package eu.emufii.app.music

import android.content.Context
import android.net.Uri
import eu.emufii.app.BuildConfig
import eu.emufii.app.artwork.manualCacheKey
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal data class MusicTrack(
    val file: String,
    val subsong: Int,
    val name: String,
    val sampleRate: Int,
    val samples: Long,
    val loopStart: Long,
    val loopEnd: Long,
    val gain: Float = 1f,
) {
    val loops get() = loopStart >= 0 && loopEnd > loopStart

    // vgmstream plays a loop twice, then fades out over FADE_SECONDS.
    val seconds: Double
        get() = when {
            sampleRate <= 0 -> 0.0
            loops -> (loopEnd + (loopEnd - loopStart)).toDouble() / sampleRate + FADE_SECONDS
            else -> samples.toDouble() / sampleRate
        }

    val title: String get() = trackTitle(name)

    companion object {
        const val FADE_SECONDS = 8.0
    }
}

internal data class GameAlbum(val rom: Rom, val tracks: List<MusicTrack>)

internal class AlbumIndex(val albums: List<GameAlbum> = emptyList(), val pending: Int = 0) {
    fun scanned(album: GameAlbum?) = AlbumIndex(if (album == null) albums else albums + album, pending - 1)
}

/** Every supported game's music, listed once from its own image and kept as a small text file per game. */
internal object GameAlbums {
    private val lock = Mutex()
    private val _keysRevision = MutableStateFlow(0)
    val keysRevision = _keysRevision.asStateFlow()

    fun supports(rom: Rom): Boolean {
        val extension = rom.filename.substringAfterLast('.', "").lowercase()
        return when (rom.console) {
            Console.GAMECUBE -> extension in setOf("iso", "gcm")
            Console.WII -> extension == "iso" && WiiKeys.available.value
            Console.WII_U -> extension == "wua"
            Console.DS -> extension == "nds"
            Console.THREE_DS -> extension == "3ds"
            Console.GBA -> extension == "gba"
            Console.PSP -> extension in setOf("iso", "cso", "chd")
            Console.PS1 -> extension in setOf("chd", "bin", "iso", "img")
            Console.PS2 -> extension in setOf("iso", "chd")
            else -> false
        }
    }

    @Volatile private var keysLoaded = false

    /** Refreshes Wii keys and retries albums that were missing them. */
    fun loadKeys(context: Context, force: Boolean = false) {
        if (keysLoaded && !force) return
        keysLoaded = true
        val wii = WiiKeys.read(context)
        if (force) {
            if (wii) {
                File(context.noBackupFilesDir, "music").listFiles { f -> f.name.endsWith(".txt") }?.forEach { cache ->
                    if (cache.readLines().getOrNull(1)?.startsWith(KEYS_MISSING) == true) cache.delete()
                }
            }
            _keysRevision.update { it + 1 }
        }
    }

    fun cached(context: Context, rom: Rom): List<MusicTrack>? {
        val file = cacheFile(context, rom)
        if (!file.isFile) return null
        val lines = runCatching { file.readLines() }.getOrNull() ?: return null
        if (lines.firstOrNull() != VERSION) return null
        return parse(lines.drop(1))
    }

    fun index(context: Context, roms: List<Rom>) = flow {
        loadKeys(context)
        val albums = mutableListOf<GameAlbum>()
        val missing = mutableListOf<Rom>()
        for (rom in roms) {
            currentCoroutineContext().ensureActive()
            if (!supports(rom)) continue
            val tracks = cached(context, rom)
            if (tracks == null) missing += rom
            else if (tracks.isNotEmpty()) albums += GameAlbum(rom, tracks)
        }
        var index = AlbumIndex(albums, missing.size)
        emit(index)
        for (rom in missing) {
            currentCoroutineContext().ensureActive()
            val tracks = scan(context, rom)
            index = index.scanned(tracks?.takeIf { it.isNotEmpty() }?.let { GameAlbum(rom, it) })
            emit(index)
        }
    }.flowOn(Dispatchers.IO)

    /** A native album handle without a scan, for playing; null when the image cannot be opened. */
    fun open(context: Context, uri: Uri): Long? = descriptor(context, uri).also { loadKeys(context) }?.let { fd ->
        MusicNative.open(fd, false).takeIf { it != 0L }
    }

    private suspend fun scan(context: Context, rom: Rom): List<MusicTrack>? = withContext(Dispatchers.IO) {
        lock.withLock {
            cached(context, rom)?.let { return@withLock it }
            loadKeys(context)
            val fd = descriptor(context, rom.uri) ?: return@withLock null
            val handle = MusicNative.open(fd, true)
            var format = ""
            val text = if (handle == 0L) "" else try {
                format = MusicNative.format(handle)
                MusicNative.tracks(handle)
            } finally {
                MusicNative.close(handle)
            }
            val tracks = parse(text.lines())
            val file = cacheFile(context, rom)
            file.parentFile?.mkdirs()
            // An image read without keys is listed again once the keys are given.
            val body = if (format.contains("keys missing")) KEYS_MISSING + "\n" else text
            runCatching { file.writeText(VERSION + "\n" + body) }
            tracks
        }
    }

    private fun descriptor(context: Context, uri: Uri): Int? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.detachFd()
    }.getOrNull()

    private fun parse(lines: List<String>): List<MusicTrack> = lines.mapNotNull { line ->
        val f = line.split('\u001f')
        if (f.size < 7) return@mapNotNull null
        MusicTrack(
            file = f[0],
            subsong = f[1].toIntOrNull() ?: return@mapNotNull null,
            name = f[2],
            sampleRate = f[3].toIntOrNull() ?: return@mapNotNull null,
            samples = f[4].toLongOrNull() ?: return@mapNotNull null,
            loopStart = f[5].toLongOrNull() ?: -1,
            loopEnd = f[6].toLongOrNull() ?: -1,
            gain = f.getOrNull(7)?.toFloatOrNull() ?: 1f,
        )
    }

    private fun cacheFile(context: Context, rom: Rom) =
        File(File(context.noBackupFilesDir, "music"), manualCacheKey(rom.console.wireName + ":" + rom.libraryKey) + ".txt")

    private val VERSION = if (BuildConfig.BUILD_TYPE == "release") "gamemusic-4" else "gamemusic-3"
    private const val KEYS_MISSING = "#keys-missing"
}

/**
 * `BATTLE2_0.x.32.c4` reads "Battle 2", `SEQ_BGM_FIELD` reads "Field", `n_casino_F` reads "Casino F": the file's
 * own name, with the tags every game puts in front of its music taken off. Real titles are not in the image.
 */
internal fun trackTitle(name: String): String {
    var base = name.substringBefore('.')
    base = base.replace(TITLE_SUFFIX, "")
    var stripped = true
    while (stripped) {
        stripped = false
        for (tag in TITLE_TAGS) {
            if (base.length > tag.length && base.startsWith(tag, ignoreCase = true)) {
                base = base.substring(tag.length)
                stripped = true
            }
        }
    }
    base = base.replace('_', ' ').replace('-', ' ').trim()
    base = base.replace(BEFORE_DIGIT, " ")
    if (base.isEmpty()) return name
    return base.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { word ->
        if (word == word.uppercase() || word == word.lowercase()) word.lowercase().replaceFirstChar { it.titlecase() } else word
    }
}

private val TITLE_TAGS = listOf("SEQ_", "STRM_", "BGM_", "NCS_", "MUS_", "MUSIC_", "SND_", "n_", "m_")
private val TITLE_SUFFIX = Regex("""_(\d{2}k|\d{2}khz|0)$""", RegexOption.IGNORE_CASE)
private val BEFORE_DIGIT = Regex("""(?<=[A-Za-z])(?=\d)""")
