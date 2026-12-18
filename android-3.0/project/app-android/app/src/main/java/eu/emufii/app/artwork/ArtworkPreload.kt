package eu.emufii.app.artwork

import android.content.Context
import androidx.compose.runtime.snapshotFlow
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.SuccessResult
import coil3.request.allowHardware
import eu.emufii.app.library.Rom
import eu.emufii.app.notify.AppForeground
import eu.emufii.app.secondscreen.PanelLent
import eu.emufii.app.settings.ArtSourceOrder
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.SplashGate
import eu.emufii.app.ui.screens.library.usesShelfIcon
import eu.emufii.app.wg.EmufiiWgManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

object ArtworkPreload {

    private val _progress = MutableStateFlow<Float?>(null)
    /** How far the splash's pass has gone, 0 to 1; null before it starts. */
    val progress: StateFlow<Float?> = _progress

    private val _stageDrawn = MutableStateFlow(false)
    /** The library's stage has drawn its first hero: the splash may lift without the art arriving in front of the player. */
    val stageDrawn: StateFlow<Boolean> = _stageDrawn

    fun stageShown() {
        mark("stage-hero")
        _stageDrawn.value = true
    }

    private val marked: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Milliseconds since the process started, logged once per [step]: `adb logcat -s ArtTiming`. */
    fun mark(step: String) {
        if (!marked.add(step)) return
        val ms = android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()
        android.util.Log.i("ArtTiming", "$step +$ms ms")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Before the first frame, from `EmufiiApplication`: the stage's reduced copies listed, and each tile's cover address
     * as the last launch resolved it, so a tile draws its cover at once instead of after the catalogue's scan.
     */
    fun restore(context: Context) {
        val app = context.applicationContext
        StageImages.list(app)
        val memo = File(app.filesDir, TILE_COVERS)
        runCatching {
            val (stamp, covers) = readTileCovers(memo.readText()) ?: return@runCatching
            val current = tileStamp(app)
            if (stamp.substringBeforeLast('|') != current.substringBeforeLast('|')) return@runCatching
            val apiKey = SettingsStore.get(app).steamGridDbKey.value
            val accepted = covers.filterValues { url ->
                (stamp == current || url.isNotEmpty() && CoverThumbs.saved(app, url)) &&
                    (apiKey.isNotBlank() || !SteamGridDb.isArtworkUrl(url)) && !MissingArtwork.contains(app, url)
            }
            if (stamp == current) remembered.putAll(accepted)
            accepted.forEach { (uri, url) -> if (url.isNotEmpty()) seedTileArt(android.net.Uri.parse(uri), url) }
        }
        // A pick changes a cover: the memo would show the old one first on the next launch.
        scope.launch { ArtworkStore.revision.drop(1).collect { remembered.clear(); memo.delete() } }
    }

    internal fun clearTileCache(context: Context) {
        remembered.clear()
        clearKnownTileArt()
        File(context.filesDir, TILE_COVERS).delete()
    }

    /** Each ROM's cover address as the last launch resolved it, "" for none; empty when that memo is stale. */
    private val remembered = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Holds while the pass moves: returns once [done], or after [stallMs] without any progress. A slow link takes
     * minutes to fill a library the first time; a fixed limit opened it half drawn, a stall only means offline.
     */
    suspend fun whileMoving(stallMs: Long, done: () -> Boolean) {
        var seen = progress.value
        var at = android.os.SystemClock.elapsedRealtime()
        while (!done()) {
            kotlinx.coroutines.delay(250)
            val now = progress.value
            if (now != seen) {
                seen = now
                at = android.os.SystemClock.elapsedRealtime()
            } else if (android.os.SystemClock.elapsedRealtime() - at > stallMs) return
        }
    }

    private val opening = MutableStateFlow<List<Rom>>(emptyList())

    internal fun openingShelf(games: List<Rom>, index: Int) {
        if (games.isNotEmpty()) opening.value = openingShelfWindow(games, index)
    }

    internal fun clearOpeningShelf() {
        opening.value = emptyList()
    }

    suspend fun prepare(context: Context, roms: List<Rom>, wholeLibrary: Boolean = true, onReady: (() -> Unit)? = null) = withContext(backgroundWork) { running.withLock {
        val app = context.applicationContext
        _progress.value = 0f
        mark("pass-start")
        StageImages.list(app)
        val first = gamesBeforeReveal(roms, wholeLibrary) {
            val uris = roms.mapTo(hashSetOf()) { it.uri }
            withTimeoutOrNull(OPENING_WAIT_MS) { opening.first { row -> row.isNotEmpty() && row.all { it.uri in uris } } }
        }
        val background = if (wholeLibrary) null else this@withContext
        val memo = prepareGames(app, first, background) { value ->
            _progress.update { maxOf(it ?: 0f, value) }
        }
        rememberPrepared(app, first)
        _progress.value = 1f
        mark("pass-done")
        onReady?.invoke()
        if (memo) artworkResult { warm(app, first) }
        if (first !== roms) {
            val keys = first.mapTo(mutableSetOf()) { it.libraryKey }
            val remaining = roms.filterNot { it.libraryKey in keys }
            if (remaining.isNotEmpty()) {
                if (prepareGames(app, remaining, this@withContext) {}) artworkResult { warm(app, remaining) }
                rememberPrepared(app, remaining)
            }
        }
    } }

    private suspend fun prepareGames(app: Context, roms: List<Rom>, wraps: CoroutineScope?, progress: (Float) -> Unit): Boolean {
        val share = Share()
        val memo = wraps != null && roms.isNotEmpty() && roms.all { remembered.containsKey(it.uri.toString()) }
        coroutineScope {
            val index = async { artworkResult { ArtDb.ensure(app) }.getOrDefault(false).also { mark("index") } }
            // Side by side, not one after the other: the first launch is bound by the network, and the heroes waiting
            // behind every cover left the link half idle.
            launch {
                index.await()
                artworkResult { library(app, roms) { share.stage = it; progress(share.total) } }
                mark("stage")
            }
            // The cases' faces come from the bundled catalogue, not from the tiles' covers: they no longer wait for them.
            launch {
                val cases = roms.filterNot { it.console.usesShelfIcon }
                artworkResult { eu.emufii.app.ui.screens.library.ShelfReleases.warm(app, cases) }
                mark("releases")
                artworkResult { eu.emufii.app.ui.screens.library.prefetchShelfFaces(app, cases, wraps) { share.faces = it; progress(share.total) } }
                mark("faces")
            }
            if (memo) artworkResult {
                CoverThumbs.warm(app, roms, { share.covers = it; progress(share.total) }) { rom -> remembered[rom.uri.toString()]?.ifEmpty { null } ?: rom.iconFile }
            } else artworkResult { warm(app, roms) { share.covers = it; progress(share.total) } }
            mark("covers")
        }
        return memo
    }

    /**
     * After the splash, for the games the library shows: a game added later gets its faces, hero and logo kept the
     * same way. Behind the splash's pass when that one outlived its wait, then it only checks.
     */
    suspend fun follow(context: Context, roms: List<Rom>) = withContext(backgroundWork) { running.withLock {
        val app = context.applicationContext
        // Never through a splash pass: no small cover for its case, no tone for the sky, only what the first frame
        // over it would decode on the spot.
        val matchingSource = preparedSource == preloadSource(app)
        val remaining = roms.filter { !matchingSource || it.libraryKey !in preparedGames }
        if (remaining.isEmpty()) return@withLock
        val fresh = remaining.filter { !matchingSource || !remembered.containsKey(it.uri.toString()) }
        coroutineScope {
            launch { artworkResult { library(app, remaining) } }
            launch {
                val cases = remaining.filterNot { it.console.usesShelfIcon }
                artworkResult { eu.emufii.app.ui.screens.library.ShelfReleases.warm(app, cases) }
                artworkResult { eu.emufii.app.ui.screens.library.prefetchShelfFaces(app, cases) }
            }
            if (fresh.isNotEmpty()) launch { artworkResult { warm(app, fresh) } }
        }
        rememberPrepared(app, remaining)
    } }

    /** The bar's three runs, weighted by what each usually costs on a first launch. */
    private class Share {
        @Volatile var covers = 0f
        @Volatile var faces = 0f
        @Volatile var stage = 0f
        val total get() = COVERS_SHARE * covers + FACES_SHARE * faces + (1f - COVERS_SHARE - FACES_SHARE) * stage
    }

    private val running = Mutex()
    private val backgroundWork get() = Dispatchers.IO + ArtworkPause(
        AppForeground.shown, EmufiiWgManager.state, snapshotFlow { SplashGate.pending || PanelLent.upperApp },
    )
    private val preparedGames = mutableSetOf<String>()
    private var preparedSource: Triple<ArtSourceOrder, String, Int>? = null

    private fun preloadSource(app: Context): Triple<ArtSourceOrder, String, Int> {
        val settings = SettingsStore.get(app)
        return Triple(settings.artSources.value, settings.steamGridDbKey.value, ArtworkStore.revision.value)
    }

    private suspend fun rememberPrepared(app: Context, roms: List<Rom>) {
        currentCoroutineContext().ensureActive()
        val source = preloadSource(app)
        if (preparedSource != source) preparedGames.clear()
        preparedSource = source
        roms.mapTo(preparedGames) { it.libraryKey }
    }

    /**
     * The whole library's heroes and logos, resolved once the index is there and kept reduced on the device, so no
     * game waits on the network or on a 10 MB PNG when the cursor reaches it.
     */
    private suspend fun library(app: Context, roms: List<Rom>, onProgress: (Float) -> Unit = {}) {
        if (roms.isEmpty()) return onProgress(1f)
        artworkResult { ArtDb.ensure(app) }
        val apiKey = SettingsStore.get(app).steamGridDbKey.value
        var done = 0
        onProgress(0f)
        roms.forEachArtwork(PARALLEL) { rom ->
            try {
                for (kind in StageImages.Kind.entries) {
                    currentCoroutineContext()[ArtworkPause]?.await()
                    val url = artworkResult { GameArt.find(app, rom, hero = kind == StageImages.Kind.HERO, apiKey) as? String }.getOrNull()
                    if (url != null) stage(app, url, kind)
                }
            } finally {
                onProgress(synchronized(roms) { ++done }.toFloat() / roms.size)
            }
        }
    }

    /**
     * Fetched and decoded by the stage's own request, then kept reduced; the original leaves the loader's cache, which
     * only the stage read it from. An animated image stays as it came. A server's refusal is remembered for a week;
     * offline, nothing is, so the next launch asks again.
     */
    private suspend fun stage(app: Context, url: String, kind: StageImages.Kind) {
        if (StageImages.has(app, url, kind)) return
        if (MissingArtwork.contains(app, url)) return
        val loader = SingletonImageLoader.get(app)
        val request = (if (kind == StageImages.Kind.HERO) GameArt.heroRequest(app, url) else GameArt.logoRequest(app, url)).newBuilder()
            .data(url).memoryCacheKey(null as String?).allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        val result = hosts.getOrPut(host) { Semaphore(PER_HOST) }.withPermit {
            currentCoroutineContext()[ArtworkPause]?.await()
            artworkResult { loader.execute(request) }.getOrNull()
        }
        when (result) {
            is SuccessResult -> {
                val image = result.image as? BitmapImage ?: return
                val kept = withContext(eu.emufii.app.ImageWork) { StageImages.keep(app, url, kind, image.bitmap) }
                if (kept) runCatching { loader.diskCache?.remove(url) }
            }
            else -> Unit
        }
    }

    suspend fun warm(context: Context, roms: List<Rom>, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        if (roms.isEmpty()) return@withContext onProgress(1f)
        val app = context.applicationContext
        val settings = SettingsStore.get(app)
        val apiKey = settings.steamGridDbKey.value
        val lookupVersion = settings.steamGridDbLookupVersion(apiKey) ?: return@withContext
        val store = ArtworkStore(app)
        // One pass over each console's catalogue for the whole library, before the tiles ask for their box one by one.
        artworkResult { PhysicalMediaCatalogue.prefetch(app, roms) }

        // Every tile knows its cover from its first frame, and holds it small until the sharp one is decoded. Several
        // at a time and counted: one after the other behind SteamGridDB's answers, 88 games took two minutes with the
        // bar standing still, and the splash gave up on them.
        val models = mutableMapOf<Rom, Any?>()
        var found = 0
        roms.forEachArtwork(ICON_PARALLEL) { rom ->
            val remote = artworkResult { store.iconUrl(rom, apiKey) }.getOrNull()
            val model = settings.withCurrentSteamGridDbVersion(lookupVersion) {
                remote?.also { keepTileArt(rom, it) }
            } ?: rom.iconFile
            val done = synchronized(models) {
                models[rom] = model
                ++found
            }
            onProgress(done * 0.5f / roms.size)
        }
        runCatching {
            settings.withCurrentSteamGridDbVersion(lookupVersion) {
                val memo = File(app.filesDir, TILE_COVERS)
                val tmp = File(memo.path + ".tmp")
                val covers = models.entries.associate { (rom, model) -> rom.uri.toString() to (model as? String).orEmpty() }
                tmp.writeText(writeTileCovers(tileStamp(app), remembered + covers))
                if (tmp.renameTo(memo)) remembered.putAll(covers) else tmp.delete()
            }
        }
        CoverThumbs.warm(app, roms, { onProgress(0.5f + it * 0.5f) }) { models[it] }
    }

    private fun tileStamp(app: Context) = PhysicalMediaCatalogue.cacheStamp(app, "covers-3")

    private val hosts = java.util.concurrent.ConcurrentHashMap<String, Semaphore>()

    private const val OPENING_WAIT_MS = 1_200L
    private const val PARALLEL = 6
    /** Two at a time to any one host, however many games are under way: a CDN or a fan site is not ours to flood. */
    private const val PER_HOST = 2
    private const val ICON_PARALLEL = 6
    private const val TILE_COVERS = "tile-covers.tsv"
    private const val COVERS_SHARE = 0.2f
    private const val FACES_SHARE = 0.4f
}

private const val OPENING_GAMES = 12

internal suspend fun <T> gamesBeforeReveal(games: List<T>, wholeLibrary: Boolean, opening: suspend () -> List<T>?): List<T> {
    if (wholeLibrary || games.size <= OPENING_GAMES) return games
    return opening() ?: openingShelfWindow(games, 0)
}

internal fun <T> openingShelfWindow(games: List<T>, index: Int): List<T> {
    val start = (index.coerceIn(0, games.size) - 4).coerceIn(0, (games.size - OPENING_GAMES).coerceAtLeast(0))
    return games.subList(start, (start + OPENING_GAMES).coerceAtMost(games.size)).toList()
}

/** A stamp line, then one tile per line: its ROM's address and its cover's, empty for a tile without one. */
internal fun writeTileCovers(stamp: String, covers: Map<String, String>): String = buildString {
    append(stamp).append('\n')
    for ((uri, url) in covers) {
        if (uri.any { it == '\t' || it == '\n' } || url.any { it == '\t' || it == '\n' }) continue
        append(uri).append('\t').append(url).append('\n')
    }
}

internal fun readTileCovers(text: String): Pair<String, Map<String, String>>? {
    val lines = text.lines()
    val stamp = lines.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
    return stamp to lines.drop(1).mapNotNull { line ->
        val parts = line.split('\t')
        val url = parts.getOrNull(1)?.takeUnless { it.startsWith("https://", ignoreCase = true) && !physicalHttpsUrl(it) }
        if (parts.size == 2 && parts[0].isNotEmpty() && url != null) parts[0] to url else null
    }.toMap()
}
