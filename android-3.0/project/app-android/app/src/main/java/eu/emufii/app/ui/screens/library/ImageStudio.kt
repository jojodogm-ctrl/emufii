package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.artwork.ArtPreview
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.GameArt
import eu.emufii.app.artwork.LaunchBoxDb
import eu.emufii.app.artwork.LogoPlacement
import eu.emufii.app.artwork.SteamGridDb
import eu.emufii.app.ui.components.steamGridDbErrorMessage
import eu.emufii.app.artwork.rememberHeroArt
import eu.emufii.app.artwork.rememberTileArt
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.SkeletonSheen
import eu.emufii.app.ui.components.drawImageGlyph
import eu.emufii.app.ui.components.horizontalScrollFade
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.components.skeleton
import eu.emufii.app.ui.components.skeletonStage
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavAxis
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavGroup
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.windowRect
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.screens.settings.drawSettingGlyph
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class StudioTab(val label: Int) {
    Game(R.string.studio_tab_game),
    Cover(R.string.studio_tab_cover),
    Spine(R.string.studio_tab_spine),
    Banner(R.string.studio_tab_banner),
    Logo(R.string.studio_tab_logo),
    Place(R.string.studio_tab_place),
    Box(R.string.studio_tab_box),
}

/** LB and RB turn the studio's tabs: on two screens the library holds the keys and hands them over here. */
internal class StudioTabs {
    var turn: (Int) -> Unit = {}

    /** Kept while the search face is up: the game, its tab and the name its images are searched under. */
    var game: String? = null
    var tab by mutableStateOf(StudioTab.Game)
    var term: String? = null

    fun open(rom: Rom) {
        val key = rom.libraryKey
        if (game != key) term = null
        game = key
        tab = StudioTab.Game
    }

    fun searched(text: String) {
        term = text.trim().ifEmpty { null }
    }
}

private enum class Source(val label: String) { SGDB("SteamGridDB"), LAUNCHBOX("LaunchBox") }

@Composable
internal fun ColumnScope.EditStudio(
    rom: Rom, enabled: Boolean, tabs: StudioTabs, onSearch: () -> Unit, game: @Composable (Boolean) -> Unit,
) {
    val key = GameArt.keyOf(rom)
    if (tabs.game != rom.libraryKey) tabs.open(rom)
    val term = tabs.term
    val tab = tabs.tab
    val body = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val turnTo: (StudioTab) -> Unit = { next ->
        if (next != tabs.tab) {
            // Only a cursor inside the leaving tab follows to the new one: on the tabs row it stays where it is.
            val at = Nav.current?.bounds()?.center
            val inside = body[0]?.windowRect()
            if (at != null && inside != null && inside.contains(at)) Nav.land()
            tabs.tab = next
        }
    }
    tabs.turn = { step -> turnTo(StudioTab.entries[(tabs.tab.ordinal + step + StudioTab.entries.size) % StudioTab.entries.size]) }
    val place = remember(rom) { PlaceOwner() }
    val context = LocalContext.current
    val settings = remember(context) { eu.emufii.app.settings.SettingsStore.get(context) }
    val apiKey by settings.steamGridDbKey.collectAsStateWithLifecycle()
    val sources = remember(apiKey) {
        listOfNotNull(Source.SGDB.takeIf { apiKey.isNotBlank() }, Source.LAUNCHBOX.takeIf { LaunchBoxDb.ready })
    }
    val search = remember(rom, sources, apiKey, term) { StudioSearch(sources) }
    val picking = tab == StudioTab.Cover || tab == StudioTab.Banner || tab == StudioTab.Logo
    LaunchedEffect(search, apiKey, search.source, picking) {
        if (picking && search.source == Source.SGDB && search.games == null) {
            search.error = null
            try {
                search.games = SteamGridDb.searchGames(term?.let(::listOf) ?: rom.artworkTitles, apiKey)
            } catch (error: java.io.IOException) {
                search.error = steamGridDbErrorMessage(error)
            }
        }
    }
    DisposableEffect(key) {
        ArtPreview.key = key
        onDispose { ArtPreview.clear() }
    }
    LaunchedEffect(tab) {
        ArtPreview.cover = null
        ArtPreview.hero = null
        ArtPreview.logo = null
        ArtPreview.placement = null
    }

    NavGroup(contain = NavAxis.Both) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(stringResource(R.string.card_tile_edit), fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
            Box(Modifier.size(3.dp).clip(CircleShape).background(themeColor("library.image-studio.background", 0xFF6F6884)))
            Text(rom.displayName, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        StudioTabBar(tab, enabled, turnTo)
        CardBody(enabled, contain = null) {
            val parent = LocalNavHold.current
            val shift = with(LocalDensity.current) { TAB_SHIFT.roundToPx() }
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    ((slideInHorizontally(tween(TAB_SWAP_MS, easing = SizeEase)) { dir * shift } + fadeIn(tween(TAB_IN_MS, delayMillis = TAB_OUT_MS / 2))) togetherWith
                        (slideOutHorizontally(tween(TAB_SWAP_MS, easing = SizeEase)) { -dir * shift } + fadeOut(tween(TAB_OUT_MS))))
                        .using(SizeTransform(clip = false) { _, _ -> tween(SIZE_MS, easing = SizeEase) })
                },
                contentAlignment = Alignment.TopStart,
                label = "studio-tab",
                modifier = Modifier.fillMaxWidth().padding(top = eu.emufii.app.ui.nav.RING_ROOM)
                    .onGloballyPositioned { body[0] = it },
            ) { t ->
                val swap = transition
                val leaving = rememberUpdatedState(t != tab)
                val hold = remember { derivedStateOf { parent?.value == true || swap.isRunning || leaving.value } }
                CompositionLocalProvider(LocalNavHold provides hold) {
                    val live = t == tab
                    when (t) {
                        StudioTab.Game -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BODY_GAP)) { game(enabled && live) }
                        StudioTab.Place -> PlaceTab(rom, enabled && live, place)
                        StudioTab.Spine -> SpineTab(rom, enabled && live)
                        StudioTab.Box -> BoxTab(rom, enabled && live, onCover = { turnTo(StudioTab.Cover) })
                        StudioTab.Cover, StudioTab.Banner, StudioTab.Logo ->
                            PickTab(rom, t, enabled && live, live, search, apiKey, sources, term, onSearch)
                    }
                }
            }
        }
    }
    androidx.compose.foundation.layout.Spacer(Modifier.height(2.dp))
    val placing = tab == StudioTab.Place && place.focused
    when {
        placing && place.adjusting -> PopupFooter(
            PAD_ARROWS to stringResource(R.string.studio_place_move),
            "A B" to stringResource(R.string.studio_place_done),
        )
        placing -> PopupFooter(
            "A" to stringResource(R.string.studio_place_adjust),
            "LB RB" to stringResource(R.string.studio_tabs),
            "B" to stringResource(R.string.panel_hint_back),
        )
        else -> PopupFooter(
            "A" to stringResource(if (tab == StudioTab.Game || tab == StudioTab.Box) R.string.panel_hint_choose else R.string.studio_keep),
            "LB RB" to stringResource(R.string.studio_tabs),
            "B" to stringResource(R.string.panel_hint_back),
        )
    }
}

@Composable
private fun StudioTabBar(tab: StudioTab, enabled: Boolean, onTab: (StudioTab) -> Unit) {
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val scroll = rememberScrollState()
    val owner = remember { StudioGrid() }
    owner.count = StudioTab.entries.size
    owner.columns = owner.count
    owner.perPage = owner.count
    owner.onActivate = { onTab(StudioTab.entries[owner.selected]) }
    LaunchedEffect(tab) { owner.selected = tab.ordinal }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
            .navTarget(owner = owner, enabled = enabled, shape = shape, ringWidth = 3.dp, ringMax = 6.dp)
            .horizontalScrollFade(scroll) { 1f }
            .horizontalScroll(scroll).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        StudioTab.entries.forEach { t ->
            val on = t == tab
            val focused = owner.focused && owner.selected == t.ordinal
            val reveal = remember { BringIntoViewRequester() }
            LaunchedEffect(on, focused) { if (focused || on && !owner.focused) reveal.bringIntoView() }
            val chip by animateColorAsState(if (on) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f) else Color.Transparent, tween(TAB_SWAP_MS), label = "studio-tab-chip")
            val ink by animateColorAsState(if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, tween(TAB_SWAP_MS), label = "studio-tab-ink")
            Box(
                Modifier.height(TAB_HEIGHT).widthIn(min = 45.dp).navItem(owner, t.ordinal).bringIntoViewRequester(reveal)
                    .clip(RoundedCornerShape(8.dp)).background(chip)
                    .tap(enabled, role = Role.Tab) { onTab(t) }
                    .semantics { selected = on }.padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(t.label), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
            }
        }
    }
}

private class Candidate(val url: String, val thumb: String)

/** Held by the face, not the tab: each tab's content is rebuilt on every turn and would search again. */
private class StudioSearch(sources: List<Source>) {
    var source by mutableStateOf(sources.firstOrNull())
    var error by mutableStateOf<Int?>(null)
    var games by mutableStateOf<List<eu.emufii.app.artwork.SgdbGame>?>(null)
    var gameAt by mutableIntStateOf(0)
    // Lists kept per tab, source and game: going back to a tab shows it at once instead of loading it again.
    val lists = mutableStateMapOf<String, List<Candidate>>()
    // What the last answer filled, the grid's rows and the status line, held while the next search runs.
    var rows by mutableIntStateOf(WIDE_GRID.rows)
    var lined by mutableStateOf(false)
}

@Composable
private fun PickTab(rom: Rom, tab: StudioTab, enabled: Boolean, live: Boolean, search: StudioSearch, apiKey: String, sources: List<Source>, term: String?, onSearch: () -> Unit) {
    val context = LocalContext.current
    val source = search.source
    val games = search.games
    val gameAt = search.gameAt
    val game = games?.getOrNull(gameAt)
    val lists = search.lists
    val listKey = "${tab.name}|${source?.name}|${game?.id}"
    var imageError by remember(search, listKey) { mutableStateOf<Int?>(null) }
    LaunchedEffect(search, listKey, games) {
        if (lists.containsKey(listKey)) return@LaunchedEffect
        val found = when (source) {
            Source.SGDB -> game?.let { g ->
                try {
                    when (tab) {
                        StudioTab.Cover -> SteamGridDb.covers(g.id, apiKey)
                        StudioTab.Banner -> SteamGridDb.heroes(g.id, apiKey)
                        else -> SteamGridDb.logos(g.id, apiKey)
                    }.map { Candidate(it.url, it.thumb) }
                } catch (error: java.io.IOException) {
                    imageError = steamGridDbErrorMessage(error)
                    return@LaunchedEffect
                }
            } ?: if (games != null) emptyList() else null
            Source.LAUNCHBOX -> withContext(Dispatchers.IO) {
                (if (term != null) LaunchBoxDb.find(rom.console, term) else LaunchBoxDb.find(rom))?.let { g ->
                    val kinds = when (tab) {
                        StudioTab.Cover -> listOf(LaunchBoxDb.COVER, "Square", "Icon")
                        StudioTab.Banner -> listOf(LaunchBoxDb.HERO)
                        else -> listOf(LaunchBoxDb.LOGO)
                    }
                    kinds.flatMap { LaunchBoxDb.images(g, it) }.distinct().map { Candidate(it, it) }
                }.orEmpty()
            }
            null -> emptyList()
        }
        if (found != null) lists[listKey] = found
    }
    val list = lists[listKey]

    val storeRevision by ArtworkStore.revision.collectAsStateWithLifecycle()
    val artRevision by GameArt.revision.collectAsStateWithLifecycle()
    val store = remember(context) { ArtworkStore(context.applicationContext) }
    val chosen = remember(rom, tab, storeRevision, artRevision) {
        when (tab) {
            StudioTab.Cover -> store.chosenFor(rom)
            StudioTab.Banner -> GameArt.chosenHero(context, rom)
            else -> GameArt.chosenLogo(context, rom)
        }
    }
    val auto = remember(rom, tab, storeRevision, artRevision) {
        when (tab) {
            StudioTab.Cover -> store.cachedFor(rom)
            StudioTab.Banner -> GameArt.found(context, rom, hero = true)
            else -> GameArt.found(context, rom, hero = false)
        }
    }
    val keep: (String?) -> Unit = { url ->
        when (tab) {
            StudioTab.Cover -> if (url == null) store.clearChoice(rom) else store.choose(rom, url)
            StudioTab.Banner -> GameArt.chooseHero(context, rom, url)
            else -> GameArt.chooseLogo(context, rom, url)
        }
        if (url != chosen) discardStudioImage(context, chosen)
    }
    val shape = if (tab == StudioTab.Cover) COVER_GRID else WIDE_GRID
    val owner = remember { StudioGrid() }
    val importImage = rememberStudioImport {
        keep(it)
        owner.selected = 1
    }
    val items = remember(list, chosen) {
        val results = list.orEmpty()
        if (chosen == null || results.any { it.url == chosen }) results else listOf(Candidate(chosen, chosen)) + results
    }
    owner.count = items.size + 1
    owner.columns = shape.columns
    owner.perPage = shape.columns * shape.rows
    // A new list (another source, another name) may be shorter than where the cursor stood.
    LaunchedEffect(owner.count) { if (owner.selected >= owner.count) owner.selected = owner.count - 1 }
    owner.onActivate = {
        if (!importImage.busy) {
            if (owner.selected == 0) keep(null)
            else items.getOrNull(owner.selected - 1)?.let { keep(it.url) }
        }
    }
    LaunchedEffect(tab, owner.selected, owner.focused, items, auto, chosen, live) {
        // The leaving tab's list may still land during its fade: the stage keeps the new tab's preview.
        if (!live) return@LaunchedEffect
        val url = when (val i = owner.selected) {
            0 -> if (owner.focused) auto else chosen
            else -> items.getOrNull(i - 1)?.url
        }
        when (tab) {
            StudioTab.Cover -> ArtPreview.cover = url
            StudioTab.Banner -> ArtPreview.hero = url
            else -> ArtPreview.logo = url
        }
    }
    val hero by rememberHeroArt(rom)
    val tile by rememberTileArt(rom)
    val page = owner.selected / owner.perPage
    val first = page * owner.perPage
    val pages = (owner.count + owner.perPage - 1) / owner.perPage
    val problem = if (source == Source.SGDB) search.error ?: imageError else null
    val status = when {
        problem != null -> problem
        // Its cells shimmer while the search runs: a line saying so as well took the card to the screen's edges.
        list == null && source != null -> null
        items.isEmpty() && sources.isEmpty() -> R.string.studio_no_source
        items.isEmpty() -> R.string.studio_nothing
        else -> null
    }
    val sheen = rememberSkeletonSheen()
    val searching = list == null && source != null && problem == null
    val said = status ?: if (pages > 1) PAGES else NO_STATUS
    // The rows it fills and its status line, held while a search runs: the card eases to them once, when it answers,
    // instead of keeping a void, or growing on a tab turned to and shrinking back.
    val fitted = ((owner.count + shape.columns - 1) / shape.columns).coerceIn(1, shape.rows)
    val rows = if (searching) search.rows else fitted
    val lined = if (searching) search.lined else said != NO_STATUS
    LaunchedEffect(fitted, said, searching) {
        if (searching) return@LaunchedEffect
        search.rows = fitted
        search.lined = said != NO_STATUS
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BODY_GAP)) {
        CardLine(
            stringResource(if (tab == StudioTab.Cover) R.string.studio_import_cover else R.string.studio_import),
            { drawImageGlyph(it) }, importImage.open, enabled, blocked = importImage.busy,
        )
        Box(Modifier.fillMaxWidth().animateContentSize(tween(SIZE_MS, easing = SizeEase))) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .skeletonStage(sheen)
                    .navTarget(owner = owner, preferred = true, enabled = enabled, shape = RoundedCornerShape(PopupTokens.itemCorner), ringWidth = 3.dp, ringMax = 6.dp),
                verticalArrangement = Arrangement.spacedBy(CELL_GAP)
            ) {
                for (r in 0 until rows) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                        for (c in 0 until shape.columns) {
                            val i = first + r * shape.columns + c
                            Box(Modifier.weight(1f).aspectRatio(shape.ratio)) {
                                if (i < owner.count) {
                                    val url = when (i) {
                                        0 -> auto ?: if (tab == StudioTab.Cover) tile.model?.takeUnless { it == chosen } else null
                                        else -> items.getOrNull(i - 1)?.thumb
                                    }
                                    val inService = if (i == 0) chosen == null else items.getOrNull(i - 1)?.url == chosen
                                    Cell(
                                        index = i,
                                        owner = owner,
                                        sheen = sheen,
                                        model = url,
                                        logoOver = if (tab == StudioTab.Logo) hero else null,
                                        fit = tab == StudioTab.Logo,
                                        auto = i == 0,
                                        upload = false,
                                        inService = inService,
                                        onTap = {
                                            owner.selected = i
                                            owner.onActivate()
                                        }
                                    )
                                } else {
                                    // The search's cells, in their places, until it answers; those it does not fill fade.
                                    SearchCell(searching, sheen)
                                }
                            }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(lined, enter = fadeIn(tween(TAB_IN_MS)) + expandVertically(tween(SIZE_MS, easing = SizeEase)), exit = fadeOut(tween(TAB_OUT_MS)) + shrinkVertically(tween(SIZE_MS, easing = SizeEase))) {
        Box(Modifier.fillMaxWidth().height(STATUS_HEIGHT)) {
            Crossfade(said, animationSpec = tween(TAB_IN_MS), label = "studio-status") { shown ->
                Box(Modifier.fillMaxSize(), contentAlignment = if (shown == PAGES) Alignment.Center else Alignment.CenterStart) {
                    when (shown) {
                        PAGES -> StepDots(page, pages, small = false)
                        NO_STATUS -> Unit
                        else -> Text(
                            stringResource(shown),
                            fontSize = 11.5.sp,
                            lineHeight = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            // Two lines are a pixel over the slot at some canvas densities: held to it, the second was cut.
                            modifier = Modifier.padding(start = 4.dp).wrapContentHeight(unbounded = true)
                        )
                    }
                }
            }
        }
        }
        if (sources.size > 1) {
            val at = sources.indexOf(source).coerceAtLeast(0)
            CardLine(
                stringResource(R.string.studio_source),
                { drawImageGlyph(it) },
                { search.source = sources[(at + 1) % sources.size] },
                enabled,
                plain = true,
                cycle = CardCycle(source?.label.orEmpty(), at, sources.size) { step ->
                    Sfx.click()
                    search.source = sources[(at + step + sources.size) % sources.size]
                },
            )
        }
        if (Source.SGDB in sources) {
            val found = games.orEmpty()
            AnimatedVisibility(source == Source.SGDB && found.size > 1, enter = fadeIn(tween(TAB_IN_MS)) + expandVertically(tween(SIZE_MS, easing = SizeEase)), exit = fadeOut(tween(TAB_OUT_MS)) + shrinkVertically(tween(SIZE_MS, easing = SizeEase))) {
                if (found.isNotEmpty()) CardLine(
                    stringResource(R.string.studio_game),
                    { drawImageGlyph(it) },
                    { search.gameAt = (gameAt + 1) % found.size },
                    enabled,
                    plain = true,
                    cycle = CardCycle(found[gameAt.coerceIn(0, found.lastIndex)].name, gameAt, found.size.takeIf { it <= 6 } ?: 0) { step ->
                        Sfx.click()
                        search.gameAt = (gameAt + step + found.size) % found.size
                    },
                )
            }
        }
        if (sources.isNotEmpty()) CardLine(
            stringResource(R.string.studio_search),
            { drawSettingGlyph(SettingGlyph.Search, it) },
            onSearch,
            enabled,
            plain = true,
            value = term.orEmpty(),
        )
    }
}

private class GridShape(val columns: Int, val rows: Int, val ratio: Float)

private val COVER_GRID = GridShape(columns = 5, rows = 2, ratio = 1f)
private val WIDE_GRID = GridShape(columns = 3, rows = 2, ratio = 16f / 9f)

@Composable
private fun SearchCell(searching: Boolean, sheen: SkeletonSheen) {
    AnimatedVisibility(searching, enter = fadeIn(tween(TAB_IN_MS)), exit = fadeOut(tween(THUMB_IN_MS))) {
        Box(Modifier.fillMaxSize().skeleton(sheen, RoundedCornerShape(PopupTokens.itemCorner)))
    }
}

@Composable
internal fun Cell(
    index: Int,
    owner: StudioGrid,
    sheen: SkeletonSheen,
    model: Any?,
    logoOver: Any?,
    fit: Boolean,
    auto: Boolean,
    upload: Boolean,
    inService: Boolean,
    onTap: () -> Unit,
) {
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    Box(
        Modifier
            .fillMaxSize()
            .navItem(owner, index)
            .clip(shape)
            .background(wellInk())
            .tap(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onTap),
        contentAlignment = Alignment.Center
    ) {
        if (logoOver != null) AsyncImage(model = logoOver, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (upload) {
            Text(
                stringResource(R.string.studio_import),
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(4.dp)
            )
        } else if (model != null) {
            // Thumbnails come from SteamGridDB's CDN one by one: each cell holds its placeholder until its image is in.
            var painted by remember(model) { mutableStateOf(false) }
            var gone by remember(model) { mutableStateOf(false) }
            val veil = remember(model) { Animatable(1f) }
            LaunchedEffect(painted) {
                if (!painted) return@LaunchedEffect
                veil.animateTo(0f, tween(THUMB_IN_MS))
                gone = true
            }
            if (!gone) Box(Modifier.fillMaxSize().graphicsLayer { alpha = veil.value }.skeleton(sheen, shape))
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                onSuccess = { painted = true },
                onError = { painted = true },
                modifier = Modifier.fillMaxSize().padding(if (fit) 6.dp else 0.dp)
            )
        }
        if (auto) {
            Text(
                stringResource(R.string.studio_auto),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Black,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        if (inService) {
            // A drawn tick in its disc, the disc ringed so it reads over any art: the font's glyph sat off its centre.
            val disc = accentUi()
            val tick = onAccentUi()
            androidx.compose.foundation.Canvas(Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp)) {
                val r = size.minDimension / 2f
                drawCircle(Color.Black.copy(alpha = 0.35f), r)
                drawCircle(disc, r - 1.5.dp.toPx())
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(size.width * 0.29f, size.height * 0.52f)
                    lineTo(size.width * 0.44f, size.height * 0.66f)
                    lineTo(size.width * 0.72f, size.height * 0.37f)
                }
                drawPath(path, tick, style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
    }
}

/**
 * The logo anywhere on the stage, at any size: A on the preview hands the pad to the logo, a step at a time, until A
 * or B gives it back; a finger drags it there, Left and Right on the size line resize it. Each move is kept at once.
 */
@Composable
private fun PlaceTab(rom: Rom, enabled: Boolean, owner: PlaceOwner) {
    val context = LocalContext.current
    val revision by GameArt.revision.collectAsStateWithLifecycle()
    val kept = remember(revision) { GameArt.placement(context, rom) }
    // A finger's drag is tried on the stage as it goes and kept once lifted: a write per touch event was a write per frame.
    var dragged by remember { mutableStateOf<LogoPlacement?>(null) }
    val shown = dragged ?: kept
    LaunchedEffect(owner.focused, enabled) { if (!owner.focused || !enabled) owner.adjusting = false }
    owner.onMove = { dir ->
        val now = GameArt.placement(context, rom)
        val next = when (dir) {
            NavDir.Left -> now.copy(x = (now.x - PLACE_STEP).coerceAtLeast(-1f))
            NavDir.Right -> now.copy(x = (now.x + PLACE_STEP).coerceAtMost(1f))
            NavDir.Up -> now.copy(y = (now.y - PLACE_STEP).coerceAtLeast(-1f))
            NavDir.Down -> now.copy(y = (now.y + PLACE_STEP).coerceAtMost(1f))
        }
        if (next == now) false else {
            Sfx.tick()
            GameArt.choosePlacement(context, rom, next)
            true
        }
    }
    LaunchedEffect(shown) { ArtPreview.placement = shown }
    val hero by rememberHeroArt(rom)
    val logo by eu.emufii.app.artwork.rememberLogoArt(rom)
    // The preview under the Placement tab, at the right end of the tabs: Down from the tab lands on it.
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BODY_GAP)) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        // On a card narrower than the Thor's the preview gives way: the size line's label went down to one letter.
        val preview = if (maxWidth < PLACE_NARROW) 0.7f else 1.1f
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val steps = ((LogoPlacement.MAX_SCALE - LogoPlacement.MIN_SCALE) / LogoPlacement.SCALE_STEP).roundToInt() + 1
                val at = ((kept.scale - LogoPlacement.MIN_SCALE) / LogoPlacement.SCALE_STEP).roundToInt().coerceIn(0, steps - 1)
                val resize: (Int) -> Unit = { step ->
                    val next = LogoPlacement.MIN_SCALE + (at + step).coerceIn(0, steps - 1) * LogoPlacement.SCALE_STEP
                    GameArt.choosePlacement(context, rom, kept.copy(scale = (next * 100).roundToInt() / 100f))
                }
                CardLine(
                    stringResource(R.string.studio_size),
                    { drawImageGlyph(it) },
                    { resize(1) },
                    enabled,
                    plain = true,
                    cycle = CardCycle("${(kept.scale * 100).roundToInt()} %", at, steps.takeIf { it <= 6 } ?: 0) { step ->
                        Sfx.click()
                        resize(step)
                    },
                )
                CardLine(
                    stringResource(R.string.studio_centre),
                    { drawImageGlyph(it) },
                    { GameArt.choosePlacement(context, rom, LogoPlacement.CENTRE) },
                    enabled,
                    plain = true,
                )
            }
            androidx.compose.foundation.layout.BoxWithConstraints(
                Modifier
                    .weight(preview)
                    .aspectRatio(16f / 9f)
                    // Not preferred: reached from its tab, and a preferred stop on its way out held the landing back, the
                    // card's main face then came back with no cursor at all.
                    .navTarget(owner = owner, enabled = enabled, shape = RoundedCornerShape(PopupTokens.itemCorner), ringWidth = 3.dp, ringMax = 6.dp)
                    .navItem(owner, 0)
                    .clip(RoundedCornerShape(8.dp))
                    .background(wellInk())
            ) {
                val wellDpW = maxWidth
                val wellDpH = maxHeight
                val wellW = constraints.maxWidth.toFloat()
                val wellH = constraints.maxHeight.toFloat()
                fun at(position: androidx.compose.ui.geometry.Offset) = shown.copy(
                    x = (position.x / wellW * 2f - 1f).coerceIn(-1f, 1f),
                    y = (position.y / wellH * 2f - 1f).coerceIn(-1f, 1f),
                )
                hero?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), alpha = 0.55f) }
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(enabled) {
                            if (!enabled) return@pointerInput
                            detectTapGestures { GameArt.choosePlacement(context, rom, at(it)) }
                        }
                        .pointerInput(enabled) {
                            if (!enabled) return@pointerInput
                            detectDragGestures(
                                onDragStart = { dragged = at(it) },
                                onDragEnd = { dragged?.let { GameArt.choosePlacement(context, rom, it) }; dragged = null },
                                onDragCancel = { dragged = null },
                            ) { change, _ -> dragged = at(change.position) }
                        }
                        .padding(6.dp),
                    contentAlignment = shown.alignment()
                ) {
                    // The stage's own share of its space, scaled: the preview's logo is the stage's, small.
                    val markW = (wellDpW * LOGO_SHARE_W * shown.scale).coerceAtMost(wellDpW - 12.dp)
                    val markH = (wellDpH * LOGO_SHARE_H * shown.scale).coerceAtMost(wellDpH - 12.dp)
                    if (logo != null) AsyncImage(logo, null, contentScale = ContentScale.Fit, alignment = shown.alignment(), modifier = Modifier.size(markW, markH))
                    else Box(Modifier.size(markW, markH / 3f).clip(RoundedCornerShape(3.dp)).background(accentUi()))
                }
                androidx.compose.animation.AnimatedVisibility(
                    owner.adjusting,
                    enter = fadeIn(tween(TAB_OUT_MS)),
                    exit = fadeOut(tween(TAB_OUT_MS)),
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                ) {
                    Text(
                        PAD_ARROWS,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        color = onAccentUi(),
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(accentUi()).padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
        }
        Text(stringResource(R.string.studio_safe), fontSize = 11.5.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

/** The preview as one stop the cursor crosses like any other; A hands the pad to the logo, A or B gives it back. */
private class PlaceOwner : NavOwner() {
    var adjusting by mutableStateOf(false)
    var onMove: (NavDir) -> Boolean = { false }

    override fun move(dir: NavDir): Boolean {
        if (!adjusting) return false
        if (onMove(dir)) contentMoved()
        return true
    }

    override fun origin(): Rect? = itemRect(0)
    override val cursorKey: Any get() = 0

    override fun activate(): Boolean {
        adjusting = !adjusting
        return true
    }

    override fun back(): Boolean {
        if (!adjusting) return false
        adjusting = false
        return true
    }
}

private const val PLACE_STEP = 0.1f
private const val PAD_ARROWS = "▲▼◀▶"
// The single-screen stage gives the logo 56 % of its width and 80 % of the art's height; the preview is the whole screen.
private const val LOGO_SHARE_W = 0.4f
private const val LOGO_SHARE_H = 0.3f

/** A paged grid's cursor: the pad moves inside a page, its sides turn it. */
internal class StudioGrid : NavOwner() {
    var columns = 3
    var perPage = 6
    var count = 0
    var selected by mutableIntStateOf(0)
    var onActivate: () -> Unit = {}

    override fun move(dir: NavDir): Boolean {
        if (count == 0) return false
        val col = (selected % perPage) % columns
        val next = when (dir) {
            NavDir.Left -> if (col > 0 || selected % perPage == 0 && selected > 0) selected - 1 else return false
            NavDir.Right -> if (selected + 1 < count && (col < columns - 1 || (selected + 1) % perPage == 0)) selected + 1 else return false
            NavDir.Up -> if (selected % perPage >= columns) selected - columns else return false
            NavDir.Down -> if (selected % perPage < perPage - columns && selected + columns < count) selected + columns else return false
        }
        selected = next
        contentMoved()
        return true
    }

    override fun origin(): Rect? = itemRect(selected)
    override val cursorKey: Any get() = selected
    override fun activate(): Boolean {
        onActivate()
        return true
    }
}

private val TAB_HEIGHT = 30.dp
// The Thor's card leaves its rows 416 dp.
private val PLACE_NARROW = 412.dp
internal val CELL_GAP = 6.dp
internal val BODY_GAP = 5.dp
// Two lines of the status text, the longest of them (no source) wrapping once on the card's width.
private val STATUS_HEIGHT = 28.dp
private val TAB_SHIFT = 20.dp
private const val TAB_SWAP_MS = 240
// The card's own face resize, so a tab, a list or a line changing the height reads as the same motion.
private const val SIZE_MS = 220
private val SizeEase = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val TAB_IN_MS = 180
private const val THUMB_IN_MS = 220
private const val TAB_OUT_MS = 110
private const val PAGES = -1
private const val NO_STATUS = 0
