package eu.emufii.app.artwork

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.library.compatKeys
import eu.emufii.app.settings.ArtSourceOrder
import eu.emufii.app.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** What a source is asked for: the game's cache key, its title, its console when known. */
data class ArtQuery(val key: String, val title: String, val console: Console?, val keys: List<String> = emptyList(), val titles: List<String> = listOf(title))

/**
 * One place art comes from. SteamGridDB is the only one wired: IGDB and ScreenScraper need developer
 * credentials Emufii does not have; a new source is one more object in [GameArt.sources].
 */
interface ArtSource {
    val id: String
    suspend fun hero(query: ArtQuery): String?
    suspend fun logo(query: ArtQuery): String?
}

/** SteamGridDB's heroes and logos, with the player's own key from the settings: for what the index lacks. */
class SteamGridDbSource(private val context: Context, private val apiKey: () -> String) : ArtSource {
    override val id = "sgdb"
    override suspend fun hero(query: ArtQuery): String? =
        SteamGridDb.stageUrl("heroes", query.titles, apiKey()) { backdrop(context, it) }
    override suspend fun logo(query: ArtQuery): String? =
        SteamGridDb.stageUrl("logos", query.titles, apiKey()) { urls -> urls.firstOrNull { !MissingArtwork.contains(context, it) } }
}

private suspend fun backdrop(context: Context, urls: List<String>) =
    urls.asSequence().filterNot { MissingArtwork.contains(context, it) }.take(3)
        .firstOrNull { !LaunchBoxDb.isWhitePage(context, it) && !MissingArtwork.contains(context, it) }

/** Emufii's own index, served by the coordinator and keyed on the game identifier. */
class EmufiiArtSource(private val context: Context) : ArtSource {
    override val id = "emufii"
    override suspend fun hero(query: ArtQuery): String? =
        ArtDb.forKeys(context, query.keys)?.let { entry ->
            backdrop(context, listOfNotNull(entry.hero, entry.banner).distinct())
        }

    override suspend fun logo(query: ArtQuery): String? = ArtDb.forKeys(context, query.keys)?.logo?.takeUnless { MissingArtwork.contains(context, it) }
}

/** LaunchBox's dump on the device: a fan-art background for the hero, the clear logo for the logo. */
class LaunchBoxSource(private val context: Context) : ArtSource {
    override val id = "launchbox"
    override suspend fun hero(query: ArtQuery): String? =
        query.console?.let { LaunchBoxDb.find(it, query.titles) }?.let { game ->
            backdrop(context, LaunchBoxDb.stageImages(game, LaunchBoxDb.HERO))
        }
    override suspend fun logo(query: ArtQuery): String? =
        query.console?.let { LaunchBoxDb.find(it, query.titles) }?.let { game ->
            LaunchBoxDb.stageImages(game, LaunchBoxDb.LOGO).firstOrNull { !MissingArtwork.contains(context, it) }
        }
}

/** The game's hero artwork, optionally using its cover while the hero is unavailable. */
@Composable
fun rememberHeroArt(rom: Rom?, fallbackToCover: Boolean = true, onResolved: (() -> Unit)? = null): State<Any?> {
    val cover = if (rom != null && fallbackToCover) rememberTileArt(rom).value.model else null
    return previewed(rememberArt(ArtKind.HERO, rom?.let { queryOf(it) }, rom, fallback = cover, onResolved = onResolved), rom) { it.hero }
}

/** The game's title as artwork; null means none was found and the caller sets the title in Figtree Black. */
@Composable
fun rememberLogoArt(rom: Rom?): State<Any?> =
    previewed(rememberArt(ArtKind.LOGO, rom?.let { queryOf(it) }, rom, fallback = null), rom) { it.logo }

/** Where the game's logo sits on the stage, the one being tried in the image studio first. */
@Composable
fun rememberLogoPlacement(rom: Rom?): LogoPlacement {
    val context = LocalContext.current
    val revision by GameArt.revision.collectAsStateWithLifecycle()
    val kept = remember(rom?.let { GameArt.keyOf(it) }, revision) { rom?.let { GameArt.placement(context, it) } ?: LogoPlacement.CENTRE }
    return ArtPreview.placement?.takeIf { rom != null && ArtPreview.key == GameArt.keyOf(rom) } ?: kept
}

@Composable
private fun previewed(base: State<Any?>, rom: Rom?, pick: (ArtPreview) -> String?): State<Any?> {
    val key = rom?.let { GameArt.keyOf(it) }
    return remember(base, key) {
        androidx.compose.runtime.derivedStateOf { pick(ArtPreview)?.takeIf { key != null && ArtPreview.key == key } ?: base.value }
    }
}

/**
 * Where the logo sits on the stage, anywhere: [x] and [y] run from -1 (left, top) to 1 (right, bottom) as an
 * alignment's bias, and [scale] is its size over the usual one. The nine fixed places it replaced read back as their
 * own spot.
 */
data class LogoPlacement(val x: Float = 0f, val y: Float = 0f, val scale: Float = 1f) {
    /** The nearest of the nine places, for what only needs a side: the text's alignment, the shade behind it. */
    val column: Int get() = third(x)
    val row: Int get() = third(y)
    val anchor: Int get() = row * 3 + column

    fun encode(): String = "$VERSION;$x;$y;$scale"

    companion object {
        val CENTRE = LogoPlacement()
        const val MIN_SCALE = 0.5f
        const val MAX_SCALE = 2.5f
        const val SCALE_STEP = 0.1f
        private const val VERSION = "v2"

        fun decode(raw: String?): LogoPlacement? {
            val parts = raw?.split(';') ?: return null
            if (parts.firstOrNull() == VERSION) {
                fun at(i: Int) = parts.getOrNull(i)?.toFloatOrNull()
                return LogoPlacement((at(1) ?: 0f).coerceIn(-1f, 1f), (at(2) ?: 0f).coerceIn(-1f, 1f), (at(3) ?: 1f).coerceIn(MIN_SCALE, MAX_SCALE))
            }
            val anchor = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..8 } ?: return null
            return LogoPlacement((anchor % 3 - 1).toFloat(), (anchor / 3 - 1).toFloat(),
                parts.getOrNull(1)?.toFloatOrNull()?.coerceIn(MIN_SCALE, MAX_SCALE) ?: 1f)
        }

        private fun third(bias: Float) = when {
            bias < -1f / 3 -> 0
            bias > 1f / 3 -> 2
            else -> 1
        }
    }
}

/** What the image studio is trying on: the stage shows it in place of the game's own while the cursor rests on it. */
object ArtPreview {
    var key by mutableStateOf<String?>(null)
    var hero by mutableStateOf<String?>(null)
    var logo by mutableStateOf<String?>(null)
    var cover by mutableStateOf<String?>(null)
    var placement by mutableStateOf<LogoPlacement?>(null)

    fun clear() {
        key = null
        hero = null
        logo = null
        cover = null
        placement = null
    }
}

/** For a game known only by name (a friend's session): the same sources, without local media or cover. */
@Composable
fun rememberHeroArt(title: String?, console: Console?): State<Any?> =
    rememberArt(ArtKind.HERO, title?.takeIf { it.isNotBlank() }?.let { ArtQuery(titleKey(it), it, console) }, null, fallback = null)

@Composable
fun rememberLogoArt(title: String?, console: Console?): State<Any?> =
    rememberArt(ArtKind.LOGO, title?.takeIf { it.isNotBlank() }?.let { ArtQuery(titleKey(it), it, console) }, null, fallback = null)

internal enum class ArtKind(val iiDbSlot: IiDb.Slot) {
    HERO(IiDb.Slot.BACKGROUND), LOGO(IiDb.Slot.LOGO),
}

private fun queryOf(rom: Rom) = ArtQuery(rom.metadataKey ?: rom.artworkTitle, rom.artworkTitle, rom.console, rom.compatKeys(), rom.artworkTitles)

private fun titleKey(title: String) = "t:" + SteamGridDb.searchTerm(title).lowercase()

@Composable
private fun rememberArt(kind: ArtKind, query: ArtQuery?, rom: Rom?, fallback: Any?, onResolved: (() -> Unit)? = null): State<Any?> {
    val context = LocalContext.current
    val settings = remember(context) { SettingsStore.get(context) }
    val apiKey by settings.steamGridDbKey.collectAsStateWithLifecycle()
    val revision by GameArt.revision.collectAsStateWithLifecycle()
    val iiDbRevision by IiDb.keyRevision.collectAsStateWithLifecycle()
    val memoKey = query?.let { "${kind.name}|${it.key}" }
    // What is already known is there from the first frame: the asynchronous lookup showed the title, then the logo.
    val state = remember(memoKey, rom?.libraryKey, apiKey, iiDbRevision) {
        mutableStateOf(memoKey?.let { GameArt.memory[it] } ?: query?.let { GameArt.known(context, kind, it) }
            ?: rom?.let { IiDb.known(context, it, kind.iiDbSlot).firstOrNull() } ?: fallback)
    }
    if (memoKey != null && GameArt.memory[memoKey] == null && state.value == null && fallback != null) state.value = fallback

    LaunchedEffect(memoKey, rom?.libraryKey, apiKey, revision, iiDbRevision) {
        if (query == null) {
            state.value = fallback
            onResolved?.invoke()
            return@LaunchedEffect
        }
        val lookupVersion = settings.steamGridDbLookupVersion(apiKey) ?: return@LaunchedEffect
        // A pick is the player's word, ahead of every source.
        val found = GameArt.chosen(context, kind, query.key)
            ?: GameArt.resolve(context, kind, query, apiKey)
        val model = found ?: GameArt.known(context, kind, query) ?: when {
            rom != null -> IiDb.media(context, rom, kind.iiDbSlot).firstOrNull()
            query.console != null -> IiDb.media(context, query.title, query.console, kind.iiDbSlot).firstOrNull()
            else -> null
        } ?: fallback
        settings.withCurrentSteamGridDbVersion(lookupVersion) {
            IiDb.withCurrentKeyRevision(iiDbRevision) {
                if (found == null) GameArt.memory.remove(memoKey!!) else GameArt.memory[memoKey!!] = found
                state.value = model
                onResolved?.invoke()
            }
        }
    }
    return state
}

object GameArt {
    internal val memory = ConcurrentHashMap<String, Any>()
    /** One lock per game and kind: the game under the cursor no longer waits behind every other game's lookup. */
    private val locks = ConcurrentHashMap<String, Mutex>()

    private val _revision = kotlinx.coroutines.flow.MutableStateFlow(0)
    val revision: kotlinx.coroutines.flow.StateFlow<Int> = _revision

    internal fun chosen(context: Context, kind: ArtKind, key: String): String? =
        store(context)
            .getString("$PICK_PREFIX${kind.name}:$key", null)?.takeIf(::usableArtworkChoice)

    /** [url] null goes back to what the sources find on their own. */
    internal fun choose(context: Context, kind: ArtKind, key: String, url: String?) {
        store(context).edit {
            if (url == null) remove("$PICK_PREFIX${kind.name}:$key") else putString("$PICK_PREFIX${kind.name}:$key", url)
        }
        memory.remove("${kind.name}|$key")
        _revision.value++
    }

    fun keyOf(rom: Rom): String = queryOf(rom).key

    /** The pick, else what an earlier lookup found; no network, only what is kept. */
    internal fun known(context: Context, kind: ArtKind, query: ArtQuery): String? =
        chosen(context, kind, query.key)
            ?: current(context, "${kind.name}:${query.key}", kind, query, SettingsStore.get(context).steamGridDbKey.value)?.takeIf { it.isNotBlank() }

    /** What the stage would show for [rom] now, without asking any source. */
    fun knownArt(context: Context, rom: Rom, hero: Boolean, includeIiDb: Boolean = true): Any? {
        val kind = if (hero) ArtKind.HERO else ArtKind.LOGO
        val query = queryOf(rom)
        return memory["${kind.name}|${query.key}"] ?: known(context, kind, query)
            ?: if (includeIiDb) IiDb.known(context, rom, kind.iiDbSlot).firstOrNull() else null
    }

    /** True once a lookup has answered that this game has no logo: only then is its title set in letters. */
    fun hasNoLogo(context: Context, rom: Rom): Boolean {
        val key = keyOf(rom)
        if (chosen(context, ArtKind.LOGO, key) != null) return false
        val prefs = store(context)
        return prefs.getString(URL_PREFIX + "${ArtKind.LOGO.name}:$key", null) == ""
    }

    /** What the sources gave on their own, the pick aside: what going back to automatic would show. */
    fun found(context: Context, rom: Rom, hero: Boolean): String? {
        val kind = if (hero) ArtKind.HERO else ArtKind.LOGO
        return cached(context, "${kind.name}:${keyOf(rom)}", SettingsStore.get(context).steamGridDbKey.value)?.takeIf { it.isNotBlank() }
            ?: IiDb.known(context, rom, kind.iiDbSlot).firstOrNull()
    }

    fun chosenHero(context: Context, rom: Rom): String? = chosen(context, ArtKind.HERO, keyOf(rom))

    fun chosenLogo(context: Context, rom: Rom): String? = chosen(context, ArtKind.LOGO, keyOf(rom))

    internal fun referencesImage(context: Context, url: String): Boolean = store(context).all.values.contains(url)

    fun chooseHero(context: Context, rom: Rom, url: String?) = choose(context, ArtKind.HERO, keyOf(rom), url)

    fun chooseLogo(context: Context, rom: Rom, url: String?) = choose(context, ArtKind.LOGO, keyOf(rom), url)

    fun placement(context: Context, rom: Rom): LogoPlacement =
        LogoPlacement.decode(
            store(context).getString("$PLACE_PREFIX${keyOf(rom)}", null)
        ) ?: LogoPlacement.CENTRE

    /** Kept with the logo pick, under the same key: renaming a game keeps both or neither. */
    fun choosePlacement(context: Context, rom: Rom, placement: LogoPlacement) {
        store(context).edit {
            if (placement == LogoPlacement.CENTRE) remove("$PLACE_PREFIX${keyOf(rom)}") else putString("$PLACE_PREFIX${keyOf(rom)}", placement.encode())
        }
        _revision.value++
    }

    /** For the library-wide pass: the same answer the screens would get, in the same order. */
    suspend fun find(context: Context, rom: Rom, hero: Boolean, apiKey: String): Any? {
        val kind = if (hero) ArtKind.HERO else ArtKind.LOGO
        val query = queryOf(rom)
        return chosen(context, kind, query.key)
            ?: resolve(context, kind, query, apiKey)
    }

    /** The index first, curated and keyed on the game; then the live sources usable now, in the player's order. */
    private fun sources(context: Context, apiKey: String): List<ArtSource> {
        val app = context.applicationContext
        val sgdb = SteamGridDbSource(app) { apiKey }.takeIf { apiKey.isNotBlank() }
        val launchbox = LaunchBoxSource(app).takeIf { LaunchBoxDb.ready }
        return listOf(EmufiiArtSource(app)) + when (SettingsStore.get(context).artSources.value) {
            ArtSourceOrder.SGDB_THEN_LAUNCHBOX -> listOfNotNull(sgdb, launchbox)
            ArtSourceOrder.LAUNCHBOX_THEN_SGDB -> listOfNotNull(launchbox, sgdb)
            ArtSourceOrder.SGDB_ONLY -> listOfNotNull(sgdb)
            ArtSourceOrder.LAUNCHBOX_ONLY -> listOfNotNull(launchbox)
        }
    }

    /**
     * Remote art by URL, remembered on disk: offline, a game already seen still has its hero (Coil keeps the
     * image), and a miss is not asked again for a week. A source that could not be reached is no miss.
     */
    internal suspend fun resolve(context: Context, kind: ArtKind, query: ArtQuery, apiKey: String): String? {
        val prefs = store(context)
        val settings = SettingsStore.get(context)
        val lookupVersion = settings.steamGridDbLookupVersion(apiKey) ?: return null
        val key = "${kind.name}:${query.key}"
        settings.withCurrentSteamGridDbVersion(lookupVersion) { current(context, key, kind, query, apiKey) }?.let { return it.ifBlank { null } }
        // Without the index a live answer is only borrowed: kept, it would outrank the curated one for good.
        val indexed = artworkResult { ArtDb.ensure(context) }.getOrDefault(false)
        val sources = sources(context, apiKey)
        return locks.getOrPut(key) { Mutex() }.withLock {
            if (settings.steamGridDbLookupVersion(apiKey) != lookupVersion) return@withLock null
            settings.withCurrentSteamGridDbVersion(lookupVersion) { current(context, key, kind, query, apiKey) }?.let { return@withLock it.ifBlank { null } }
            var unreachable = false
            val found = withContext(Dispatchers.IO) {
                sources.firstNotNullOfOrNull { source ->
                    try {
                        if (kind == ArtKind.HERO) source.hero(query) else source.logo(query)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: java.io.IOException) {
                        unreachable = true
                        null
                    } catch (e: Exception) {
                        null
                    }
                }
            }
            settings.withCurrentSteamGridDbVersion(lookupVersion) {
                if (indexed && !unreachable) prefs.edit {
                    putString(URL_PREFIX + key, found ?: "")
                    putString(INDEX_PREFIX + key, indexMark(kind, query))
                    if (found == null) putLong(MISS_PREFIX + key, System.currentTimeMillis()) else remove(MISS_PREFIX + key)
                }
                found
            }
        }
    }

    /**
     * What was found before, as long as the index still says for this game what it said then: a new index only sends
     * back to the sources the games whose own entry moved, so the rest keep their art from one launch to the next.
     */
    private fun current(context: Context, key: String, kind: ArtKind, query: ArtQuery, apiKey: String): String? {
        val prefs = store(context)
        val found = cached(context, key, apiKey, prefs) ?: return null
        if (!ArtDb.loaded) return found
        return found.takeIf { prefs.getString(INDEX_PREFIX + key, null) == indexMark(kind, query) }
    }

    private fun indexMark(kind: ArtKind, query: ArtQuery): String =
        ArtDb.loadedForKeys(query.keys)?.let { if (kind == ArtKind.HERO) "${it.hero}|${it.banner}" else "${it.logo}" }.orEmpty()

    /** URL, "" for a recent miss, null for never asked or a miss gone stale. */
    private fun cached(context: Context, key: String, apiKey: String, prefs: android.content.SharedPreferences = store(context)): String? {
        val url = prefs.getString(URL_PREFIX + key, null) ?: return null
        if (url.isNotBlank()) return url.takeIf { physicalHttpsUrl(it) && !MissingArtwork.contains(context, it) && (apiKey.isNotBlank() || !SteamGridDb.isArtworkUrl(it)) }
        val at = prefs.getLong(MISS_PREFIX + key, 0L)
        return if (System.currentTimeMillis() - at > MISS_TTL_MS) null else ""
    }

    /** The sources or their order changed: every game is asked again, picks kept. */
    fun forgetResolved(context: Context) {
        val prefs = store(context)
        prefs.edit { prefs.all.keys.filter { it.startsWith(URL_PREFIX) || it.startsWith(MISS_PREFIX) || it.startsWith(INDEX_PREFIX) }.forEach { remove(it) } }
        memory.clear()
        _revision.value++
    }

    /** One game asked again, for a pass that redoes what is there. */
    internal fun forget(context: Context, rom: Rom) {
        val prefs = store(context)
        val key = keyOf(rom)
        prefs.edit {
            for (kind in ArtKind.entries) {
                remove(URL_PREFIX + "${kind.name}:$key")
                remove(MISS_PREFIX + "${kind.name}:$key")
                remove(INDEX_PREFIX + "${kind.name}:$key")
            }
        }
        for (kind in ArtKind.entries) memory.remove("${kind.name}|$key")
    }

    /**
     * Every game's hero and logo looked up ahead, a few at a time, before the player reaches it: a first visit
     * otherwise waited on a title search and an image query per kind, one after the other.
     */
    suspend fun warm(context: Context, roms: List<Rom>, apiKey: String) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        runCatching { ArtDb.ensure(app) }
        val gate = Semaphore(WARM_PARALLEL)
        coroutineScope {
            roms.forEach { rom ->
                launch { gate.withPermit { runCatching { find(app, rom, hero = true, apiKey); find(app, rom, hero = false, apiKey) } } }
            }
        }
    }

    /**
     * The heroes and logos of the games around the cursor decoded into memory with the stage's own requests, so
     * stepping onto one finds the bitmap ready. Keep this work with the current selection: queued requests for
     * games already passed would keep decoding alongside the carousel.
     */
    suspend fun prefetch(context: Context, roms: List<Rom>, apiKey: String) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val loader = coil3.SingletonImageLoader.get(app)
        for (rom in roms) {
            for (hero in listOf(true, false)) {
                val model = runCatching { find(app, rom, hero, apiKey) }.getOrElse {
                    if (it is CancellationException) throw it
                    null
                } ?: continue
                val tag = "$hero|$model"
                if (!decoded.add(tag)) continue
                if (decoded.size > DECODED_MAX) decoded.clear()
                var loaded = false
                try {
                    loaded = loader.execute(if (hero) heroRequest(app, model) else logoRequest(app, model)) is coil3.request.SuccessResult
                } finally {
                    if (!loaded) decoded.remove(tag)
                }
            }
        }
    }

    private val decoded: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * The request the stage draws a hero with: fetched ahead with this same one, it is the bitmap the stage finds.
     * The memory key is the address's, whether the data is the address or its reduced copy: the copy landing while
     * the hero is up finds the same bitmap instead of blinking through a new decode.
     */
    fun heroRequest(context: Context, model: Any): coil3.request.ImageRequest =
        stageRequest(context, model, StageImages.Kind.HERO)
            .size(HERO_W, HERO_H)
            .precision(coil3.size.Precision.INEXACT)
            // AsyncImage's Crop: executed ahead without it, the decode was FIT, another size than the stage's.
            .scale(coil3.size.Scale.FILL)
            // Left to Coil's hardware bitmap. Decoded as RGB_565 to halve its memory, it was a software bitmap the
            // GPU cache never kept: the 1920 by 620 hero went up again on every frame, 600 ms in 15 s of scrolling.
            .build()

    fun logoRequest(context: Context, model: Any): coil3.request.ImageRequest =
        stageRequest(context, model, StageImages.Kind.LOGO)
            .size(LOGO_W, LOGO_H)
            .precision(coil3.size.Precision.INEXACT)
            .scale(coil3.size.Scale.FIT)
            .build()

    private fun stageRequest(context: Context, model: Any, kind: StageImages.Kind): coil3.request.ImageRequest.Builder {
        val url = model as? String ?: return coil3.request.ImageRequest.Builder(context).data(model)
        return coil3.request.ImageRequest.Builder(context).data(StageImages.model(context, url, kind)).memoryCacheKey("${kind.suffix}|$url")
    }

    /** One game's banner or logo that no source had, asked again; what was found or picked stays. */
    internal fun forgetMisses(context: Context, rom: Rom, hero: Boolean, logo: Boolean) {
        val prefs = store(context)
        val key = keyOf(rom)
        val kinds = listOfNotNull(ArtKind.HERO.takeIf { hero }, ArtKind.LOGO.takeIf { logo })
            .filter { prefs.getString(URL_PREFIX + "${it.name}:$key", null) == "" }
        if (kinds.isEmpty()) return
        prefs.edit {
            for (kind in kinds) {
                remove(URL_PREFIX + "${kind.name}:$key")
                remove(MISS_PREFIX + "${kind.name}:$key")
                remove(INDEX_PREFIX + "${kind.name}:$key")
            }
        }
    }

    /** Ask again after another artwork source becomes available. */
    fun forgetMisses(context: Context) {
        val prefs = store(context)
        prefs.edit { prefs.all.keys.filter { it.startsWith(MISS_PREFIX) }.forEach { remove(it); remove(URL_PREFIX + it.removePrefix(MISS_PREFIX)) } }
        _revision.value++
    }

    /** A new index: the screens ask again, and only the games whose entry moved go back to the sources. */
    internal fun indexChanged() {
        memory.clear()
        _revision.value++
    }

    @Volatile
    private var migrated = false

    /**
     * Discard automatic picks saved under older stage language rules, keeping manual picks and placements.
     */
    private fun store(context: Context): android.content.SharedPreferences {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!migrated) synchronized(this) {
            if (!migrated && !prefs.getBoolean(RULES, false)) prefs.edit(commit = true) {
                prefs.all.keys.filter { it.startsWith(URL_PREFIX) || it.startsWith(MISS_PREFIX) || it.startsWith(INDEX_PREFIX) }.forEach { remove(it) }
                putBoolean(RULES, true)
            }
            retryOldArtworkMisses(prefs)
            migrated = true
        }
        return prefs
    }

    private const val PREFS = "game_art"
    private const val URL_PREFIX = "url:"
    private const val MISS_PREFIX = "miss:"
    private const val INDEX_PREFIX = "idx:"
    private const val PICK_PREFIX = "pick:"
    private const val PLACE_PREFIX = "pos:LOGO:"
    private const val MISS_TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val RULES = "stage_shared_index_v7"
    private const val WARM_PARALLEL = 3
    private const val DECODED_MAX = 200
    private const val HERO_W = 1600
    private const val HERO_H = 900
    private const val LOGO_W = 1000
    private const val LOGO_H = 500
}
