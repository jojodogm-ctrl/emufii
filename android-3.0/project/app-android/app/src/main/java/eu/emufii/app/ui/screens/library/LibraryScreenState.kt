package eu.emufii.app.ui.screens.library

import eu.emufii.app.library.PlayLog
import eu.emufii.app.library.GameOverrides
import eu.emufii.app.library.LastPlayed
import eu.emufii.app.library.LastPlayedHand
import eu.emufii.app.library.GameFolder
import eu.emufii.app.library.GameFolders
import eu.emufii.app.library.PileFronts
import eu.emufii.app.library.SortFacts
import eu.emufii.app.compat.CompatDb
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import eu.emufii.app.library.Console
import eu.emufii.app.library.GameTitles
import eu.emufii.app.library.LibraryLayout
import eu.emufii.app.library.LibrarySort
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.library.byConsole
import eu.emufii.app.library.placedOrder
import eu.emufii.app.library.rankIn
import eu.emufii.app.library.sortedFor
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.util.combineAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ConsoleCount(val console: Console, val count: Int)

private data class LibraryFilter(val hidden: Set<Console>, val hideBroken: Boolean, val compat: CompatDb, val order: List<Console>)

private class RowOrder(val sort: LibrarySort, val recentFirst: Int, val hand: LastPlayedHand, val rest: String) {
    fun lastPlayed(games: List<Rom>): List<Rom> = hand.sorted(games, Rom::preferenceKey, PlayLog::lastAt)
}

/** The home row: the games and apps opened last, then the [rest], every other game unless they are [of] one pile. */
private class HomeRow(val opening: List<ShelfEntry>, val rest: List<Rom>, val of: PileId? = null)

private class Shelved(val piles: List<Pile>, val rows: Map<PileId?, List<Rom>>, val folders: List<GameFolder>)

private class LibraryShelves(
    val source: List<Rom>,
    val shown: List<Rom>,
    val favorites: List<Rom>,
    val consoles: List<ConsoleCount>,
    val filter: LibraryFilter,
    val folders: List<GameFolder>,
    val fronts: Map<String, String>,
)

internal data class LibraryUiState(
    val folderUri: Uri? = null,
    val loading: Boolean = false,
    val games: List<Rom> = emptyList(),
    val row: List<ShelfEntry> = emptyList(),
    val opening: Int = 0,
    val rest: PileId? = null,
    /** Every game the filters let through, whatever the tab or the search. */
    val shown: List<Rom> = emptyList(),
    /** Consoles that have at least one shown game, in console order: the tabs. */
    val consoles: List<ConsoleCount> = emptyList(),
    /** The shelf's piles, whatever the tab or the search: the favourites, the consoles, the games played online, the player's folders. */
    val piles: List<Pile> = emptyList(),
    /** What each pile's row holds, for the page's shelves; the home row under no pile. */
    val rows: Map<PileId?, List<Rom>> = emptyMap(),
    val folders: List<GameFolder> = emptyList(),
    val total: Int = 0,
    val selected: Rom? = null,
    val tab: LibraryTab = LibraryTab.All,
    /** The console of the open tab; null on All games and on the favourites. */
    val openConsole: Console? = null,
    /** Favourite games among the shown ones: the favourites' tab is there from the first. */
    val favorites: Int = 0,
    /** The player's order of the tabs, as stored: read through [tabEntries]. */
    val tabOrder: List<String> = emptyList(),
    val searchOpen: Boolean = false,
    val query: String = "",
    /** The search text as its field shows it: ahead of [query], which waits for the list to be filtered. */
    val typed: String = "",
    val menuFor: Rom? = null,
    val pickIconFor: Rom? = null,
    val renameFor: Rom? = null,
    val hideFor: Rom? = null,
    val sort: LibrarySort = LibrarySort.CONSOLE,
    val layout: LibraryLayout = LibraryLayout.GRID,
    val hiddenConsoles: Set<Console> = emptySet(),
    val artworkKey: String = "",
    val revision: Int = 0,
) {
    val hasEntries get() = total > 0
}

internal class LibraryScreenState(
    private val context: Context,
    private val repo: RomsRepository,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    initialSearchOpen: Boolean = false,
    initialQuery: String = "",
    initialConsole: Console? = null,
    initialFavorites: Boolean = false,
    initialAdding: Boolean = false,
    initialPile: PileId? = null,
) {
    val adding = mutableStateOf(initialAdding)

    private val _folderUri = MutableStateFlow(repo.savedFolderUri())
    private val _roms = MutableStateFlow<List<Rom>?>(null)
    val roms = _roms.asStateFlow()
    private val _scannedRoms = MutableStateFlow(emptyList<Rom>())
    val scannedRoms = _scannedRoms.asStateFlow()
    private val _loading = MutableStateFlow(repo.hasSources())
    private val _selected = MutableStateFlow<Rom?>(null)
    private val _tab = MutableStateFlow(
        initialPile?.let(LibraryTab::of) ?: if (initialFavorites) LibraryTab.Favorites else LibraryTab(initialConsole)
    )
    /** The library chosen again while it is in front: its screen goes back to the games, and clears this. */
    var homeAsked by mutableStateOf(false)
    private val _searchOpen = MutableStateFlow(initialSearchOpen)
    private val _query = MutableStateFlow(initialQuery)
    var typed by mutableStateOf(initialQuery)
        private set
    private val _menuFor = MutableStateFlow<Rom?>(null)
    private val _pickIconFor = MutableStateFlow<Rom?>(null)
    private val _renameFor = MutableStateFlow<Rom?>(null)
    private val _hideFor = MutableStateFlow<Rom?>(null)
    private val _revision = MutableStateFlow(0)
    private val _compat = MutableStateFlow(CompatDb.EMPTY)
    private val romNames = eu.emufii.app.library.RomNames(context)

    fun setCompat(db: CompatDb) {
        _compat.value = db
    }

    private val filters = combine(
        settings.hiddenConsoles, settings.hideIncompatible, _compat, settings.consoleOrder, ::LibraryFilter,
    )

    private val shelves = combine(_roms.filterNotNull(), filters, GameOverrides.revision, GameFolders.folders, PileFronts.fronts) { roms, filter, _, folders, fronts ->
        val shown = if (filter.hidden.isEmpty() && !filter.hideBroken) roms else roms.filter { rom ->
            rom.console !in filter.hidden && !(filter.hideBroken && filter.compat.isBroken(rom))
        }
        val consoles = shown.groupingBy { it.console }.eachCount().entries
            .sortedBy { it.key.rankIn(filter.order) }.map { ConsoleCount(it.key, it.value) }
        LibraryShelves(roms, shown, shown.filter(GameOverrides::isFavorite), consoles, filter, folders, fronts)
    }

    private val sortOrder = combine(settings.librarySort, settings.recentFirst, LastPlayed.hand, settings.rowRest, PlayLog.revision) { sort, recent, hand, rest, _ ->
        RowOrder(sort, recent, hand, rest)
    }
    private val recentApps = combine(AppRecents.last, settings.recentApps) { apps, among -> if (among) apps else emptyList() }

    private fun LibraryShelves.folder(pile: PileId.Folder): GameFolder? = folders.firstOrNull { it.id == pile.id }

    /** What a pile holds among the shown games; the home row, with no pile, holds them all. */
    private fun LibraryShelves.gamesOf(pile: PileId?): List<Rom> = when (pile) {
        null -> shown
        PileId.Favorites -> favorites
        PileId.Online -> shown.filter(filter.compat::playsOnline)
        is PileId.OfConsole -> shown.filter { it.console == pile.console }
        is PileId.Folder -> {
            val held = folder(pile)?.games.orEmpty().toHashSet()
            if (held.isEmpty()) emptyList() else shown.filter { it.preferenceKey in held }
        }
    }

    private fun LibraryShelves.sorted(pile: PileId?, order: RowOrder): List<Rom> {
        val held = gamesOf(pile)
        return when (order.sort) {
            LibrarySort.CONSOLE -> held.byConsole(filter.order).flatMap { it.second }
            LibrarySort.MANUAL -> {
                val manual = GameOverrides.manualOrder().withIndex().associate { (i, key) -> key to i }
                held.sortedFor(order.sort, SortFacts(manualIndex = { manual[it.preferenceKey] ?: Int.MAX_VALUE }))
            }
            LibrarySort.PLAYED -> held.sortedFor(LibrarySort.NAME).let { games -> startingOn(order.lastPlayed(games), games, Rom::libraryKey) }
            else -> held.sortedFor(order.sort, SortFacts(playTotal = PlayLog::totalMs))
        }
    }

    private fun LibraryShelves.home(order: RowOrder, apps: List<ShelfEntry.App>): HomeRow {
        val games = sorted(null, order)
        val opened = order.hand.sorted(games.map(ShelfEntry::Game) + apps, ShelfEntry::place, ShelfEntry::lastAt)
        val opening = openingRow(opened, order.recentFirst, { it.rom != null }) { order.hand.placed(it.place, it.lastAt) }
        val taken = opening.mapNotNullTo(HashSet()) { it.rom?.libraryKey }
        val pile = PileId.of(order.rest)?.takeIf { it !is PileId.Folder || folder(it) != null }
        val rest = when {
            pile != null -> sorted(pile, order)
            order.rest == RowRest.NOTHING && opening.isNotEmpty() -> emptyList()
            else -> games
        }
        return HomeRow(opening, rest.filter { it.libraryKey !in taken }, pile)
    }

    private fun LibraryShelves.stand(pile: PileId, order: RowOrder): PileGames {
        val games = sorted(pile, order)
        val front = if (pile is PileId.Folder) folder(pile)?.front else fronts[pile.token]
        return PileGames(pile, games, front?.let(games::pinned))
    }

    /**
     * The tabs' piles in the player's order, then the games played online, then the player's folders. With Emufii's
     * online turned off there is no online pile.
     */
    private val piles = combine(shelves, sortOrder, settings.tabOrder, eu.emufii.app.settings.EmufiiOnline.enabled) { shelf, rowOrder, order, online ->
        val tabs = tabEntries(shelf.consoles, shelf.shown.size, shelf.favorites.size, order).mapNotNull { it.tab.pile }
        val ids = tabs + listOfNotNull(PileId.Online.takeIf { online }) + shelf.folders.map { PileId.Folder(it.id) }
        val stood = ids.map { shelf.stand(it, rowOrder) }
        val rows = HashMap<PileId?, List<Rom>>(stood.size + 1)
        stood.forEach { rows[it.id] = it.games }
        rows[null] = shelf.sorted(null, rowOrder).let { games -> startingOn(rowOrder.lastPlayed(games).take(rowOrder.recentFirst), games, Rom::libraryKey) }
        Shelved(shelfPiles(stood), rows, shelf.folders)
    }.flowOn(Dispatchers.Default)

    private val rows = combine(shelves, _tab, _query, sortOrder, recentApps) { shelf, tab, query, rowOrder, apps ->
        val needle = query.trim()
        val home = when {
            needle.isNotEmpty() -> HomeRow(emptyList(), eu.emufii.app.library.GameSearch.find(shelf.source, needle))
            tab.pile != null -> HomeRow(emptyList(), shelf.sorted(tab.pile, rowOrder))
            else -> shelf.home(rowOrder, apps)
        }
        shelf.source to LibraryUiState(
            games = home.opening.mapNotNull { it.rom } + home.rest,
            row = home.opening + home.rest.map(ShelfEntry::Game),
            opening = home.opening.size,
            rest = home.of,
            shown = shelf.shown,
            consoles = shelf.consoles,
            total = shelf.shown.size,
            tab = tab,
            openConsole = tab.console,
            favorites = shelf.favorites.size,
            query = query,
            sort = rowOrder.sort,
            hiddenConsoles = shelf.filter.hidden,
        )
    }.flowOn(Dispatchers.Default)
    private val library = combine(rows, piles) { (source, state), shelved ->
        source to state.copy(piles = shelved.piles, rows = shelved.rows, folders = shelved.folders)
    }

    val uiState: StateFlow<LibraryUiState> = combineAll(
        library, _folderUri, _loading, _selected, _searchOpen, _menuFor, _pickIconFor, _renameFor, _hideFor,
        settings.libraryLayout, settings.steamGridDbKey, settings.tabOrder, _revision,
    ) { (source, rows), folderUri, loading, selected, searchOpen, menuFor, pickIconFor, renameFor, hideFor,
        layout, artworkKey, tabOrder, revision ->
        if (!loading && source.isNotEmpty() && source === _roms.value) {
            val gone = rows.openConsole != null && rows.consoles.none { it.console == rows.openConsole } ||
                rows.tab.favorites && rows.favorites == 0 ||
                rows.tab.shelved != null && rows.piles.none { it.id == rows.tab.shelved }
            if (gone) _tab.compareAndSet(rows.tab, LibraryTab.All)
        }
        rows.copy(
            folderUri = folderUri,
            loading = loading,
            selected = selected,
            searchOpen = searchOpen,
            menuFor = menuFor,
            pickIconFor = pickIconFor,
            renameFor = renameFor,
            hideFor = hideFor,
            layout = layout,
            artworkKey = artworkKey,
            tabOrder = tabOrder,
            revision = revision,
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = LibraryUiState(
            folderUri = _folderUri.value,
            loading = _loading.value,
            tab = _tab.value,
            openConsole = _tab.value.console,
            searchOpen = _searchOpen.value,
            query = _query.value,
        ),
    )

    init {
        scope.launch {
            combine(_folderUri, _revision) { _, _ -> repo.hasSources() }.collect { hasSources ->
                if (hasSources) {
                    _loading.value = true
                    val scanned = withContext(Dispatchers.IO) { repo.scan() }
                    _scannedRoms.value = scanned
                    _roms.value = withContext(Dispatchers.IO) { entries(eu.emufii.app.ds.DsEdition.libraryEntries(context, repo.editionSources())) }
                    _loading.value = false
                    if (GameTitles.refresh(context, scanned)) regroup()
                } else {
                    _roms.value = emptyList()
                    _scannedRoms.value = emptyList()
                    _loading.value = false
                }
            }
        }

        // A file read and found to be a hack takes its own name and leaves its game's group.
        scope.launch {
            eu.emufii.app.library.DumpCheck.revision.collect { if (it > 0 && !_roms.value.isNullOrEmpty()) regroup() }
        }
    }

    fun open(rom: Rom) {
        _selected.value = rom
    }

    fun showTab(tab: LibraryTab) {
        _tab.value = tab
    }

    fun orderTabs(order: List<LibraryTab>) = settings.setTabOrder(order.map { it.token })

    fun resetTabOrder() = settings.resetTabOrder()

    fun openSearch() {
        _searchOpen.value = true
    }

    fun closeSearch() {
        _searchOpen.value = false
        onQuery("")
    }

    fun onQuery(query: String) {
        typed = query
        _query.value = query
    }

    fun openMenu(rom: Rom?) {
        _menuFor.value = rom
    }

    fun pickIcon(rom: Rom?) {
        _pickIconFor.value = rom
    }

    fun rename(rom: Rom?) {
        _renameFor.value = rom
    }

    fun hide(rom: Rom?) {
        _hideFor.value = rom
    }

    /** The entries again from the scanned files, without a scan: a version chosen, a hack found. */
    fun regroup() {
        scope.launch {
            _roms.value = withContext(Dispatchers.IO) { entries(eu.emufii.app.ds.DsEdition.libraryEntries(context, repo.editionSources())) }
        }
    }

    /**
     * The library's entries from its files: the dumps of one game collapse into one, which keeps the settings the
     * player gave any of them and the name given to the game. Blocking, no I/O beyond the settings.
     */
    private fun entries(files: List<Rom>): List<Rom> {
        val grouped = eu.emufii.app.library.DumpGroups.collapse(files, GameOverrides::version, eu.emufii.app.library.NewGames::isNew)
        return grouped.map { entry ->
            if (entry.versions.isEmpty()) return@map entry
            val group = eu.emufii.app.library.DumpGroups.key(entry) ?: return@map entry
            if (GameOverrides.version(group) == null) GameOverrides.setVersion(group, entry.uri.toString())
            for (dump in entry.versions) eu.emufii.app.library.DumpGroups.adopt(context, entry.console, dump.preferenceKey, entry.preferenceKey, names = true, hidden = false)
            romNames.apply(entry)
        }
    }

    suspend fun addFile(uri: Uri): Rom? {
        val rom = withContext(Dispatchers.IO) { repo.addFile(uri) } ?: return null
        _loading.value = true
        refresh()
        return rom
    }

    /** [rom] set down by hand between two games of the row: the order on show becomes the player's own. */
    fun place(rom: Rom, after: Rom?, before: Rom?) {
        scope.launch(Dispatchers.Default) {
            val shown = shelves.first().sorted(null, sortOrder.first()).map { it.preferenceKey }
            GameOverrides.setManualOrder(placedOrder(shown, GameOverrides.manualOrder(), rom.preferenceKey, after?.preferenceKey, before?.preferenceKey))
            settings.setLibrarySort(LibrarySort.MANUAL)
        }
    }

    fun refresh() {
        _folderUri.value = repo.savedFolderUri()
        _revision.value += 1
    }

    companion object {
        private const val KEY_ADDING = "libAdding"
        private const val KEY_SEARCH_OPEN = "libSearchOpen"
        private const val KEY_QUERY = "libQuery"
        private const val KEY_CONSOLE = "libConsole"
        private const val KEY_FAVORITES = "libFavorites"
        private const val KEY_PILE = "libPile"

        fun saver(
            context: Context,
            repo: RomsRepository,
            settings: SettingsStore,
            scope: CoroutineScope,
        ): Saver<LibraryScreenState, Bundle> = Saver(
            save = { state ->
                Bundle().apply {
                    putBoolean(KEY_SEARCH_OPEN, state.uiState.value.searchOpen)
                    putString(KEY_QUERY, state.uiState.value.query)
                    state.uiState.value.openConsole?.let { putString(KEY_CONSOLE, it.name) }
                    putBoolean(KEY_FAVORITES, state.uiState.value.tab.favorites)
                    state.uiState.value.tab.shelved?.let { putString(KEY_PILE, it.token) }
                    putBoolean(KEY_ADDING, state.adding.value)
                }
            },
            restore = { bundle ->
                LibraryScreenState(
                    context = context,
                    repo = repo,
                    settings = settings,
                    scope = scope,
                    initialSearchOpen = bundle.getBoolean(KEY_SEARCH_OPEN, false),
                    initialQuery = bundle.getString(KEY_QUERY, "") ?: "",
                    initialConsole = bundle.getString(KEY_CONSOLE)
                        ?.let { name -> Console.entries.firstOrNull { it.name == name } },
                    initialFavorites = bundle.getBoolean(KEY_FAVORITES, false),
                    initialAdding = bundle.getBoolean(KEY_ADDING),
                    initialPile = bundle.getString(KEY_PILE)?.let(PileId::of),
                )
            },
        )
    }
}

@Composable
internal fun rememberLibraryScreenState(revision: Int): LibraryScreenState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { RomsRepository.get(context) }
    val settings = remember(context) { SettingsStore.get(context) }
    val state = rememberSaveable(
        saver = LibraryScreenState.saver(context, repo, settings, scope),
    ) {
        LibraryScreenState(
            context = context,
            repo = repo,
            settings = settings,
            scope = scope,
        )
    }
    val source = revision to LocalConfiguration.current.locales[0].language
    val lastSource = remember(state) { mutableStateOf(source) }
    LaunchedEffect(state, source) {
        if (source != lastSource.value) {
            lastSource.value = source
            state.refresh()
        }
    }
    return state
}
