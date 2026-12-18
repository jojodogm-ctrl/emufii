package eu.emufii.app.artwork

import eu.emufii.app.appCatalogue

import android.content.Context
import androidx.core.content.edit
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Size
import eu.emufii.app.library.GameInfoStore
import eu.emufii.app.library.InfoField
import eu.emufii.app.library.Rom
import eu.emufii.app.library.compatKeys
import eu.emufii.app.library.gameScreenshots
import eu.emufii.app.meta.MetaCheck
import eu.emufii.app.settings.ArtSourceOrder
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.settings.ScrapeField
import eu.emufii.app.settings.ScrapeMode
import eu.emufii.app.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

enum class ScrapeTarget { LIBRARY, SELECTION, JINGLES }

data class ScrapeProgress(
    val done: Int,
    val total: Int,
    val withHero: Int,
    val finished: Boolean,
    val waitingForLaunchBox: Boolean = false,
    /** The games to do are still being counted: [total] says nothing yet. */
    val preparing: Boolean = false,
    val withJingles: Int? = null,
    val jingleErrors: Int = 0,
    val jinglePackFailed: Boolean = false,
    val target: ScrapeTarget = ScrapeTarget.LIBRARY,
    val withImages: Int = 0,
    val artworkErrors: Int = 0,
    val interrupted: Boolean = false,
    val currentGame: String? = null,
) {
    val incomplete get() = interrupted || artworkErrors > 0 || jingleErrors > 0 || jinglePackFailed
}

/**
 * One pass over the library, or over chosen games: icons, banners and logos from the sources in the player's
 * order, and the game's information from LaunchBox, everything kept on the device so browsing never waits on
 * the network. What the player chose or typed is never replaced. The games still to do are written down as the
 * pass goes, so one cut short (Emufii closed, killed for memory) picks up where it stopped.
 */
object LibraryScrape {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _progress = MutableStateFlow<ScrapeProgress?>(null)
    val progress: StateFlow<ScrapeProgress?> = _progress.asStateFlow()

    private val _results = MutableStateFlow<Map<ScrapeTarget, ScrapeProgress>>(emptyMap())
    val results = _results.asStateFlow()

    /** Games left by a pass that did not finish, by uri. */
    fun pending(context: Context): Set<String> = prefs(context).getStringSet(PENDING, null).orEmpty()

    @Volatile private var runId = 0

    val running: Boolean get() = _progress.value?.finished == false

    /** False when no source can answer: the order keeps only SteamGridDB and there is no key for it. */
    fun canRun(context: Context): Boolean {
        val settings = SettingsStore.get(context)
        val order = settings.artSources.value
        return order != ArtSourceOrder.SGDB_ONLY || settings.steamGridDbKey.value.isNotBlank() || IiDb.enabled(context)
    }

    fun start(context: Context, roms: List<Rom>, target: ScrapeTarget = ScrapeTarget.LIBRARY): Boolean {
        val app = context.applicationContext
        if (target != ScrapeTarget.JINGLES && !canRun(app)) return false
        if (running || roms.isEmpty()) return false
        prefs(app).edit {
            putStringSet(PENDING, roms.map { it.uri.toString() }.toSet())
            putString(TARGET, target.name)
            remove(JINGLES_ONLY)
        }
        run(app, roms, target, ++runId)
        return true
    }

    /** Picks up a pass that was cut short, over the games of [library] it had not reached. */
    fun resume(context: Context, library: List<Rom>): Boolean {
        val left = pending(context)
        val saved = prefs(context)
        val target = ScrapeTarget.entries.firstOrNull { it.name == saved.getString(TARGET, null) }
            ?: if (saved.getBoolean(JINGLES_ONLY, false)) ScrapeTarget.JINGLES else ScrapeTarget.LIBRARY
        return start(context, library.filter { it.uri.toString() in left }, target)
    }

    fun forgetPending(context: Context) = prefs(context).edit {
        remove(PENDING)
        remove(JINGLES_ONLY)
        remove(TARGET)
    }

    private fun run(app: Context, roms: List<Rom>, target: ScrapeTarget, id: Int) {
        val jinglesOnly = target == ScrapeTarget.JINGLES
        val settings = SettingsStore.get(app)
        val apiKey = settings.steamGridDbKey.value
        val mode = if (jinglesOnly) ScrapeMode.MISSING else settings.scrapeMode.value
        val requested = when {
            jinglesOnly -> setOf(ScrapeField.JINGLE)
            mode == ScrapeMode.ALL -> ScrapeField.entries.toSet()
            else -> settings.scrapeFields.value
        }
        val fields = requested.intersect(appCatalogue.scrapeFields) - ScrapeField.JINGLE
        val repository = Atmosphere.get(app).jingleSource.takeIf { ScrapeField.JINGLE in requested }
        val useLaunchBox = fields.isNotEmpty() && settings.artSources.value != ArtSourceOrder.SGDB_ONLY
        val store = ArtworkStore(app)
        val loader = SingletonImageLoader.get(app)
        val done = AtomicInteger()
        val heroes = AtomicInteger()
        val images = AtomicInteger()
        val artworkErrors = AtomicInteger()
        val jingles = AtomicInteger()
        val jingleErrors = AtomicInteger()
        val left = java.util.Collections.synchronizedSet(roms.map { it.uri.toString() }.toMutableSet())
        _progress.value = ScrapeProgress(0, 0, 0, finished = false, preparing = true, target = target)
        scope.launch {
            try {
                if (useLaunchBox && (!LaunchBoxDb.ready || !LaunchBoxDb.packagingReady)) {
                    _progress.value = ScrapeProgress(0, 0, 0, finished = false, waitingForLaunchBox = true, target = target)
                    LaunchBoxDb.update(app)
                    LaunchBoxDb.state.first { it is LaunchBoxState.Ready || it is LaunchBoxState.Failed }
                    _progress.value = ScrapeProgress(0, 0, 0, finished = false, preparing = true, target = target)
                }
                val pack = repository?.let { GameJingles.load(app, it, refresh = true) }
                val onlyMissing = mode == ScrapeMode.MISSING
                fun shouldScrapeJingle(rom: Rom) = repository != null &&
                    ((!onlyMissing && pack != null) || GameJingles.needsScrape(app, rom, pack))
                fun progress(done: Int, total: Int, finished: Boolean = false) = ScrapeProgress(
                    done, total, heroes.get(), finished,
                    withJingles = repository?.let { jingles.get() },
                    jingleErrors = jingleErrors.get(),
                    jinglePackFailed = !repository.isNullOrBlank() && pack == null,
                    target = target,
                    withImages = images.get(),
                    artworkErrors = artworkErrors.get(),
                )
                // "Only what is missing" is a pass over the games that lack something, and asks again for what an earlier
                // lookup did not find: a miss kept for a week would otherwise make the pass a no-op for exactly those games.
                val roms = if (!onlyMissing) roms else roms.filter { rom ->
                    shouldScrapeJingle(rom) || runCatching { lacking(app, rom, fields, useLaunchBox, store, loader) }.getOrDefault(true)
                }.onEach { rom ->
                    if (ScrapeField.ICON in fields) store.forgetMiss(rom)
                    GameArt.forgetMisses(app, rom, hero = ScrapeField.HERO in fields, logo = ScrapeField.LOGO in fields)
                }
                left.retainAll(roms.map { it.uri.toString() }.toSet())
                _progress.value = progress(0, roms.size)
                val gate = Semaphore(PARALLEL)
                roms.map { rom ->
                    async {
                        gate.withPermit {
                            if (repository != null && shouldScrapeJingle(rom)) {
                                val result = GameJingles.scrape(app, rom, repository, pack, onlyMissing)
                                if (result.saved) jingles.incrementAndGet()
                                if (result.failed) jingleErrors.incrementAndGet()
                            }
                            if (fields.isNotEmpty()) {
                                try {
                                    val outcome = one(app, rom, apiKey, mode, fields, useLaunchBox, store, loader)
                                    if (outcome.hero) heroes.incrementAndGet()
                                    if (outcome.image) images.incrementAndGet()
                                    if (outcome.failed) artworkErrors.incrementAndGet()
                                } catch (cancel: CancellationException) {
                                    throw cancel
                                } catch (_: Exception) {
                                    artworkErrors.incrementAndGet()
                                }
                            }
                            synchronized(left) {
                                left.remove(rom.uri.toString())
                                prefs(app).edit { putStringSet(PENDING, left.toSet()) }
                                _progress.value = progress(done.incrementAndGet(), roms.size)
                            }
                        }
                    }
                }.awaitAll()
                forgetPending(app)
                val result = progress(roms.size, roms.size, finished = true)
                _results.update { it + (target to result) }
                _progress.value = result
                delay(SHOW_DONE_MS)
                if (id == runId) _progress.compareAndSet(result, null)
            } catch (cancel: CancellationException) {
                if (id == runId) _progress.value = null
                throw cancel
            } catch (error: Exception) {
                android.util.Log.w("LibraryScrape", "Library scrape interrupted", error)
                val result = _progress.value?.copy(finished = true, interrupted = true)
                if (result != null) _results.update { it + (target to result) }
                _progress.value = null
            }
        }
    }

    private data class ArtworkOutcome(val hero: Boolean, val image: Boolean, val failed: Boolean)
    private suspend fun one(
        app: Context,
        rom: Rom,
        apiKey: String,
        mode: ScrapeMode,
        fields: Set<ScrapeField>,
        useLaunchBox: Boolean,
        store: ArtworkStore,
        loader: coil3.ImageLoader,
    ): ArtworkOutcome {
        val settings = SettingsStore.get(app)
        val lookupVersion = settings.steamGridDbLookupVersion(apiKey) ?: return ArtworkOutcome(false, false, false)
        // Redoing means asking the sources again; the player's picks are read before any of them.
        if (mode != ScrapeMode.MISSING) settings.withCurrentSteamGridDbVersion(lookupVersion) {
            if (ScrapeField.ICON in fields) store.forget(rom)
            if (ScrapeField.HERO in fields || ScrapeField.LOGO in fields) GameArt.forget(app, rom)
        }
        val icon = if (ScrapeField.ICON in fields) store.primaryTileIconUrl(rom, apiKey) ?: IiDb.tile(app, rom) else null
        val hero = if (ScrapeField.HERO in fields) GameArt.find(app, rom, hero = true, apiKey) else null
        val logo = if (ScrapeField.LOGO in fields) GameArt.find(app, rom, hero = false, apiKey) else null
        settings.withCurrentSteamGridDbVersion(lookupVersion) {
            if (hero != null) GameArt.memory["${ArtKind.HERO.name}|${GameArt.keyOf(rom)}"] = hero
            if (logo != null) GameArt.memory["${ArtKind.LOGO.name}|${GameArt.keyOf(rom)}"] = logo
        }

        val infoFields = fields.mapNotNull(::infoFieldOf).toSet()
        if (useLaunchBox && infoFields.isNotEmpty()) {
            LaunchBoxDb.find(rom)?.let { game ->
                GameInfoStore.fill(rom, LaunchBoxDb.info(game), infoFields, onlyMissing = mode == ScrapeMode.MISSING, force = false)
            }
        }
        val iiDbHero = if (hero == null && ScrapeField.HERO in fields) IiDb.media(app, rom, IiDb.Slot.BACKGROUND).firstOrNull() else null
        val iiDbLogo = if (logo == null && ScrapeField.LOGO in fields) IiDb.media(app, rom, IiDb.Slot.LOGO).firstOrNull() else null
        val shots = if (InfoField.SCREENSHOTS in infoFields && IiDb.enabled(app) && lacksScreenshots(app, rom)) {
            IiDb.media(app, rom, IiDb.Slot.SCREENSHOTS)
        } else emptyList()

        // Into Coil's disk cache: decoded small here, the screens decode at their own size.
        val requests = listOfNotNull(
            icon?.let { it to ICON_PX }, (hero ?: iiDbHero)?.let { it to HERO_PX }, (logo ?: iiDbLogo)?.let { it to LOGO_PX },
        ) + shots.map { it to SCREENSHOT_PX }
        val loaded = requests.map { (model, px) ->
            loader.execute(ImageRequest.Builder(app).data(model).size(Size(px, px)).build()) is SuccessResult
        }
        return ArtworkOutcome(
            hero = requests.indices.any { requests[it].second == HERO_PX && loaded[it] },
            image = loaded.any { it },
            failed = loaded.any { !it },
        )
    }

    /** Whether [rom] lacks one of [fields]: an image no lookup has found, or information LaunchBox holds and the game does not. */
    private suspend fun lacking(
        app: Context, rom: Rom, fields: Set<ScrapeField>, useLaunchBox: Boolean, store: ArtworkStore, loader: coil3.ImageLoader,
    ): Boolean {
        fun downloaded(slot: IiDb.Slot): Boolean {
            val urls = IiDb.freshMedia(app, rom, slot).let { if (slot == IiDb.Slot.SCREENSHOTS) it else it.take(1) }
            return urls.isNotEmpty() && urls.all { loader.diskCache?.openSnapshot(it)?.use { true } == true }
        }
        if (ScrapeField.ICON in fields && store.chosenFor(rom) == null && store.cachedFor(rom) == null &&
            PhysicalMediaArtwork.catalogueFronts(app, rom).none() && !downloaded(IiDb.Slot.TILE)
        ) return true
        if (ScrapeField.HERO in fields && GameArt.knownArt(app, rom, hero = true, includeIiDb = false) == null &&
            !downloaded(IiDb.Slot.BACKGROUND)
        ) return true
        if (ScrapeField.LOGO in fields && GameArt.knownArt(app, rom, hero = false, includeIiDb = false) == null &&
            !downloaded(IiDb.Slot.LOGO)
        ) return true
        if (ScrapeField.SCREENSHOTS in fields && IiDb.enabled(app) && lacksScreenshots(app, rom) &&
            !downloaded(IiDb.Slot.SCREENSHOTS)
        ) return true
        val infoFields = fields.mapNotNull(::infoFieldOf)
        if (!useLaunchBox || infoFields.isEmpty()) return false
        val kept = GameInfoStore.get(rom)
        if (infoFields.all { kept?.has(it) == true }) return false
        val found = LaunchBoxDb.find(rom)?.let(LaunchBoxDb::info) ?: return false
        return infoFields.any { found.has(it) && kept?.has(it) != true }
    }

    private suspend fun lacksScreenshots(app: Context, rom: Rom): Boolean {
        val kept = GameInfoStore.get(rom)
        if (InfoField.SCREENSHOTS in kept?.edited.orEmpty()) return false
        val primary = gameScreenshots(kept, MetaCheck.ready(app).metaFor(rom.compatKeys())?.screenshots.orEmpty())
        return primary.size < 3
    }

    private fun infoFieldOf(field: ScrapeField): InfoField? = when (field) {
        ScrapeField.DESCRIPTION -> InfoField.DESCRIPTION
        ScrapeField.GENRE -> InfoField.GENRE
        ScrapeField.RELEASED -> InfoField.RELEASED
        ScrapeField.DEVELOPER -> InfoField.DEVELOPER
        ScrapeField.PUBLISHER -> InfoField.PUBLISHER
        ScrapeField.SCREENSHOTS -> InfoField.SCREENSHOTS
        ScrapeField.VIDEO -> InfoField.VIDEO
        ScrapeField.ICON, ScrapeField.HERO, ScrapeField.LOGO, ScrapeField.JINGLE -> null
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val PREFS = "library_scrape"
    private const val PENDING = "pending"
    private const val JINGLES_ONLY = "jingles_only"
    private const val TARGET = "target"
    private const val PARALLEL = 3
    private const val ICON_PX = 360
    private const val HERO_PX = 640
    private const val LOGO_PX = 400
    private const val SCREENSHOT_PX = 600
    private const val SHOW_DONE_MS = 5000L
}
