package eu.emufii.app.ui.screens.library

import android.content.Context
import eu.emufii.app.artwork.LaunchBoxDb
import eu.emufii.app.artwork.LaunchBoxState
import eu.emufii.app.artwork.PhysicalMediaArtwork
import eu.emufii.app.artwork.PhysicalMediaCatalogue
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.library.Rom
import eu.emufii.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** A lot's addresses, slot by slot, best first. */
internal typealias ShelfLot = Map<String, List<String>>

/**
 * Each game's lots (front, back, spine, wrap), in catalogue order, kept on disk between launches.
 */
internal object ShelfReleases {
    private val known = ConcurrentHashMap<String, List<ShelfLot>>()
    private val lock = Mutex()
    private var loadedFor: String? = null
    private val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun of(rom: Rom): List<ShelfLot>? = known[rom.libraryKey]

    suspend fun warm(context: Context, games: List<Rom>) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val source = SettingsStore.get(app).artSources.value
        val launchbox = (LaunchBoxDb.state.value as? LaunchBoxState.Ready)?.at
        val stamp = PhysicalMediaCatalogue.cacheStamp(app, "$STAMP|$source|$launchbox")
        val missing = lock.withLock {
            if (loadedFor != stamp) {
                known.clear()
                load(app, stamp)
                loadedFor = stamp
                _version.value++
            }
            games.filterNot { known.containsKey(it.libraryKey) }
        }
        if (missing.isEmpty()) return@withContext
        artworkResult { PhysicalMediaCatalogue.prefetch(app, missing) }
        for (batch in missing.sortedBy { it.console.ordinal }.chunked(RELEASE_BATCH)) {
            lock.withLock {
                if (loadedFor != stamp) return@withContext
                val resolved = mutableMapOf<String, List<ShelfLot>>()
                for (rom in batch) {
                    if (known.containsKey(rom.libraryKey)) continue
                    ensureActive()
                    artworkResult {
                        PhysicalMediaArtwork.lots(app, rom, chosen = null, includeSides = true).take(LOTS_KEPT)
                            .map { lot -> lot.filterKeys { it != "media" }.mapValues { (_, assets) -> assets.map { it.url } } }
                    }.onSuccess { resolved[rom.libraryKey] = it }
                }
                ensureActive()
                if (resolved.isNotEmpty()) {
                    known.putAll(resolved)
                    _version.value++
                }
            }
        }
        lock.withLock {
            if (loadedFor == stamp) {
                saveJob?.cancel()
                saveJob = writes.launch {
                    delay(1_000)
                    lock.withLock { if (loadedFor == stamp) save(app, stamp) }
                }
            }
        }
    }

    private fun file(context: Context) = File(context.filesDir, FILE)

    private fun load(context: Context, stamp: String) {
        val json = runCatching { JSONObject(file(context).readText()) }.getOrNull() ?: return
        if (json.optString(STAMP_KEY) != stamp) return
        val games = json.optJSONObject("games") ?: return
        for (uri in games.keys()) {
            val lots = games.optJSONArray(uri) ?: continue
            known[uri] = (0 until lots.length()).mapNotNull { lots.optJSONObject(it) }.map { lot ->
                lot.keys().asSequence().associateWith { slot ->
                    lot.optJSONArray(slot)?.let { urls -> (0 until urls.length()).map { urls.getString(it) } }.orEmpty()
                }
            }
        }
    }

    private fun save(context: Context, stamp: String) {
        val games = JSONObject()
        known.forEach { (uri, lots) -> games.put(uri, JSONArray(lots.map { lot -> JSONObject(lot.mapValues { JSONArray(it.value) }) })) }
        runCatching {
            val tmp = File(context.filesDir, "$FILE.tmp")
            tmp.writeText(JSONObject().put(STAMP_KEY, stamp).put("games", games).toString())
            tmp.renameTo(file(context))
        }
    }

    private const val FILE = "shelf-releases.json"
    private const val STAMP_KEY = "stamp"
    // Bump when the release selection rules change.
    private const val STAMP = "releases-13"
    private const val LOTS_KEPT = 3
    private const val RELEASE_BATCH = 12
}
