package eu.emufii.app.ui.screens.settings

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInParent
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.Beat
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.nav.rememberListNavOwner
import eu.emufii.app.ui.screens.library.CardLine
import eu.emufii.app.ui.screens.library.GameCardSheet
import eu.emufii.app.ui.screens.library.PopupHint
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.shadow
import eu.emufii.app.ui.sky.SkyButton
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.sky.SkyButtonKind
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.secondscreen.SecondScreen
import eu.emufii.app.theme.ThemePart
import eu.emufii.app.theme.ThemeShop
import eu.emufii.app.theme.ThemeStore
import eu.emufii.app.ui.PageArt
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.dual.DualPanel
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavBumpers
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.PopupFooter
import eu.emufii.app.ui.screens.library.RingFollowsScroll
import eu.emufii.app.ui.screens.library.ShelfRoom
import eu.emufii.app.ui.sky.LocalShellPadding
import eu.emufii.app.ui.components.scrollFade
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.PANEL_STATUS_CLEAR
import eu.emufii.app.ui.sky.MenuRoom
import eu.emufii.app.ui.sky.PanelStatusBox
import eu.emufii.app.ui.sky.railMargin
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.Teal
import eu.emufii.app.ui.theme.accentUi
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Asked for by the settings, which cannot change the app's page themselves. */
object ThemeShopNav {
    var requested by androidx.compose.runtime.mutableStateOf(false)
    var fromSettings = false
}

private class ShopShelf(val title: Int, val items: List<ThemeShop.Item>, val wide: Boolean)

private fun shelvesOf(items: List<ThemeShop.Item>, installed: Set<String>): List<ShopShelf> = listOf(
    // The lead and the two beside it: what the team features first, the most liked to fill the places left.
    ShopShelf(R.string.shop_tab_featured, items.sortedWith(compareByDescending<ThemeShop.Item> { it.featured }.thenByDescending { it.likes }).take(3), wide = true),
    ShopShelf(R.string.shop_tab_new, items.sortedByDescending { it.publishedAt }.take(SHELF_MAX), wide = false),
    ShopShelf(R.string.shop_tab_popular, items.sortedWith(compareByDescending<ThemeShop.Item> { it.likes }.thenByDescending { it.installs }).take(SHELF_MAX), wide = false),
    ShopShelf(R.string.shop_tab_installed, items.filter { it.id in installed }, wide = false),
).filter { it.items.isNotEmpty() }

/**
 * The community store: the featured theme as a banner with two more beside it, then a shelf each for the new, the
 * liked and the installed, every shelf holding its own cursor. One screen: A opens the theme's card, grown out of its tile. Two screens:
 * the card stays on the panel for the theme under the cursor, and A acts at once. Y likes, on both.
 */
@Composable
fun ThemeShopScreen(profileId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val shelf by ThemeShop.shelf.collectAsStateWithLifecycle()
    LaunchedEffect(profileId, LocalConfiguration.current.locales[0]) {
        SecondScreen.clear()
        ThemeShop.refresh(context)
    }
    NavBack(onBack = onBack)
    val maintenance = shelf as? ThemeShop.Shelf.Maintenance
    if (maintenance != null || shelf == ThemeShop.Shelf.Closed) {
        BackHandler(onBack = onBack)
        ShopMaintenance(maintenance?.message.orEmpty(), onBack, modifier)
        return
    }
    val activity = context as? Activity
    val moving = rememberAnimationsEnabled()
    val scope = rememberCoroutineScope()
    val likes by ThemeShop.liked.collectAsStateWithLifecycle()
    val liked = likes.forProfile(profileId)
    val busy by ThemeShop.busy.collectAsStateWithLifecycle()
    val installed by ThemeStore.installed.collectAsStateWithLifecycle()
    val dual = dualScreen()
    val ready = shelf as? ThemeShop.Shelf.Ready
    val installedById = installed.associateBy { it.id }
    val shelves = remember(ready?.items, installedById.keys) { ready?.items?.let { shelvesOf(it, installedById.keys) }.orEmpty() }
    val picks = remember { mutableStateMapOf<Int, Int>() }
    var focus by remember { mutableIntStateOf(0) }
    val current = shelves.getOrNull(focus.coerceAtMost((shelves.size - 1).coerceAtLeast(0)))
    val item = current?.let { it.items.getOrNull((picks[it.title] ?: 0).coerceAtMost(it.items.lastIndex)) }
    var open by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    // The card keeps the theme it opened on while it folds away, and follows that theme's likes and state meanwhile.
    var cardId by remember { mutableStateOf<String?>(null) }
    val carded = ready?.items?.firstOrNull { it.id == cardId }

    BackHandler(onBack = { if (open) open = false else onBack() })

    val stateOf = { it: ThemeShop.Item ->
        val local = installedById[it.id]
        when {
            local == null -> ShopState.Absent
            local.storeSha != null && local.storeSha != it.sha256 -> ShopState.Outdated
            else -> ShopState.Installed
        }
    }
    val installedText = stringResource(R.string.themes_installed)
    val updatedText = stringResource(R.string.themes_updated)
    val refusedText = stringResource(R.string.themes_refused)
    val tooNewText = stringResource(R.string.themes_too_new)
    val likeFailed = stringResource(R.string.shop_like_failed)
    suspend fun fetch(it: ThemeShop.Item): Boolean = when (val r = ThemeShop.install(context, it)) {
        is ThemeStore.InstallResult.Done -> {
            Notices.success((if (r.replaced) updatedText else installedText).format(r.theme.name))
            true
        }
        is ThemeStore.InstallResult.Refused -> {
            Notices.error(refusedText.format(r.reason))
            false
        }
        ThemeStore.InstallResult.TooNew -> {
            Notices.error(tooNewText)
            false
        }
    }
    val primary: (ThemeShop.Item) -> Unit = { it ->
        if (busy == null) scope.launch {
            Sfx.confirm()
            when (stateOf(it)) {
                ShopState.Installed -> if (activity != null) ThemeStore.applyAll(activity, moving, it.id)
                else -> fetch(it)
            }
        }
    }
    val like: (ThemeShop.Item) -> Unit = { it ->
        scope.launch { if (!ThemeShop.like(context, it, it.id !in liked)) Notices.error(likeFailed) }
    }
    val reportSent = stringResource(R.string.shop_report_sent)
    val reportFailed = stringResource(R.string.shop_report_failed)
    val report: (ThemeShop.Item, String) -> Unit = { it, reason ->
        scope.launch { if (ThemeShop.report(context, it, reason)) Notices.success(reportSent) else Notices.error(reportFailed) }
    }
    NavShortcut(NavKey.Y, enabled = item != null && !open) { item?.let(like) }

    val page = LocalShellPadding.current
    val layout = LocalSkyLayout.current
    val direction = LocalLayoutDirection.current
    val start = page.calculateStartPadding(direction) + layout.gutter
    val end = page.calculateEndPadding(direction) + layout.gutter
    val shelvesPage = @Composable { mod: Modifier ->
        ShopShelves(
            shelves = shelves,
            picks = picks,
            shelf = shelf,
            installed = installedById.keys,
            busy = busy,
            start = start,
            end = end,
            hints = !dual,
            onFocus = { focus = it },
            onAnchor = { anchor = it },
            onActivate = { it ->
                if (dual) primary(it) else {
                    cardId = it.id
                    open = true
                }
            },
            modifier = mod,
        )
    }
    if (dual) {
        Box(modifier.fillMaxSize().padding(top = page.calculateTopPadding() + 18.dp)) { shelvesPage(Modifier.fillMaxSize()) }
        DualPanel(backdrop = false) {
            val density = LocalDensity.current
            var origin by remember { mutableFloatStateOf(0f) }
            BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot().y }) {
                val floorY = origin + with(density) { (maxHeight - 16.dp).toPx() }
                val room = rememberLayerBackdrop()
                PageArt(room)
                MenuRoom(SurfaceNames.PANEL, room) { ShelfRoom(item?.accent, floorY, 0f, caseWidth = 0.dp, modifier = it) }
                PanelStatusBox()
                ReadingPlate(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp, top = PANEL_STATUS_CLEAR)
                        .width(minOf(SHEET_WIDTH, maxWidth - 40.dp))
                ) { ShopSheet(shelf, item, item?.let(stateOf), item?.id == busy, item?.id in liked) }
            }
        }
    } else {
        val ends = railMargin()
        shelvesPage(modifier.fillMaxSize().padding(top = ends, bottom = ends))
        GameCardSheet(open = open && carded != null, anchor = { anchor }, onBack = { open = false }, onClose = { open = false }, width = CARD_WIDTH) {
            if (carded != null) ShopCard(
                item = carded,
                state = stateOf(carded),
                busy = carded.id == busy,
                liked = carded.id in liked,
                live = open,
                onPrimary = { primary(carded) },
                onLike = { like(carded) },
                onReport = { reason -> report(carded, reason) },
            )
        }
    }
}

@Composable
private fun ShopMaintenance(message: String, onBack: () -> Unit, modifier: Modifier) {
    val dual = dualScreen()
    val colors = MaterialTheme.colorScheme
    val defaultMessage = stringResource(R.string.shop_maintenance)
    val body = if (message.isBlank() || message == defaultMessage) stringResource(R.string.shop_maintenance_return) else message
    val backButton = @Composable {
        SkyButton(stringResource(R.string.panel_hint_back), onBack, kind = SkyButtonKind.Ghost, preferred = true)
    }

    Column(
        modifier.fillMaxSize().padding(LocalShellPadding.current).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ReadingPlate(Modifier.widthIn(max = 360.dp).fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val tile = RoundedCornerShape(12.dp)
                Box(Modifier.size(width = 76.dp, height = 60.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.align(Alignment.TopStart).size(40.dp).background(Coral.bright, tile))
                    Box(Modifier.align(Alignment.BottomEnd).size(40.dp).background(Teal.bright, tile))
                    Box(
                        Modifier.size(44.dp).shadow(3.dp, tile).background(colors.surface, tile),
                        contentAlignment = Alignment.Center,
                    ) { SettingGlyphIcon(SettingGlyph.Brush, colors.onSurface, size = 26.dp) }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.shop_maintenance_title), modifier = Modifier.semantics { heading() },
                    fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Black,
                    color = colors.onSurface, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(body, fontSize = 15.sp, lineHeight = 21.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                if (!dual) {
                    Spacer(Modifier.height(16.dp))
                    backButton()
                }
            }
        }
    }
    if (dual) DualPanel {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            PanelStatusBox()
            backButton()
        }
    }
}

private enum class ShopState { Absent, Installed, Outdated }

@Composable
private fun ShopShelves(
    shelves: List<ShopShelf>,
    picks: MutableMap<Int, Int>,
    shelf: ThemeShop.Shelf,
    installed: Set<String>,
    busy: String?,
    start: Dp,
    end: Dp,
    hints: Boolean,
    onFocus: (Int) -> Unit,
    onAnchor: (Rect) -> Unit,
    onActivate: (ThemeShop.Item) -> Unit,
    modifier: Modifier,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val moving = rememberAnimationsEnabled()
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val places = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    Column(modifier) {
        (shelf as? ThemeShop.Shelf.Ready)?.takeIf { it.offline }?.let {
            Text(
                stringResource(R.string.shop_offline, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it.syncedAt))),
                fontSize = 12.sp, color = quiet, modifier = Modifier.padding(start = start, end = end, bottom = 10.dp)
            )
        }
        if (shelves.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(emptyLine(shelf), fontSize = 15.sp, color = quiet, modifier = Modifier.padding(start = start, end = end))
            }
            return@Column
        }
        Column(Modifier.fillMaxWidth().weight(1f).scrollFade(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shelves.forEachIndexed { s, row ->
                androidx.compose.runtime.key(row.title) {
                    if (row.wide) ShopHead(
                        items = row.items,
                        selected = (picks[row.title] ?: 0).coerceAtMost(row.items.lastIndex),
                        installed = installed,
                        busy = busy,
                        start = start,
                        end = end,
                        onSelect = { picks[row.title] = it },
                        onFocus = {
                            onFocus(s)
                            scope.launch { if (moving) scroll.animateScrollTo(0, androidx.compose.animation.core.tween(Beat.INDICATOR, easing = Ease.Rail)) else scroll.scrollTo(0) }
                        },
                        onAnchor = onAnchor,
                        onActivate = onActivate,
                    ) else ShopShelfRow(
                        shelf = row,
                        selected = (picks[row.title] ?: 0).coerceAtMost(row.items.lastIndex),
                        first = s == 0,
                        installed = installed,
                        busy = busy,
                        start = start,
                        end = end,
                        pageAt = { scroll.value },
                        onSelect = { picks[row.title] = it },
                        onFocus = {
                            onFocus(s)
                            val (top, bottom) = places[row.title] ?: return@ShopShelfRow
                            val to = when {
                                s == 0 -> 0f
                                top < scroll.value -> top
                                bottom > scroll.value + scroll.viewportSize -> bottom - scroll.viewportSize
                                else -> return@ShopShelfRow
                            }
                            scope.launch {
                                val at = to.toInt().coerceIn(0, scroll.maxValue)
                                if (moving) scroll.animateScrollTo(at, androidx.compose.animation.core.tween(Beat.INDICATOR, easing = Ease.Rail)) else scroll.scrollTo(at)
                            }
                        },
                        onAnchor = onAnchor,
                        onActivate = onActivate,
                        modifier = Modifier.onGloballyPositioned { c ->
                            val y = c.positionInParent().y
                            places[row.title] = y to y + c.size.height
                        },
                    )
                }
            }
        }
        if (hints) Row(Modifier.padding(start = start, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PopupHint("A", stringResource(R.string.panel_hint_open))
            PopupHint("Y", stringResource(R.string.shop_like))
            PopupHint("B", stringResource(R.string.panel_hint_back))
        }
    }
}

@Composable
private fun ShopShelfRow(
    shelf: ShopShelf,
    selected: Int,
    first: Boolean,
    installed: Set<String>,
    busy: String?,
    start: Dp,
    end: Dp,
    pageAt: () -> Int,
    onSelect: (Int) -> Unit,
    onFocus: () -> Unit,
    onAnchor: (Rect) -> Unit,
    onActivate: (ThemeShop.Item) -> Unit,
    modifier: Modifier,
) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val state = rememberLazyListState()
    val items = shelf.items
    val owner = rememberListNavOwner(state, items.size, selected, onSelect, onActivate = { items.getOrNull(selected)?.let(onActivate) }, margin = 28.dp)
    val focused = owner.focused
    LaunchedEffect(focused) { if (focused) onFocus() }
    RingFollowsScroll(owner) { Triple(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset, pageAt()) }
    Column(modifier) {
        Text(
            stringResource(shelf.title).uppercase(),
            fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.9.sp, color = quiet,
            modifier = Modifier.padding(start = start)
        )
        LazyRow(
            state = state,
            contentPadding = PaddingValues(start = start, end = end, top = RING_ROOM, bottom = RING_ROOM),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().navTarget(owner = owner, preferred = first, shape = TileShape, ringWidth = 4.dp, ringMax = 7.dp),
        ) {
            items(items.size, key = { items[it].id }) { i ->
                val it = items[i]
                val on = i == selected
                val badge = when {
                    it.id == busy -> stringResource(R.string.shop_downloading)
                    it.id in installed -> stringResource(R.string.shop_badge_installed)
                    else -> null
                }
                // Not clickable: that makes each tile a focus stop of its own, and the row holds the cursor itself.
                val tile = Modifier.pointerInput(i, it.id) {
                    detectTapGestures {
                        Sfx.click()
                        onSelect(i)
                        onFocus()
                        onActivate(items[i])
                    }
                }
                val frame = Modifier.navItem(owner, i)
                    // The tile's height at its middle: grown out of a wide tile's whole width, the card left the screen's top.
                    .then(if (on) Modifier.onGloballyPositioned { c -> c.boundsInWindow().let { r -> onAnchor(Rect(r.center.x - 1f, r.top, r.center.x + 1f, r.bottom)) } } else Modifier)
                    .clip(TileShape)
                SmallTile(it, badge, tile, frame)
            }
        }
    }
}

/** One place of the head: a stop of its own that says when the cursor is on it, so the page knows its theme. */
private class PlaceOwner : NavOwner() {
    var onActivate: () -> Unit = {}
    override fun move(dir: NavDir): Boolean = false
    override fun origin(): Rect? = containerBounds()
    override fun activate(): Boolean {
        onActivate()
        return true
    }
}

/** What is featured: a banner wearing the theme's picture, its name over it, and the next two as cards beside it. */
@Composable
private fun ShopHead(
    items: List<ThemeShop.Item>,
    selected: Int,
    installed: Set<String>,
    busy: String?,
    start: Dp,
    end: Dp,
    onSelect: (Int) -> Unit,
    onFocus: () -> Unit,
    onAnchor: (Rect) -> Unit,
    onActivate: (ThemeShop.Item) -> Unit,
) {
    val owners = remember { List(3) { PlaceOwner() } }
    items.forEachIndexed { i, it ->
        owners[i].onActivate = { onActivate(it) }
        val focused = owners[i].focused
        LaunchedEffect(focused) {
            if (focused) {
                onSelect(i)
                onFocus()
            }
        }
    }
    val lead = items.first()
    val badgeOf = @Composable { it: ThemeShop.Item ->
        when {
            it.id == busy -> stringResource(R.string.shop_downloading)
            it.id in installed -> stringResource(R.string.shop_badge_installed)
            else -> null
        }
    }
    val tap = { i: Int ->
        Modifier.pointerInput(i, items[i].id) {
            detectTapGestures {
                Sfx.click()
                onSelect(i)
                onFocus()
                onActivate(items[i])
            }
        }
    }
    val place = @Composable { i: Int, shape: androidx.compose.ui.graphics.Shape ->
        Modifier
            .navTarget(owner = owners[i], preferred = i == 0, shape = shape, ringWidth = 4.dp, ringMax = 7.dp)
            .then(if (i == selected) Modifier.onGloballyPositioned { c -> c.boundsInWindow().let { r -> onAnchor(Rect(r.center.x - 1f, r.top, r.center.x + 1f, r.bottom)) } } else Modifier)
    }
    val featured = @Composable { size: Modifier ->
        Box(tap(0).then(size).then(place(0, TileShape)).clip(TileShape)) {
            Preview(lead, 0, 960, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.66f), 0.7f to Color.Black.copy(alpha = 0.18f), 1f to Color.Transparent)))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 15.dp)) {
                Text(stringResource(R.string.shop_tab_featured).uppercase(), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.9.sp, color = Color.White.copy(alpha = 0.85f))
                Text(lead.name, fontSize = 28.sp, fontWeight = FontWeight.Black, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${lead.author} · $HEART ${lead.likes}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            badgeOf(lead)?.let { Badge(it, Modifier.align(Alignment.TopEnd)) }
        }
    }
    val side = @Composable { i: Int, size: Modifier ->
        val it = items[i]
        val frost = frost()
        Row(
            tap(i).then(size).then(place(i, SideShape))
                .shadow(6.dp, SideShape, clip = false, ambientColor = eu.emufii.app.ui.theme.ShadowTone.ambient, spotColor = eu.emufii.app.ui.theme.ShadowTone.spot)
                .then(if (frost == null) Modifier.background(plateInk(), SideShape) else Modifier.frostFace(frost, SideShape))
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Preview(it, 0, 480, Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f)) {
                Text(it.name, fontSize = 13.5.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${it.author} · $HEART ${it.likes}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                badgeOf(it)?.let { b -> Text(b, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = accentUi()) }
            }
        }
    }
    // Upright, the two beside the banner go under it: beside it, the banner kept 117 dp.
    if (LocalSkyLayout.current.isCompact) Column(
        Modifier.padding(start = start, end = end, top = RING_ROOM, bottom = RING_ROOM).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        featured(Modifier.fillMaxWidth().height(HEAD_HEIGHT))
        if (items.size > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (i in 1 until items.size) side(i, Modifier.weight(1f).height((HEAD_HEIGHT - 10.dp) / 2))
        }
    } else Row(
        Modifier.padding(start = start, end = end, top = RING_ROOM, bottom = RING_ROOM).fillMaxWidth().height(HEAD_HEIGHT),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        featured(Modifier.weight(1f).fillMaxHeight())
        if (items.size > 1) Column(Modifier.width(SIDE_WIDTH).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (i in 1 until items.size) side(i, Modifier.height((HEAD_HEIGHT - 10.dp) / 2).fillMaxWidth())
        }
    }
}

private val SideShape = RoundedCornerShape(14.dp)

@Composable
private fun SmallTile(item: ThemeShop.Item, badge: String?, tile: Modifier, frame: Modifier) {
    Column(tile.width(SMALL_WIDTH)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(frame)) {
            Preview(item, 0, 480, Modifier.fillMaxSize())
            badge?.let { Badge(it, Modifier.align(Alignment.TopEnd)) }
        }
        Text(item.name, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        Text("${item.author} · $HEART ${item.likes}", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier) {
    Text(
        text, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, color = Color.White,
        modifier = modifier.padding(7.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun emptyLine(shelf: ThemeShop.Shelf): String = when (shelf) {
    ThemeShop.Shelf.Loading -> stringResource(R.string.shop_loading)
    ThemeShop.Shelf.Closed -> stringResource(R.string.shop_closed)
    is ThemeShop.Shelf.Maintenance -> shelf.message.ifBlank { stringResource(R.string.shop_maintenance) }
    ThemeShop.Shelf.Unreachable -> stringResource(R.string.shop_unreachable)
    is ThemeShop.Shelf.Ready -> stringResource(R.string.shop_empty)
}

@Composable
private fun Preview(item: ThemeShop.Item, shot: Int, width: Int, modifier: Modifier) {
    val context = LocalContext.current
    val name = item.previews.getOrNull(shot) ?: item.previews.firstOrNull()
    val image by produceState<ImageBitmap?>(null, name, width) {
        value = name?.let { ThemeShop.preview(context, it, width) }
    }
    Box(modifier.background((item.accent ?: accentUi()).copy(alpha = 0.28f))) {
        image?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
private fun stateLine(item: ThemeShop.Item, state: ShopState?): String = stringResource(
    when (state) {
        ShopState.Installed -> R.string.shop_state_installed
        ShopState.Outdated -> R.string.shop_state_outdated
        else -> R.string.shop_state_absent
    },
    if (item.size < 1_048_576) stringResource(R.string.shop_size_kb, (item.size + 1023) / 1024) else stringResource(R.string.shop_size_mb, "%.1f".format(item.size / 1_048_576f))
)

@Composable
private fun primaryLabel(state: ShopState?, busy: Boolean): String = stringResource(
    when {
        busy -> R.string.shop_downloading
        state == ShopState.Installed -> R.string.themes_apply
        state == ShopState.Outdated -> R.string.shop_update
        else -> R.string.shop_install
    }
)

/** The theme's pictures, one at a time: LB and RB, a swipe or the arrows step them, dots say where. */
@Composable
private fun ShotCarousel(item: ThemeShop.Item, shot: Int, shots: Int, onShot: (Int) -> Unit, modifier: Modifier) {
    val step = androidx.compose.runtime.rememberUpdatedState { by: Int -> onShot((shot + by).mod(shots)) }
    val reach = with(LocalDensity.current) { 36.dp.toPx() }
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).then(
            if (shots > 1) Modifier.pointerInput(shots) {
                var dragged = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = { if (kotlin.math.abs(dragged) > reach) step.value(if (dragged < 0) 1 else -1) },
                ) { _, moved -> dragged += moved }
            } else Modifier
        )
    ) {
        androidx.compose.animation.Crossfade(shot, animationSpec = androidx.compose.animation.core.tween(200), label = "theme-shot") { at ->
            Preview(item, at, 960, Modifier.fillMaxSize())
        }
        if (shots > 1) {
            for ((by, glyph, side) in listOf(Triple(-1, "\u2039", Alignment.CenterStart), Triple(1, "\u203A", Alignment.CenterEnd))) {
                Box(
                    Modifier.align(side).padding(8.dp).size(30.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f))
                        .pointerInput(by) { detectTapGestures { Sfx.click(); step.value(by) } },
                    contentAlignment = Alignment.Center,
                ) { Text(glyph, fontSize = 18.sp, fontWeight = FontWeight.Black, color = Color.White) }
            }
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 7.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                repeat(shots) { i ->
                    Box(Modifier.size(if (i == shot) 14.dp else 6.dp, 6.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = if (i == shot) 1f else 0.5f)))
                }
            }
        }
    }
}

@Composable
private fun sizeLine(item: ThemeShop.Item): String =
    if (item.size < 1_048_576) stringResource(R.string.shop_size_kb, (item.size + 1023) / 1024) else stringResource(R.string.shop_size_mb, "%.1f".format(item.size / 1_048_576f))

/** One fact of the theme, as the settings write theirs: what it is on the left, its value on the right. */
@Composable
private fun ThemeFact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(
            value, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f)
        )
    }
}

/**
 * One screen: the theme's card, in the game card's lines, two columns of one height. Left, its pictures over its
 * facts in one well; right, its name, what it says of itself, then its actions, one line each.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.ShopCard(
    item: ThemeShop.Item,
    state: ShopState,
    busy: Boolean,
    liked: Boolean,
    live: Boolean,
    onPrimary: () -> Unit,
    onLike: () -> Unit,
    onReport: (String) -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val shots = item.previews.size.coerceAtLeast(1)
    var shot by remember(item.id) { mutableIntStateOf(0) }
    var reporting by remember(item.id) { mutableStateOf(false) }
    NavBumpers(enabled = live && shots > 1) { shot = (shot + it).mod(shots) }
    NavShortcut(NavKey.Y, enabled = live && !reporting, priority = 3) { onLike() }
    NavBack(enabled = live && reporting) { reporting = false }
    // The line under the cursor is gone with its face of the card: the cursor lands on the new one.
    eu.emufii.app.ui.nav.NavLanding(reporting)
    val parts = ThemePart.entries.filter { it in item.parts }.map { stringResource(it.labelRes).lowercase() }
    // Upright the two columns stack: beside the pictures, the name had 40 dp.
    val upright = LocalSkyLayout.current.isCompact
    val pictures = @Composable { size: Modifier ->
        Column(size, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ShotCarousel(item, shot.coerceAtMost(shots - 1), shots, { shot = it }, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(eu.emufii.app.ui.screens.library.wellInk()).padding(horizontal = 12.dp, vertical = 5.dp)) {
                if (parts.isNotEmpty()) ThemeFact(stringResource(R.string.shop_changes), parts.joinToString(", "))
                ThemeFact(stringResource(R.string.shop_fact_installs), item.installs.toString())
                ThemeFact(stringResource(R.string.shop_fact_size), sizeLine(item))
            }
        }
    }
    val words = @Composable { size: Modifier ->
        Column(size, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 1.dp)) {
                Text(item.name, fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Black, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.shop_by, item.author, item.version), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // One face over the other, in the same room: the name stays, what is under it crosses over.
            androidx.compose.animation.Crossfade(reporting, animationSpec = androidx.compose.animation.core.tween(180), label = "theme-card-face", modifier = if (upright) Modifier else Modifier.weight(1f)) { face ->
                val here = live && face == reporting
                Column(if (upright) Modifier.fillMaxWidth() else Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (face) {
                        Text(
                            stringResource(R.string.shop_report_body),
                            fontSize = 13.sp, lineHeight = 18.sp, color = ink.copy(alpha = 0.88f), overflow = TextOverflow.Ellipsis,
                            modifier = (if (upright) Modifier else Modifier.weight(1f)).padding(start = 6.dp, end = 6.dp, top = 4.dp)
                        )
                        REPORT_REASONS.forEachIndexed { i, (reason, label) ->
                            CardLine(
                                label = stringResource(label),
                                glyph = { drawFlag(it) },
                                onClick = {
                                    if (here) {
                                        onReport(reason)
                                        reporting = false
                                    }
                                },
                                enabled = here,
                                preferred = here && i == 0,
                                plain = true,
                            )
                        }
                    } else {
                        Text(
                            item.description.ifEmpty { stringResource(R.string.shop_no_description) },
                            fontSize = 13.sp, lineHeight = 18.sp, color = if (item.description.isEmpty()) quiet else ink.copy(alpha = 0.88f),
                            overflow = TextOverflow.Ellipsis,
                            modifier = (if (upright) Modifier else Modifier.weight(1f)).padding(start = 6.dp, end = 6.dp, top = 4.dp)
                        )
                        CardLine(
                            label = primaryLabel(state, busy),
                            glyph = { if (state == ShopState.Installed) drawCheck(it) else drawFetch(it) },
                            onClick = { if (here && !busy) onPrimary() },
                            enabled = here,
                            preferred = here,
                            blocked = busy,
                            sub = stringResource(when (state) {
                                ShopState.Installed -> R.string.shop_badge_installed
                                ShopState.Outdated -> R.string.shop_state_update
                                ShopState.Absent -> R.string.shop_chip_absent
                            }),
                        )
                        CardLine(
                            label = stringResource(if (liked) R.string.shop_liked else R.string.shop_like),
                            glyph = { drawHeart(it, liked) },
                            onClick = { if (here) onLike() },
                            enabled = here,
                            plain = !liked,
                            trailing = { Text(item.likes.toString(), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = quiet, modifier = Modifier.padding(end = 6.dp)) },
                        )
                        CardLine(
                            label = stringResource(R.string.shop_report),
                            glyph = { drawFlag(it) },
                            onClick = { if (here) reporting = true },
                            enabled = here,
                            plain = true,
                            value = "",
                        )
                    }
                }
            }
        }
    }
    if (upright) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        pictures(Modifier.fillMaxWidth())
        words(Modifier.fillMaxWidth())
    } else Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        pictures(Modifier.width(SHOT_WIDTH))
        words(Modifier.weight(1f).fillMaxHeight())
    }
    Spacer(Modifier.height(2.dp))
    when {
        reporting -> PopupFooter("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.panel_hint_back))
        shots > 1 -> PopupFooter("A" to stringResource(R.string.panel_hint_choose), "LB RB" to stringResource(R.string.shop_hint_shots), "Y" to stringResource(R.string.shop_like), "B" to stringResource(R.string.panel_hint_close))
        else -> PopupFooter("A" to stringResource(R.string.panel_hint_choose), "Y" to stringResource(R.string.shop_like), "B" to stringResource(R.string.panel_hint_close))
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.line(color: Color, vararg points: Float) {
    val w = size.minDimension
    val path = androidx.compose.ui.graphics.Path()
    for (i in points.indices step 2) {
        if (i == 0) path.moveTo(points[i] * w, points[i + 1] * w) else path.lineTo(points[i] * w, points[i + 1] * w)
    }
    drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.11f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFetch(color: Color) {
    line(color, 0.5f, 0.12f, 0.5f, 0.66f)
    line(color, 0.26f, 0.44f, 0.5f, 0.68f, 0.74f, 0.44f)
    line(color, 0.18f, 0.88f, 0.82f, 0.88f)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCheck(color: Color) {
    line(color, 0.16f, 0.54f, 0.4f, 0.78f, 0.84f, 0.26f)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFlag(color: Color) {
    line(color, 0.26f, 0.1f, 0.26f, 0.92f)
    line(color, 0.26f, 0.16f, 0.8f, 0.16f, 0.66f, 0.36f, 0.8f, 0.56f, 0.26f, 0.56f)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHeart(color: Color, filled: Boolean) {
    val w = size.minDimension
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(0.5f * w, 0.86f * w)
        cubicTo(0.08f * w, 0.6f * w, 0.02f * w, 0.3f * w, 0.24f * w, 0.18f * w)
        cubicTo(0.38f * w, 0.11f * w, 0.47f * w, 0.2f * w, 0.5f * w, 0.3f * w)
        cubicTo(0.53f * w, 0.2f * w, 0.62f * w, 0.11f * w, 0.76f * w, 0.18f * w)
        cubicTo(0.98f * w, 0.3f * w, 0.92f * w, 0.6f * w, 0.5f * w, 0.86f * w)
        close()
    }
    if (filled) drawPath(path, color)
    drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.11f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

private val REPORT_REASONS = listOf(
    "stolen" to R.string.shop_report_stolen,
    "offensive" to R.string.shop_report_offensive,
    "broken" to R.string.shop_report_broken,
    "other" to R.string.shop_report_other,
)

/** Two screens: the panel's sheet for the theme under the cursor, its keys named at its foot. */
@Composable
private fun ShopSheet(shelf: ThemeShop.Shelf, item: ThemeShop.Item?, state: ShopState?, busy: Boolean, liked: Boolean) {
    val ink = MaterialTheme.colorScheme.onSurface
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (item == null) {
            Text(emptyLine(shelf), fontSize = 13.5.sp, color = quiet)
            Spacer(Modifier.height(4.dp))
            PopupFooter("B" to stringResource(R.string.panel_hint_back))
            return@Column
        }
        // The panel is 470 dp tall: a 16:9 preview across its plate left no room for the keys.
        Preview(item, 0, 960, Modifier.fillMaxWidth().height(SHEET_PREVIEW).clip(RoundedCornerShape(12.dp)))
        Text(item.name, fontSize = 19.sp, fontWeight = FontWeight.Black, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${item.author} · ${item.version} · $HEART ${item.likes} · ${stringResource(R.string.shop_installs, item.installs)}",
            fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (item.description.isNotEmpty()) Text(item.description, fontSize = 13.5.sp, lineHeight = 19.sp, color = ink.copy(alpha = 0.86f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        val parts = ThemePart.entries.filter { it in item.parts }.map { stringResource(it.labelRes).lowercase() }
        if (parts.isNotEmpty()) Text(stringResource(R.string.themes_includes, parts.joinToString(", ")), fontSize = 12.5.sp, color = quiet)
        Text(stateLine(item, state), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = if (state == ShopState.Outdated) accentUi() else quiet)
        Spacer(Modifier.height(4.dp))
        PopupFooter(
            "A" to primaryLabel(state, busy),
            "Y" to stringResource(if (liked) R.string.shop_unlike else R.string.shop_like),
            "B" to stringResource(R.string.panel_hint_back),
        )
    }
}

private val TileShape = RoundedCornerShape(12.dp)
private val SHEET_WIDTH: Dp = 560.dp
private val SHEET_PREVIEW: Dp = 120.dp
private val SHOT_WIDTH: Dp = 300.dp
private val CARD_WIDTH: Dp = 640.dp
private val HEAD_HEIGHT = 150.dp
private val SIDE_WIDTH = 250.dp
private val SMALL_WIDTH = 148.dp
/** Around a row's tiles, inside the row: the ring and its glow are drawn there, not cut by the row's edge. */
private val RING_ROOM = 8.dp
private const val SHELF_MAX = 24
// U+FE0E asks for the text heart: Android drew the emoji, red, whatever the theme's ink.
private const val HEART = "♥︎"
