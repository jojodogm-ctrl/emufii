package eu.emufii.app.music

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import eu.emufii.app.audio.BedTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToLong

internal data class JukeboxSettings(
    val hiddenAlbums: Set<String> = emptySet(),
    val hiddenTracks: Set<String> = emptySet(),
    val personal: List<BedTrack> = emptyList(),
    val unavailable: List<BedTrack> = emptyList(),
) {
    fun excludes(track: BedTrack) = track.game in hiddenAlbums || track.key in hiddenTracks

    fun withImports(tracks: List<BedTrack>): JukeboxSettings {
        val incoming = tracks.associateBy { it.key }
        return copy(
            personal = (personal.associateBy { it.key } + incoming).values.toList(),
            unavailable = unavailable.filterNot { it.key in incoming },
        )
    }

    fun withoutImport(key: String) = copy(
        personal = personal.filterNot { it.key == key },
        unavailable = unavailable.filterNot { it.key == key },
    )
}

internal class JukeboxCatalog private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("jukebox", Context.MODE_PRIVATE)
    private val files = Mutex()
    private val scan = Mutex()
    private val prepared = mutableMapOf<String, PreparedAlbum>()
    private val stored = MutableStateFlow(
        JukeboxSettings(
            hiddenAlbums = prefs.getStringSet("albums", null).orEmpty().toSet(),
            hiddenTracks = prefs.getStringSet("tracks", null).orEmpty().toSet(),
            personal = decodeImports(prefs.getString("imports", null)),
        )
    )
    val state = stored.asStateFlow()

    suspend fun library(index: AlbumIndex, settings: JukeboxSettings): JukeboxLibrary = withContext(Dispatchers.IO) {
        scan.withLock {
            val merged = if (index.pending == 0 || prepared.isEmpty()) index else {
                val visible = index.albums.mapTo(mutableSetOf()) { it.rom.libraryKey }
                val previous = prepared.filterKeys { it !in visible }.values.map { it.album }
                AlbumIndex(index.albums + previous, index.pending)
            }
            val revision = TrackTitles.revision.value
            val result = merged.albums.sortedBy { it.rom.sortName }.associate { album ->
                ensureActive()
                album.rom.libraryKey to tracks(album, revision)
            }
            if (index.pending == 0) prepared.keys.retainAll(result.keys)
            JukeboxLibrary(merged, result, settings)
        }
    }

    private class PreparedAlbum(
        val album: GameAlbum,
        val revision: Int,
        val titles: Map<String, String>,
        val tracks: List<BedTrack>,
    )

    private fun tracks(album: GameAlbum, revision: Int): List<BedTrack> {
        val key = album.rom.libraryKey
        val cached = prepared[key]?.takeIf { it.album === album }
        if (cached?.revision == revision) return cached.tracks
        val titles = TrackTitles.titles(context, album.rom)
        val tracks = if (cached != null && cached.titles === titles) cached.tracks else album.queue(context)
        prepared[key] = PreparedAlbum(album, revision, titles, tracks)
        return tracks
    }

    @Synchronized
    fun setAlbumHidden(key: String, hidden: Boolean) {
        val current = stored.value
        val next = if (hidden) current.hiddenAlbums + key else current.hiddenAlbums - key
        prefs.edit().putStringSet("albums", next).apply()
        stored.value = current.copy(hiddenAlbums = next)
    }

    @Synchronized
    fun setTrackHidden(key: String, hidden: Boolean) {
        val current = stored.value
        val next = if (hidden) current.hiddenTracks + key else current.hiddenTracks - key
        prefs.edit().putStringSet("tracks", next).apply()
        stored.value = current.copy(hiddenTracks = next)
    }

    @Synchronized
    private fun saveImports(change: (JukeboxSettings) -> JukeboxSettings) {
        val next = change(stored.value)
        prefs.edit().putString("imports", encodeImports(next.personal)).apply()
        stored.value = next
    }

    fun removePersonal(key: String) {
        // The same document grant may still be in use by a game's soundtrack override.
        saveImports { it.withoutImport(key) }
    }

    suspend fun importFiles(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        files.withLock {
            val current = stored.value
            val existing = (current.personal - current.unavailable.toSet()).mapTo(mutableSetOf()) { it.key }
            val added = mutableListOf<BedTrack>()
            try {
                for (uri in uris.distinct()) {
                    ensureActive()
                    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.toString() in existing) continue
                    runCatching { read(uri) }.getOrNull()?.let { added += it }
                }
            } finally {
                if (added.isNotEmpty()) saveImports { it.withImports(added) }
            }
            added.size
        }
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        files.withLock {
            val tracks = stored.value.personal
            if (tracks.isEmpty()) return@withLock
            val resolver = context.contentResolver
            val grants = runCatching { resolver.persistedUriPermissions }.getOrNull() ?: return@withLock
            val readable = grants.filter { it.isReadPermission }.mapTo(mutableSetOf()) { it.uri }
            val missing = tracks.filter { track ->
                ensureActive()
                val uri = Uri.parse(track.uri)
                uri !in readable || runCatching { resolver.openFileDescriptor(uri, "r")?.use { true } }.getOrNull() != true
            }
            synchronized(this@JukeboxCatalog) {
                val current = stored.value
                stored.value = current.copy(unavailable = missing.filter { it in current.personal })
            }
        }
    }

    private fun read(uri: Uri): BedTrack {
        val resolver = context.contentResolver
        val track = MediaMetadataRetriever().use { media ->
            media.setDataSource(context, uri)
            require(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
            val duration = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            require(duration > 0)
            val title = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                ?: resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null
                } ?: uri.lastPathSegment.orEmpty()
            val artist = media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            personalTrack(uri.toString(), title, artist, duration)
        }
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return track
    }

    companion object {
        private var instance: JukeboxCatalog? = null

        @Synchronized
        fun get(context: Context): JukeboxCatalog =
            instance ?: JukeboxCatalog(context.applicationContext).also { instance = it }
    }
}

private fun personalTrack(uri: String, title: String, artist: String, duration: Long) =
    BedTrack(game = uri, console = "", uri = uri, title = title, gameTitle = artist, seconds = duration / 1000.0)

internal fun encodeImports(tracks: List<BedTrack>): String = JSONArray().apply {
    for (track in tracks) put(
        JSONObject().put("uri", track.uri).put("title", track.title).put("artist", track.gameTitle)
            .put("duration", (track.seconds * 1000).roundToLong())
    )
}.toString()

internal fun decodeImports(text: String?): List<BedTrack> {
    val rows = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
    return (0 until rows.length()).mapNotNull { i ->
        val row = rows.optJSONObject(i) ?: return@mapNotNull null
        val uri = row.optString("uri")
        val duration = row.optLong("duration")
        if (!uri.startsWith("content://") || duration <= 0) return@mapNotNull null
        personalTrack(uri, row.optString("title"), row.optString("artist"), duration)
    }.distinctBy { it.key }
}
