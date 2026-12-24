package eu.emufii.app.artwork

import android.content.Context
import androidx.core.content.edit
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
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

    private fun redoSearchedIcons() {
        if (iconsRedone) return
        synchronized(Companion) {
            if (iconsRedone) return
            val revision = PhysicalMediaCatalogue.revision(app)
            if (prefs.getString(CATALOGUE_REVISION, null) != revision) prefs.edit {
                for ((key, value) in coverCacheChanges(prefs.all, revision)) {
                    if (value == null) remove(key) else putString(key, value)
                }
            }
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
                firstAvailableCover(PhysicalMediaArtwork.catalogueFronts(app, rom),
                    prepare = { CoverThumbs.prepare(app, rom, it) },
                    missing = { MissingArtwork.contains(app, it) },
                    fallback = {
                        val previous = knownTileArt(rom.uri)?.remote?.takeIf(::usableProviderCover)
                        previous?.takeIf { CoverThumbs.saved(app, it) } ?: cachedFor(rom)
                    })
            }.getOrNull()
        }?.let { return it }

        return try {
            providerCover(rom, apiKey) ?: cachedFor(rom)
        } catch (error: IOException) {
            cachedFor(rom) ?: throw error
        }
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

    internal fun referencesImage(url: String): Boolean = prefs.all.values.contains(url)

    internal fun shellColors(rom: Rom) = ShellColors(
        box = shellColor(rom, BOX_COLOR_PREFIX),
        cartridge = shellColor(rom, CARTRIDGE_COLOR_PREFIX),
    )

    internal fun chooseShellColor(rom: Rom, cartridge: Boolean, rgb: Int?) {
        val prefix = if (cartridge) CARTRIDGE_COLOR_PREFIX else BOX_COLOR_PREFIX
        prefs.edit {
            shellKeys(rom).forEach { key ->
                if (rgb == null) remove(prefix + key) else putInt(prefix + key, rgb)
            }
        }
        _shellRevision.update { it + 1 }
    }

    internal fun cartridgeLabelFor(rom: Rom): String? = shellKeys(rom).firstNotNullOfOrNull {
        prefs.getString(CARTRIDGE_LABEL_PREFIX + it, null)?.takeIf(::usableArtworkChoice)
    }

    internal fun chooseCartridgeLabel(rom: Rom, url: String?): List<String> {
        val keys = shellKeys(rom).map { CARTRIDGE_LABEL_PREFIX + it }
        val previous = keys.mapNotNull { prefs.getString(it, null) }.distinct()
        prefs.edit {
            keys.forEach { key ->
                if (url == null) remove(key) else putString(key, url)
            }
        }
        bumpRevision()
        return previous
    }

    private fun shellColor(rom: Rom, prefix: String): Int? = shellKeys(rom).firstNotNullOfOrNull {
        prefs.getInt(prefix + it, -1).takeIf { rgb -> rgb in 0..0xFFFFFF }
    }

    private fun shellKeys(rom: Rom): List<String> {
        fun key(game: Rom) = "${game.console.wireName}:${game.preferenceKey}"
        return groupArtworkKeys(key(rom), rom.versions.map(::key))
    }

    /** The player's own spine for the game's case, null while its box keeps the one it comes with. */
    fun spineFor(rom: Rom): String? = chosenSpine(spineKeys(rom)) { prefs.getString(it, null) }

    fun chooseSpine(rom: Rom, url: String) {
        prefs.edit { spineKeys(rom).forEach { putString(SPINE_PREFIX + it, url) } }
        bumpRevision()
    }

    fun clearSpine(rom: Rom) {
        prefs.edit { spineKeys(rom).forEach { remove(SPINE_PREFIX + it) } }
        bumpRevision()
    }

    private fun spineKeys(rom: Rom) = groupArtworkKeys(key(rom), rom.versions.map(::key))

    internal fun cachedFor(rom: Rom): String? {
        val key = key(rom)
        return cached(key)?.takeIf { it.isNotBlank() }
            ?: prefs.getString(FALLBACK_PREFIX + key, null)?.takeIf(::usableProviderCover)
    }

    private fun usableProviderCover(url: String): Boolean =
        physicalHttpsUrl(url) && !MissingArtwork.contains(app, url) &&
            (settings.steamGridDbKey.value.isNotBlank() || !SteamGridDb.isArtworkUrl(url))

    /** URL, "" for searched-and-missed, null for never searched. */
    private fun cached(key: String): String? {
        val url = prefs.getString(URL_PREFIX + key, null) ?: return null
        if (url.isNotBlank()) return url.takeIf(::usableProviderCover)
        val at = prefs.getLong(MISS_PREFIX + key, 0L)
        if (System.currentTimeMillis() - at > MISS_TTL_MS) return null
        return ""
    }

    private fun remember(key: String, url: String?) {
        prefs.edit {
            putString(URL_PREFIX + key, url ?: "")
            if (url == null) putLong(MISS_PREFIX + key, System.currentTimeMillis())
            else remove(FALLBACK_PREFIX + key)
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
                (k.startsWith(URL_PREFIX) || k.startsWith(MISS_PREFIX) || k.startsWith(FALLBACK_PREFIX)) &&
                    (rom == null || k.endsWith(":" + key(rom)))
            }.forEach { remove(it) }
        }
        bumpRevision()
    }

    companion object {
        // One per game: a single lock made the library's first pass ask SteamGridDB one game after another.
        private val locks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

        private val _revision = MutableStateFlow(0)
        val revision: StateFlow<Int> = _revision.asStateFlow()

        private val _shellRevision = MutableStateFlow(0)
        internal val shellRevision: StateFlow<Int> = _shellRevision.asStateFlow()

        private fun bumpRevision() {
            _revision.update { it + 1 }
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
        const val SPINE_PREFIX = "spine:"
        private const val BOX_COLOR_PREFIX = "box-color:"
        private const val CARTRIDGE_COLOR_PREFIX = "cartridge-color:"
        private const val CARTRIDGE_LABEL_PREFIX = "cartridge-label:"
        const val MISS_TTL_MS = 7L * 24 * 60 * 60 * 1000 // one week
        @Volatile
        private var iconsRedone = false
    }
}

internal data class ShellColors(val box: Int?, val cartridge: Int?) {
    fun json() = JSONObject().put("box", box ?: JSONObject.NULL).put("cartridge", cartridge ?: JSONObject.NULL)
}

internal const val CATALOGUE_REVISION = "catalogue_revision"
private const val FALLBACK_PREFIX = "fallback:"

/**
 * Where a game's own spine is kept: under the dump that stands for it, as its own cover is, and under each other
 * dump of its group, so that it stays whichever version is chosen or left once the others are gone.
 */
internal fun groupArtworkKeys(own: String, versions: List<String>): List<String> = (listOf(own) + versions).distinct()

internal fun chosenSpine(keys: List<String>, stored: (String) -> String?): String? =
    keys.firstNotNullOfOrNull { key -> stored(ArtworkStore.SPINE_PREFIX + key)?.takeIf(::usableArtworkChoice) }

internal fun coverCacheChanges(entries: Map<String, *>, revision: String): Map<String, String?> = buildMap {
    if (entries[CATALOGUE_REVISION] == revision) return@buildMap
    put(CATALOGUE_REVISION, revision)
    val oldProviders = entries["icons_provider_v2"] == true && entries["icons_provider_v3"] != true &&
        CATALOGUE_REVISION !in entries
    for ((key, value) in entries) {
        if (key.startsWith(ArtworkStore.MISS_PREFIX)) put(key, null)
        if (!key.startsWith(ArtworkStore.URL_PREFIX) || value !is String) continue
        if (value.isBlank() || oldProviders) put(key, null)
        if (oldProviders && value.isNotBlank()) put(FALLBACK_PREFIX + key.removePrefix(ArtworkStore.URL_PREFIX), value)
    }
}

internal suspend fun firstAvailableCover(
    urls: Sequence<String>, prepare: suspend (String) -> Boolean, missing: (String) -> Boolean, fallback: () -> String?,
): String? {
    for (url in urls) {
        if (prepare(url)) return url
        if (!missing(url)) return fallback() ?: url
    }
    return null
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
