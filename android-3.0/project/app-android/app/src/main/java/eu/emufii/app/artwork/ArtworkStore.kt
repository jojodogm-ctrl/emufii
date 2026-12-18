package eu.emufii.app.artwork

import android.content.Context
import androidx.core.content.edit
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

class ArtworkStore(context: Context) {

    private val app = context.applicationContext

    private val prefs = context.getSharedPreferences("artwork", Context.MODE_PRIVATE)
    private val settings = eu.emufii.app.settings.SettingsStore.get(context)

    private fun settingsOrder() = settings.artSources.value

    init {
        redoSearchedIcons()
    }

    /** Refresh automatic answers recorded before provider failures were retryable. */
    private fun redoSearchedIcons() {
        if (iconsRedone) return
        synchronized(Companion) {
            if (iconsRedone) return
            if (!prefs.getBoolean(ICON_RULES, false)) prefs.edit(commit = true) {
                prefs.all.keys.filter { it.startsWith(MISS_PREFIX) || it.startsWith(URL_PREFIX) }.forEach { remove(it) }
                putBoolean(ICON_RULES, true)
            }
            retryOldArtworkMisses(prefs)
            iconsRedone = true
        }
    }

    suspend fun iconUrl(rom: Rom, apiKey: String): String? {
        val key = key(rom)

        // Before the API key: an icon already chosen stays if the key is removed.
        chosen(key)?.let { return it }
        // The box the shelf prints: the bundled catalogue's release, on the device, ahead of every search.
        withContext(Dispatchers.IO) {
            artworkResult {
                PhysicalMediaArtwork.catalogueFronts(app, rom).firstOrNull { url ->
                    CoverThumbs.prepare(app, rom, url) || !MissingArtwork.contains(app, url)
                }
            }.getOrNull()
        }?.let { return it }

        return providerCover(rom, apiKey)
    }

    internal suspend fun providerCover(rom: Rom, apiKey: String): String? {
        val key = key(rom)
        val lookupVersion = settings.steamGridDbLookupVersion(apiKey) ?: return null
        settings.withCurrentSteamGridDbVersion(lookupVersion) { cached(key) }?.let { return it.takeIf { url -> url.isNotBlank() } }
        val order = settingsOrder()
        val sgdb = apiKey.isNotBlank() && order != eu.emufii.app.settings.ArtSourceOrder.LAUNCHBOX_ONLY
        val launchbox = LaunchBoxDb.ready && order != eu.emufii.app.settings.ArtSourceOrder.SGDB_ONLY
        val gameTdb = (order == eu.emufii.app.settings.ArtSourceOrder.SGDB_THEN_LAUNCHBOX ||
            order == eu.emufii.app.settings.ArtSourceOrder.LAUNCHBOX_THEN_SGDB) && GameTdbArtwork.supports(rom)
        if (!sgdb && !launchbox && !gameTdb) return null

        return locks.getOrPut(key) { Mutex() }.withLock {
            if (settings.steamGridDbLookupVersion(apiKey) != lookupVersion) return@withLock null
            settings.withCurrentSteamGridDbVersion(lookupVersion) { cached(key) }?.let { return@withLock it.takeIf { url -> url.isNotBlank() } }
            var failure: IOException? = null
            val fromSgdb = suspend {
                try {
                    if (sgdb) SteamGridDb.coverUrl(rom.artworkTitles, apiKey) { !MissingArtwork.contains(app, it) } else null
                } catch (error: IOException) {
                    failure = error
                    null
                }
            }
            val fromLaunchBox = {
                if (launchbox) LaunchBoxDb.find(rom)?.let { g ->
                    LaunchBoxDb.images(g, "Square").firstOrNull { !MissingArtwork.contains(app, it) }
                        ?: LaunchBoxDb.images(g, LaunchBoxDb.COVER).firstOrNull { !MissingArtwork.contains(app, it) }
                } else null
            }
            val gameTdbCover = if (gameTdb) {
                try {
                    GameTdbArtwork.front(app, rom)
                } catch (error: IOException) {
                    failure = error
                    null
                }
            } else null
            val found = gameTdbCover ?: if (order == eu.emufii.app.settings.ArtSourceOrder.LAUNCHBOX_THEN_SGDB) {
                fromLaunchBox() ?: fromSgdb()
            } else {
                fromSgdb() ?: fromLaunchBox()
            }
            if (found == null) failure?.let { throw it }
            settings.withCurrentSteamGridDbVersion(lookupVersion) {
                if (failure == null) remember(key, found)
                found
            }
        }
    }

    suspend fun primaryTileIconUrl(rom: Rom, apiKey: String): String? =
        try {
            iconUrl(rom, apiKey)
        } catch (error: IOException) {
            if (!IiDb.enabled(app)) throw error
            null
        }

    fun chosen(key: String): String? =
        prefs.getString(PICK_PREFIX + key, null)?.takeIf(::usableArtworkChoice)

    fun choose(rom: Rom, url: String) {
        prefs.edit { putString(PICK_PREFIX + key(rom), url) }
        bumpRevision()
    }

    fun clearChoice(rom: Rom) {
        prefs.edit { remove(PICK_PREFIX + key(rom)) }
        bumpRevision()
    }

    fun chosenFor(rom: Rom): String? = chosen(key(rom))

    internal fun cachedFor(rom: Rom): String? = cached(key(rom))?.takeIf { it.isNotBlank() }

    /** URL, "" for searched-and-missed, null for never searched. */
    private fun cached(key: String): String? {
        val url = prefs.getString(URL_PREFIX + key, null) ?: return null
        if (url.isNotBlank()) return url.takeIf {
            physicalHttpsUrl(it) && !MissingArtwork.contains(app, it) && (settings.steamGridDbKey.value.isNotBlank() || !SteamGridDb.isArtworkUrl(it))
        }
        val at = prefs.getLong(MISS_PREFIX + key, 0L)
        if (System.currentTimeMillis() - at > MISS_TTL_MS) return null
        return ""
    }

    private fun remember(key: String, url: String?) {
        prefs.edit {
            putString(URL_PREFIX + key, url ?: "")
            if (url == null) putLong(MISS_PREFIX + key, System.currentTimeMillis())
        }
    }

    fun key(rom: Rom): String = rom.metadataKey ?: rom.displayName

    /** A search that found nothing is asked again; an icon found or picked stays. */
    fun forgetMiss(rom: Rom) {
        val key = key(rom)
        if (prefs.getString(URL_PREFIX + key, null) != "") return
        prefs.edit {
            remove(URL_PREFIX + key)
            remove(MISS_PREFIX + key)
        }
    }

    /** Every icon asked again (sources changed), or one game's for a pass that redoes it; picks kept. */
    fun forget(rom: Rom? = null) {
        prefs.edit {
            prefs.all.keys.filter { k ->
                (k.startsWith(URL_PREFIX) || k.startsWith(MISS_PREFIX)) && (rom == null || k.endsWith(":" + key(rom)))
            }.forEach { remove(it) }
        }
        bumpRevision()
    }

    companion object {
        // One per game: a single lock made the library's first pass ask SteamGridDB one game after another.
        private val locks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

        private val _revision = MutableStateFlow(0)
        val revision: StateFlow<Int> = _revision.asStateFlow()

        private fun bumpRevision() {
            _revision.value = _revision.value + 1
        }

        /** Every miss asked again: the sources now hold games they did not when the search was made. */
        fun forgetMisses(context: Context) {
            val prefs = context.getSharedPreferences("artwork", Context.MODE_PRIVATE)
            prefs.edit {
                prefs.all.keys.filter { it.startsWith(MISS_PREFIX) }.forEach {
                    remove(it)
                    if (prefs.getString(URL_PREFIX + it.removePrefix(MISS_PREFIX), null) == "") remove(URL_PREFIX + it.removePrefix(MISS_PREFIX))
                }
            }
            bumpRevision()
        }

        const val URL_PREFIX = "url:"
        const val MISS_PREFIX = "miss:"
        const val PICK_PREFIX = "pick:"
        const val MISS_TTL_MS = 7L * 24 * 60 * 60 * 1000 // one week
        private const val ICON_RULES = "icons_provider_v2"
        @Volatile
        private var iconsRedone = false
    }
}

internal fun retryOldArtworkMisses(prefs: android.content.SharedPreferences) {
    val rule = "grid_and_banner_fallbacks_v1"
    if (prefs.getBoolean(rule, false)) return
    prefs.edit {
        for ((key, value) in prefs.all) {
            if (key.startsWith(ArtworkStore.URL_PREFIX) && value == "") {
                remove(key)
                remove(ArtworkStore.MISS_PREFIX + key.removePrefix(ArtworkStore.URL_PREFIX))
            }
        }
        putBoolean(rule, true)
    }
}
