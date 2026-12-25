package eu.emufii.app.ui.screens.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.zIndex
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.tapOrHold
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * The game carousel: covers at 58 %, the selected one grown 15 % from its base and opaque, the row chasing one
 * target so the selection stays centred, clamped so the first game sits at the start unless [centredIn] is given. [caption] is drawn under
 * the selected cover and follows it; [onAnchor] reports that cover's window bounds (where a menu opens). While its owner
 * is [arranging] the row, its zones and its tools show with it.
 */
@Composable
internal fun Shelf(
    row: List<ShelfEntry>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onActivate: (Int) -> Unit,
    onPress: (Int) -> Unit,
    onLongPress: (Int) -> Unit,
    cover: Dp,
    gap: Dp,
    gutter: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    captionEndReserve: Dp = 0.dp,
    centredIn: Dp = Dp.Unspecified,
    onAnchor: (Rect) -> Unit = {},
    onFloor: ((Float) -> Unit)? = null,
    navEpoch: Int = 0,
    presence: (() -> Float)? = null,
    listKey: Any? = null,
    hold: ((NavDir) -> Boolean)? = null,
    stand: (() -> Stand)? = null,
    onOwner: ((ShelfOwner) -> Unit)? = null,
    arranging: RowArranging? = null,
    caption: @Composable (Int) -> Unit = {},
) {
    val centred = centredIn.isSpecified
    // The first and last games can reach the middle too: the selection and its caption never move. The width comes
    // from the caller: a BoxWithConstraints here registers the row's stop after the panel menu's, and the cursor
    // lands on the hidden row instead of the menu.
    val side = if (centred) ((centredIn - cover) / 2f).coerceAtLeast(gutter) else gutter
    ShelfRow(row, selected, onSelect, onActivate, onPress, onLongPress, cover, gap, side, modifier, enabled, captionEndReserve, centred, onAnchor, onFloor, navEpoch, presence, listKey, hold, stand, onOwner, arranging, caption)
}

@Composable
private fun ShelfRow(
    row: List<ShelfEntry>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onActivate: (Int) -> Unit,
    onPress: (Int) -> Unit,
    onLongPress: (Int) -> Unit,
    cover: Dp,
    gap: Dp,
    gutter: Dp,
    modifier: Modifier,
    enabled: Boolean,
    captionEndReserve: Dp,
    centred: Boolean,
    onAnchor: (Rect) -> Unit,
    onFloor: ((Float) -> Unit)?,
    navEpoch: Int,
    presence: (() -> Float)?,
    listKey: Any?,
    hold: ((NavDir) -> Boolean)?,
    stand: (() -> Stand)?,
    onOwner: ((ShelfOwner) -> Unit)?,
    arranging: RowArranging?,
    caption: @Composable (Int) -> Unit,
) {
    val count = row.size + 1
    // The cursor's band is 12 % of the grown cover's side (4 to 24 dp) plus its halo, all outside the cover:
    // the row keeps that much free on every side, or the panel's edge cuts it on the first and last games.
    val ringRoom = shelfHeadroom(cover)
    val side = maxOf(gutter, ringRoom + cover * (GROW - 1f) / 2f)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selected.coerceIn(0, count - 1))
    val density = LocalDensity.current
    val owner = remember(listState) { ShelfOwner(listState) }
    owner.heightShare = { i -> row.getOrNull(i)?.let(::entryScale) ?: 1f }
    owner.count = count
    owner.selected = selected
    // A row keeps to its first case, wherever that one is carried or pushed: here it keeps to the place instead.
    val stay = {
        if (arranging?.edit?.hold == Hold.Move) listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
    }
    owner.onSelect = { i ->
        stay()
        onSelect(i)
    }
    owner.hold = hold
    owner.onActivate = { onActivate(owner.selected) }
    owner.grow = GROW
    owner.bottomPad = with(density) { ringRoom.toPx() }
    owner.itemHeight = with(density) { cover.toPx() }
    owner.stand = stand ?: STANDING
    owner.sunk = presence
    onOwner?.invoke(owner)

    val arranged = arranging?.edit?.on == true
    val held = arranging?.edit?.hold
    val moving = rememberAnimationsEnabled()
    val drive = rememberRowDrive(owner, listState, count, listKey, onSelect)
    val focusOf = drive.focusOf
    val leading by remember(listState) { derivedStateOf { listState.layoutInfo.visibleItemsInfo.firstOrNull()?.index } }

    val lift = cover * (GROW - 1f) + ringRoom
    val sunk = presence ?: RISEN
    val press by rememberUpdatedState(onPress)
    val longPress by rememberUpdatedState(onLongPress)
    val bottomPx = with(density) { ringRoom.toPx() }
    val stage = rememberShelfStage(moving, kept = true)
    owner.readyForRow = { target, targetRow, targetIndex ->
        target == listKey && owner.selected == targetIndex && shelfRowReady(listState.layoutInfo.visibleItemsInfo, targetIndex,
            { index -> targetRow.getOrNull(index)?.key ?: ADD_KEY },
            { index -> targetRow.getOrNull(index)?.rom?.console }, stage::prepareRise)
    }
    stage.scrolling = { listState.isScrollInProgress }
    stage.presence = sunk
    stage.holdFrameWhileHidden = enabled && !moving
    val gamesByKey = remember(row) {
        buildMap<String, Rom>(row.size) { row.forEach { entry -> entry.rom?.let { putIfAbsent(entry.key, it) } } }
    }
    ShelfRowCovers(row, listState, stage, selected)
    stage.items = remember(row, listState, bottomPx, owner, sunk) {
        {
            shelfItems(listState, row, gamesByKey, owner.selected, bottomPx, owner.itemHeight,
                owner.fingered, owner.carry.px, owner.touched, sunk())
        }
    }
    stage.medalAt = remember(row, listState, owner) {
        {
            val info = listState.layoutInfo
            info.visibleItemsInfo.takeIf { row.getOrNull(owner.selected)?.app != null }?.firstOrNull { it.index == owner.selected }
                ?.let { it.offset - info.viewportStartOffset + it.size / 2f - owner.carry.px }
        }
    }
    // Off-centre, the selection walks along the row: the camera walks with it, so the cases either side of it turn
    // as they do on the panel, where the selection holds the middle.
    CaseZoom.row = stage
    stage.cursorAt = remember(owner, listState) { { if (owner.fingered) restAt(listState.layoutInfo) else null } }
    stage.dragX = remember(owner, listState) {
        { if (owner.pointerDown && listState.canScrollForward && listState.canScrollBackward) owner.touchX else Float.NaN }
    }
    stage.eyeOnCursor = !centred
    // A full screen of cases runs far past the camera: from the panel's distance the outer ones were seen so much
    // from the side that, turned back to face it, they spread over their neighbours. Farther back, they are seen
    // nearly as squarely as the panel's.
    stage.depth = if (centred) 1f else ROW_DEPTH
    CaseZoom.rowDepth = stage.depth
    if (centred) CaseZoom.rowEye = Float.NaN

    Column(modifier.fillMaxWidth()) {
        // Where the cases stand: the cursor's band hangs below them.
        val floor = if (onFloor != null) Modifier.onGloballyPositioned { onFloor(it.boundsInRoot().bottom - bottomPx) } else Modifier
        Box(Modifier.fillMaxWidth().height(cover + lift + ringRoom).then(floor)) {
        ShelfView(stage, Modifier.matchParentSize().onGloballyPositioned { CaseZoom.shelf = it.boundsInWindow() })
        DisposableEffect(stage) {
            CaseZoom.rowsShown++
            onDispose {
                CaseZoom.rowsShown--
                if (CaseZoom.row === stage) CaseZoom.row = null
            }
        }
        // A narrower first slot still reaches the middle: the start makes up what it lacks.
        val lead = if (centred) cover * (1f - (row.firstOrNull()?.let { (it.rom?.let(::slotShare) ?: 1f) * entryScale(it) } ?: 1f)) / 2f else 0.dp
        LazyRow(
            state = listState,
            userScrollEnabled = enabled && held == null,
            flingBehavior = drive.fling,
            // The add tile is 0.9 of a cover wide: centred, the end makes up the difference so it reaches the middle too.
            contentPadding = PaddingValues(start = side + lead, end = if (centred) side + cover * 0.05f else side, top = lift, bottom = ringRoom),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .fillMaxWidth()
                .height(cover + lift + ringRoom)
                .touchClock(owner)
                // Each game sinks where it stands, as its case does: scaled as one row, the covers and the cursor's bar slid
                // towards the middle while the cases shrank in place.
                .then(if (presence != null) Modifier.graphicsLayer { alpha = presence() } else Modifier)
                // Reached from above at the cases' tops: the band over them is the grown selection's, and one screen's console
                // strip sits down in it, which left the row nowhere below the strip's apps button.
                .navTarget(
                    owner = owner, preferred = true, enabled = enabled, shape = ShelfRingShape, ringWidth = 4.dp, ringMax = 7.dp,
                    bar = true, renew = navEpoch, bounds = { it.copy(top = it.top + with(density) { lift.toPx() }) },
                    focusIndicator = if (arranged) { _ -> Modifier } else null,
                )
        ) {
            items(
                count = count,
                key = { i -> row.getOrNull(i)?.key ?: ADD_KEY },
                contentType = { i -> row.getOrNull(i)?.let { if (it.rom != null) "game" else "app" } ?: "add" }
            ) { i ->
                val entry = row.getOrNull(i)
                val rom = entry?.rom
                val app = entry?.app
                val on by remember(owner, i) { derivedStateOf { i == owner.selected } }
                val tap = {
                    if (on || held == Hold.Move) {
                        stay()
                        press(i)
                    } else owner.onSelect(i)
                }
                val anchor = if (on) Modifier.onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    if (rom != null) {
                        CaseZoom.anchor = bounds
                        CaseZoom.anchorKey = rom.libraryKey
                        CaseZoom.anchorEpoch++
                    }
                    onAnchor(bounds)
                } else Modifier
                val edge = {
                    if (centred || leading != i) ShelfEdge.Full else {
                        val info = listState.layoutInfo
                        val item = info.visibleItemsInfo.first()
                        ShelfEdge.fit((item.offset - info.viewportStartOffset + item.size).toFloat(), item.size.toFloat())
                    }
                }
                val hold = { owner.onSelect(i); longPress(i) }
                if (rom != null) {
                    ShelfCover(
                        rom = rom,
                        size = cover * shelfScale(rom),
                        selected = on,
                        onTap = tap,
                        onLongPress = hold,
                        modifier = anchor,
                        drawn = Modifier.navItem(owner, i),
                        stage = stage,
                        follow = { focusOf(i) },
                        edge = edge,
                        sunk = sunk,
                    )
                } else if (app != null) {
                    AppCover(app, cover * MEDAL_SHARE, on, tap, hold, anchor, Modifier.navItem(owner, i), edge, follow = { focusOf(i) }, sunk = sunk)
                } else {
                    AddCover(cover, on, tap, anchor, Modifier.navItem(owner, i), follow = { focusOf(i) }, sunk = sunk)
                }
            }
        }
        if (arranging != null) {
            RowGlass(arranging, listState, gap, ringRoom - ZONE_FOOT)
            RowTools(arranging, listState, owner, gap, ringRoom - ZONE_FOOT) { i -> row.getOrNull(i)?.let(::caseHeight) ?: 1f }
        }
        }
        if (centred) {
            Box(Modifier.fillMaxWidth().padding(horizontal = HALO), contentAlignment = Alignment.TopCenter) { caption(selected) }
        } else Box(
            // Held at the row's start over the whole width the status box leaves: chasing the selected case and sized
            // to its text, it slid at every step and the swap cut a longer line on the right while it grew.
            Modifier.fillMaxWidth().padding(start = side, end = side + captionEndReserve)
        ) {
            caption(selected)
        }
    }
}

internal class RowDrive(val fling: FlingBehavior, val focusOf: (Int) -> Float?)

/**
 * What moves a carousel row: the glide chasing the selection, the finger's scroll handing the selection on, and the
 * fling that lands on a slot. The games' row and the apps' share it, so both answer the pad and the finger alike.
 */
@Composable
internal fun rememberRowDrive(owner: ShelfOwner, listState: LazyListState, count: Int, listKey: Any?, onSelect: (Int) -> Unit): RowDrive {
    val density = LocalDensity.current
    val moving = rememberAnimationsEnabled()
    val rowSpeed = remember { RowSpeed() }
    val rows by rememberUpdatedState(count)
    val list by rememberUpdatedState(listKey)
    val smoothly by rememberUpdatedState(moving)
    // A finger's scroll selects the game passing where the row would hold it, and the row settles on it once let go:
    // the cursor stays on a case all along instead of being dragged off screen with its own.
    DisposableEffect(owner, owner.fingered) {
        if (owner.fingered) ShelfFinger.hold(owner)
        onDispose { ShelfFinger.release(owner) }
    }
    LaunchedEffect(owner, listState) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    rowSpeed.value = 0f
                    owner.carry.px = 0f
                    owner.fingered = true
                    owner.touched = true
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> owner.touched = false
            }
        }
    }
    // One loop for the row's life, reading its target every frame: relaunched on each step, the glide lost the frame
    // its successor waited for, and a held pad stalled the row 6 to 9 times a second.
    LaunchedEffect(owner) {
        var first = true
        var shownList: Any? = null
        snapshotFlow { RowStep(owner.selected, rows, owner.fingered, list) }.collect { (_, size, finger, key) ->
            if (size == 0) {
                first = true
                return@collect
            }
            // Another console's games are put in place, not flown to: they arrive while the shelf is empty.
            val snap = first || key != shownList
            first = false
            shownList = key
            if (finger) return@collect
            // A finger's scroll cancels the job holding the row: a child's, never this loop's.
            coroutineScope { launch { glide(listState, { owner.selected }, smooth = smoothly && !snap, rowSpeed, owner.carry) } }
        }
    }
    val view = androidx.compose.ui.platform.LocalView.current
    run {
        val select by rememberUpdatedState(onSelect)
        LaunchedEffect(listState) {
            snapshotFlow { if (owner.fingered) heldOf(listState, owner.selected)?.takeIf { passed(listState.layoutInfo, owner.selected, it) } else null }.collect { i ->
                if (i != null && i != owner.selected) {
                    select(i)
                    // A notch felt for each game passing under the finger.
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                }
            }
        }
        // Read in a flow, not as a key: every step of the glide is a scroll of its own, and the row recomposed each frame.
        LaunchedEffect(listState) {
            snapshotFlow { owner.fingered && !owner.pointerDown && !owner.touched && !listState.isScrollInProgress }.collectLatest { released ->
                if (!released) return@collectLatest
                // The drag's scroll can end a frame before the fling's begins: released in that gap, the selection
                // stopped following and the fling ran on without it.
                repeat(RELEASE_FRAMES) { withFrameNanos { } }
                if (owner.pointerDown || owner.touched || listState.isScrollInProgress) return@collectLatest
                heldOf(listState, owner.selected)?.let { landing ->
                    if (landing != owner.selected) {
                        owner.selected = landing
                        select(landing)
                    }
                }
                rowSpeed.value = 0f
                owner.fingered = false
            }
        }
    }

    val decay = rememberSplineBasedDecay<Float>()
    val fling = remember(owner, decay, density, view) {
        ShelfFling(listState, decay, with(density) { FLICK.toPx() }, owner, view)
    }
    return remember(owner, fling) { RowDrive(fling) { i -> if (owner.fingered) focusAt(listState.layoutInfo, i) else null } }
}

private const val COVER_LOOKAHEAD = 4

internal fun shelfRowReady(
    visible: List<LazyListItemInfo>, selected: Int, keyAt: (Int) -> String, consoleAt: (Int) -> Console?, ready: (String) -> Boolean,
): Boolean = visible.any { it.index == selected } && visible.all {
    val key = keyAt(it.index)
    val console = consoleAt(it.index)
    it.key == key && (console == null || console.usesShelfIcon || ready(key))
}

@Composable
private fun ShelfRowCovers(row: List<ShelfEntry>, state: LazyListState, stage: ShelfStage, selected: Int) {
    val context = LocalContext.current
    val releases by ShelfReleases.version.collectAsState()
    val visible by remember(state, row.size) {
        derivedStateOf {
            val items = state.layoutInfo.visibleItemsInfo
            val first = items.firstOrNull()?.index ?: state.firstVisibleItemIndex
            val last = items.lastOrNull()?.index ?: first
            first.coerceAtMost(row.lastIndex)..last.coerceAtMost(row.lastIndex)
        }
    }
    val nearby = (visible.first - COVER_LOOKAHEAD).coerceAtLeast(0)..(visible.last + COVER_LOOKAHEAD).coerceAtMost(row.lastIndex)
    val latestRange by rememberUpdatedState(nearby)
    val unavailable = remember(row) { androidx.compose.runtime.mutableStateMapOf<String, Unit>() }
    LaunchedEffect(context, row) {
        snapshotFlow { latestRange }.collect { range ->
            val missing = range.mapNotNull { row.getOrNull(it)?.rom }.filter { !it.console.usesShelfIcon && ShelfReleases.of(it) == null }
            if (missing.isNotEmpty()) {
                ShelfReleases.warm(context, missing)
                missing.filter { ShelfReleases.of(it) == null }.forEach { unavailable[it.libraryKey] = Unit }
            }
        }
    }
    for (index in nearby) {
        val rom = row[index].rom ?: continue
        if (rom.console.usesShelfIcon) continue
        key(rom.libraryKey) {
            val lots = remember(rom.libraryKey, releases) { ShelfReleases.of(rom) }
            if (lots != null || rom.libraryKey in unavailable) {
                ShelfCoverFeed(rom, stage, turnable = index == selected && index in visible, lots = lots.orEmpty())
            }
        }
    }
}

@Composable
private fun ShelfCover(
    rom: Rom,
    size: Dp,
    selected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier,
    drawn: Modifier,
    stage: ShelfStage,
    edge: () -> ShelfEdge,
    follow: () -> Float? = { null },
    sunk: () -> Float = RISEN,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // `transition: transform 460ms cubic-bezier(0.34, 1.3, 0.64, 1)`, opacity 260 ms.
    val grow by animateFloatAsState(if (selected) GROW else 1f, beat(460, SHELF_SPRING), label = "shelf-grow")
    val press by animateFloatAsState(if (pressed) 0.97f else 1f, beat(120), label = "shelf-press")
    val newGame = rememberIsNew(rom)
    Box(
        modifier
            .size(size * slotShare(rom), size)
            .zIndex(if (selected) 1f else 0f)
            .standing(edge) { (follow()?.let { 1f + (GROW - 1f) * it } ?: grow) * press * sunk() }
            .then(drawn)
    ) {
        val face = Modifier
            .fillMaxSize()
            .focusProperties { canFocus = false }
            .tapOrHold(interactionSource = interaction, indication = null, onClick = onTap, onLongClick = onLongPress)
            .clearAndSetSemantics { contentDescription = rom.displayName }
        if (rom.console.usesShelfIcon) {
            CoverArt(rom, face, shape = ShelfShape)
        } else {
            Box(face.drawBehind { stage.drawWaitingCase(drawContext.canvas.nativeCanvas, rom, this.size.width, this.size.height) })
        }
        if (newGame) {
            val shown = animateFloatAsState(if (selected) 1f else REST_ALPHA, beat(260), label = "shelf-alpha")
            // Seen once the cursor rests on the game: the stamp lifts off for good, even if the cursor moves on meanwhile.
            val leave = remember(rom.uri) { androidx.compose.animation.core.Animatable(0f) }
            val leaving = rememberCoroutineScope()
            val spec = beat<Float>(NEW_LEAVE_MS, androidx.compose.animation.core.LinearEasing)
            LaunchedEffect(selected) {
                if (!selected || leave.value > 0f) return@LaunchedEffect
                kotlinx.coroutines.delay(NEW_DWELL_MS)
                leaving.launch {
                    leave.animateTo(1f, spec)
                    eu.emufii.app.library.NewGames.seen(rom)
                }
            }
            NewStamp(
                Modifier.align(Alignment.TopStart).offset(x = (-6).dp, y = (-9).dp),
                leaving = { leave.value },
                alpha = { shown.value },
            )
        }
        DsProfileCheck(rom)
    }
}

private fun Modifier.standing(edge: () -> ShelfEdge, scale: () -> Float): Modifier = graphicsLayer {
    transformOrigin = TransformOrigin(0.5f, 1f)
    val fit = edge()
    translationX = fit.shift(size.width)
    val g = scale() * fit.scale
    scaleX = g
    scaleY = g
}

@Composable
private fun AppCover(
    app: LauncherApp,
    size: Dp,
    selected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier,
    drawn: Modifier,
    edge: () -> ShelfEdge,
    follow: () -> Float?,
    sunk: () -> Float,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val grow by animateFloatAsState(if (selected) GROW else 1f, beat(460, SHELF_SPRING), label = "medal-grow")
    val press by animateFloatAsState(if (pressed) 0.97f else 1f, beat(120), label = "medal-press")
    Box(
        modifier
            .zIndex(if (selected) 1f else 0f)
            .standing(edge) { (follow()?.let { 1f + (GROW - 1f) * it } ?: grow) * press * sunk() }
            .then(drawn)
            .focusProperties { canFocus = false }
            .tapOrHold(interactionSource = interaction, indication = null, onClick = onTap, onLongClick = onLongPress)
            .clearAndSetSemantics { contentDescription = app.label }
    ) {
        Medal(app.icon, size)
    }
}

private const val NEW_DWELL_MS = 280L
private const val NEW_LEAVE_MS = 620

/** `.shelf-add`: the ink at 5 % inside a 1.5 dp line of it, the plus turning teal under the cursor. */
@Composable
private fun AddCover(size: Dp, selected: Boolean, onTap: () -> Unit, modifier: Modifier, drawn: Modifier = Modifier, follow: () -> Float? = { null }, sunk: () -> Float = RISEN) {
    val ink = MaterialTheme.colorScheme.onSurface
    val grow by animateFloatAsState(if (selected) GROW else 1f, beat(460, SHELF_SPRING), label = "add-grow")
    val label = stringResource(R.string.library_add_games)
    Box(
        modifier
            .size(size * 0.9f, size)
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 1f)
                val g = (follow()?.let { 1f + (GROW - 1f) * it } ?: grow) * sunk()
                scaleX = g
                scaleY = g
            }
            .then(drawn)
            .semantics { contentDescription = label }
            .focusProperties { canFocus = false }
            .tapOrHold(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap, onLongClick = onTap)
            .background(if (selected) accentUi().copy(alpha = 0.10f) else ink.copy(alpha = 0.05f), ShelfShape)
            .drawWithContent {
                drawContent()
                drawRoundRect(
                    ink.copy(alpha = 0.12f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())
                )
            },
        contentAlignment = Alignment.Center
    ) {
        AddGamesMark((size * .40f).coerceIn(29.dp, 48.dp), if (selected) accentUi() else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Left and Right step the selection; the ring wraps the grown cover from its base, as the scale does. */
internal class ShelfOwner(private val state: LazyListState) : NavOwner() {
    var readyForRow: (Any, List<ShelfEntry>, Int) -> Boolean = { _, _, _ -> false }
    var count = 0
    var selected by mutableIntStateOf(0)
    var grow = 1f
    var onSelect: (Int) -> Unit = {}
    var onActivate: () -> Unit = {}
    var hold: ((NavDir) -> Boolean)? = null
    var bottomPad = 0f
    var itemHeight = 0f
    var heightShare: (Int) -> Float = { 1f }
    var fingered by mutableStateOf(false)

    /** The finger itself is on the row, moving it: [fingered] lasts on through the fling that follows. */
    var touched by mutableStateOf(false)
    var pointerDown by mutableStateOf(false)

    /** Where the finger is, the last frame that brought one of its moves (uptime milliseconds, 0 before any) and where it was then. */
    var touchX = 0f
    var touchFrame = 0L
    var touchFrameX = 0f
    var stand: () -> Stand = STANDING
    val carry = RowCarry()

    /** How far the games have risen, each scaled from its foot: the cursor is drawn where the selection stands, not where it sinks. */
    var sunk: (() -> Float)? = null
    private var rest: Rect? = null

    override fun move(dir: NavDir): Boolean {
        if (hold?.invoke(dir) == true) return true
        val step = when (dir) {
            NavDir.Left -> -1
            NavDir.Right -> 1
            else -> return false
        }
        val next = selected + step
        if (next !in 0 until count) return false
        if (!pointerDown) fingered = false
        selected = next
        onSelect(next)
        return true
    }

    override fun origin(): Rect? = when (stand()) {
        Stand.Gone -> null
        Stand.Leaving -> rest
        Stand.Up -> standing()?.also { rest = it }
    }

    private fun standing(): Rect? {
        val info = state.layoutInfo
        val at = if (fingered) focusPoint(info) else null
        if (at == null) itemRect(selected)?.let { return risen(it) }
        val box = containerBounds() ?: return null
        val item = info.visibleItemsInfo.firstOrNull { it.index == selected } ?: return null
        // Under a finger the bar stands where the row holds its game, at its full grown width: following the game,
        // it was carried off with it and flew back to the next one each time a game passed the middle.
        // Item offsets start after the leading content padding; viewportStartOffset is minus that padding.
        val width = item.size.toFloat()
        val left = if (at != null) box.left + at - info.viewportStartOffset - width / 2f else box.left + item.offset - info.viewportStartOffset
        val bottom = box.bottom - bottomPad
        val g = grow
        return Rect(left - width * (g - 1f) / 2f, bottom - itemHeight * heightShare(selected) * g, left + width + width * (g - 1f) / 2f, bottom)
    }

    private fun risen(rect: Rect): Rect {
        val p = sunk?.invoke() ?: return rect
        if (p >= 1f || p < MIN_RISEN) return rect
        val x = rect.center.x
        return Rect(x - rect.width / 2f / p, rect.bottom - rect.height / p, x + rect.width / 2f / p, rect.bottom)
    }

    override val cursorKey: Any get() = when (val now = stand()) {
        Stand.Up -> if (fingered) FINGERED else selected
        else -> now
    }

    override fun activate(): Boolean {
        onActivate()
        return true
    }
}

/**
 * Notes where the finger is and where the last frame showed it: the fling takes the row on from there. A move
 * brought by a frame is dated [RESAMPLE_MS] before it; the ones the lift sends on are not.
 */
internal fun Modifier.touchClock(owner: ShelfOwner): Modifier = pointerInput(owner) {
    try {
        awaitPointerEventScope {
            var pointer: androidx.compose.ui.input.pointer.PointerId? = null
            while (true) {
                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == pointer && it.pressed }
                    ?: event.changes.firstOrNull { it.pressed }
                    ?: event.changes.firstOrNull { it.id == pointer } ?: continue
                if (change.id != pointer) owner.touchFrame = 0L
                pointer = change.id.takeIf { change.pressed }
                owner.pointerDown = change.pressed
                owner.touchX = change.position.x
                val frame = android.view.animation.AnimationUtils.currentAnimationTimeMillis()
                if (change.pressed && frame - change.uptimeMillis in RESAMPLE_MS - 2..RESAMPLE_MS + 2) {
                    owner.touchFrame = frame
                    owner.touchFrameX = change.position.x
                }
            }
        }
    } finally {
        owner.pointerDown = false
        owner.touchFrame = 0L
    }
}

/**
 * Where the row holds its game under a finger, in the items' own pixels: its middle, and near an end a point that
 * slides from the middle to the end's game while that game comes into view and the row runs out. The games an end
 * keeps from the middle are passed over one after the other on the way, the cursor and their growing with them:
 * held where each comes to rest, the cursor leapt from one to the next and the case grew at once. The slide starts
 * as the end's game shows its first pixel, the only moment the layout knows how far the end is: started from a
 * distance of its own, the point leapt a slot there. A row with less to scroll than both ends ask for runs the
 * point from its first game to its last over what it has; one with next to nothing to scroll has no point, and
 * keeps its game: any drag threw the cursor to its first or last.
 */
internal fun focusPoint(info: LazyListLayoutInfo): Float? {
    val items = info.visibleItemsInfo
    val first = items.firstOrNull() ?: return null
    val last = items.last()
    val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2f
    val atStart = first.index == 0
    val atEnd = last.index == info.totalItemsCount - 1
    val back = if (atStart) -first.offset.toFloat() else 0f
    val ahead = if (atEnd) (last.offset + last.size - (info.viewportEndOffset - info.afterContentPadding)).toFloat() else 0f
    val startAt = first.size / 2f
    val endAt = last.offset + last.size / 2f - ahead
    val lead = if (atStart) (middle - startAt).coerceAtLeast(0f) else 0f
    val tail = if (atEnd) (endAt - middle).coerceAtLeast(0f) else 0f
    // How much is left to scroll when an end's game shows its first pixel.
    val entry = (first.size + info.beforeContentPadding).toFloat()
    val exit = (last.size + info.afterContentPadding).toFloat()
    if (atStart && atEnd) {
        val run = back + ahead
        if (run < (first.size + info.mainAxisItemSpacing) / 2f) return null
        if (run < entry + exit) return startAt + (endAt - startAt) * (back / run).coerceIn(0f, 1f)
    }
    var at = middle
    if (atStart) at -= lead * (1f - back / entry).coerceIn(0f, 1f)
    if (atEnd) at += tail * (1f - ahead / exit).coerceIn(0f, 1f)
    return at
}

/** The game the row holds at its present scroll: the one nearest its [focusPoint], the [current] one when as near. */
private fun heldOf(state: LazyListState, current: Int): Int? {
    val info = state.layoutInfo
    val items = info.visibleItemsInfo.ifEmpty { return null }
    val at = focusPoint(info) ?: return current
    fun off(it: LazyListItemInfo): Float = abs(it.offset + it.size / 2f - at)
    val best = items.minBy { off(it) }
    val now = items.firstOrNull { it.index == current }
    return if (now != null && off(now) - off(best) < 1f) current else best.index
}

/** How far the row scrolls to hold each visible game in its middle, cut short where the row stops scrolling. */
private class Reach(info: LazyListLayoutInfo) {
    val items = info.visibleItemsInfo
    val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2f
    val back: Float
    val ahead: Float

    init {
        val first = items.firstOrNull()
        val last = items.lastOrNull()
        back = if (first != null && first.index == 0) -first.offset.toFloat() else Float.MAX_VALUE
        ahead = if (last != null && last.index == info.totalItemsCount - 1) (last.offset + last.size - (info.viewportEndOffset - info.afterContentPadding)).toFloat()
        else Float.MAX_VALUE
    }

    fun of(item: LazyListItemInfo): Float = (item.offset + item.size / 2f - middle).coerceIn(-back.coerceAtLeast(0f), ahead.coerceAtLeast(0f))
}

/**
 * Under a finger, how near game [index] stands to where the row holds its game: 1 there, 0 a slot away. The cases
 * grow and turn with their place instead of each popping as it becomes the selection.
 */
private fun focusAt(info: LazyListLayoutInfo, index: Int): Float? {
    val at = focusPoint(info) ?: return null
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return 0f
    return focusAt(item, info.mainAxisItemSpacing, at)
}

internal fun focusAt(item: LazyListItemInfo, spacing: Int, point: Float): Float {
    val f = (1f - abs(item.offset + item.size / 2f - point) / (item.size + spacing)).coerceIn(0f, 1f)
    return f * f * (3f - 2f * f)
}

/** Observable: a finger leads a carousel, from its first drag until the row rests on a game. */
internal object ShelfFinger {
    private val owners = mutableStateMapOf<ShelfOwner, Unit>()
    val down get() = owners.isNotEmpty()

    fun hold(owner: ShelfOwner) { owners[owner] = Unit }
    fun release(owner: ShelfOwner) { owners.remove(owner) }
}

/**
 * A finger lingering over the middle hands the selection on only once the next game is clearly nearer: switched at
 * the exact half-way, it flipped back and forth under a slow finger, each flip a new caption, sound and notch.
 */
private fun passed(info: LazyListLayoutInfo, current: Int, next: Int): Boolean {
    if (next == current) return true
    val at = focusPoint(info) ?: return false
    val items = info.visibleItemsInfo
    val cur = items.firstOrNull { it.index == current } ?: return true
    val nx = items.firstOrNull { it.index == next } ?: return true
    return abs(nx.offset + nx.size / 2f - at) + HANDOVER_SHARE * (cur.size + info.mainAxisItemSpacing) < abs(cur.offset + cur.size / 2f - at)
}

/** Where the row holds its game under a finger, in the row's pixels from the viewport's start, as [ShelfItem.centerX] counts. */
private fun restAt(info: LazyListLayoutInfo): Float? = focusPoint(info)?.let { it - info.viewportStartOffset }

/**
 * A finger's fling lands on a game in one motion. The game is the one the free fling would reach; the row runs there
 * from the finger's speed, slowing as `(1 - t/T)^2`, and stops exactly on it with nothing left to correct. The snap
 * fling before it let a free decay run and handed it to a spring: a second motion at the end of every fling.
 * A slow release, or one that would land behind, glides to the nearest game from the finger's speed.
 */
private class ShelfFling(
    private val state: LazyListState,
    private val decay: DecayAnimationSpec<Float>,
    private val flick: Float,
    private val touch: ShelfOwner,
    private val view: android.view.View,
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (touch.pointerDown) return 0f
        val carry = touch.carry
        val frameMs = 1000f / (view.display?.refreshRate?.takeIf { it > 0f } ?: 60f)
        // The frame the finger left in shows it only as far as its last sample, which can even stand behind where
        // the frame before had it, Android having run ahead of the samples: the row is taken now to where the finger
        // would have been shown, a frame's travel past the last one, or it lost up to a step there and caught as
        // every flick let go. That frame is the one being drawn when the lift is read inside it, else the next.
        val up = android.os.SystemClock.uptimeMillis()
        val clock = android.view.animation.AnimationUtils.currentAnimationTimeMillis()
        val leaving = when {
            touch.touchFrame == 0L || up - touch.touchFrame > 2 * frameMs -> 0L
            clock < up -> clock
            else -> touch.touchFrame + frameMs.toLong()
        }
        if (leaving != 0L && abs(initialVelocity) > SETTLED_SPEED) {
            val owed = touch.touchX - touch.touchFrameX + initialVelocity * (leaving - touch.touchFrame) / 1000f
            if (owed * initialVelocity > 0f && abs(owed) <= abs(initialVelocity) * frameMs / 1000f * 1.2f) carry.scroll(state) { scrollBy(owed) }
        }
        val info = state.layoutInfo
        val base = heldOf(state, touch.selected) ?: return 0f
        val from = info.visibleItemsInfo.firstOrNull { it.index == base } ?: return 0f
        val slot = from.size + info.mainAxisItemSpacing.toFloat()
        val baseLeft = Reach(info).of(from)
        val target = if (abs(initialVelocity) >= flick) {
            val travel = decay.calculateTargetValue(0f, initialVelocity)
            (base + ((travel - baseLeft) / slot).roundToInt()).coerceIn(0, info.totalItemsCount - 1)
        } else base
        var left = distanceTo(target) ?: (baseLeft + (target - base) * slot)
        if (abs(left) < 0.5f) return 0f
        val coasting = abs(initialVelocity) >= flick && left * initialVelocity > 0f
        val snapSpeed = abs(left) * SNAP_OMEGA
        var speed = if (coasting) initialVelocity else initialVelocity.coerceIn(-snapSpeed, snapSpeed)
        var last = 0L
        var finished = false
        while (!finished) withFrameNanos { now ->
            if (touch.pointerDown || !touch.fingered) {
                finished = true
                return@withFrameNanos
            }
            val dt = if (last == 0L) frameMs / 1000f else ((now - last) / 1e9f).coerceAtMost(0.064f)
            // Its first frame can be the very one the finger left in, already whole: the fling starts on the next.
            if (last == 0L && leaving != 0L && abs(now / 1_000_000 - leaving) <= 2 &&
                android.view.animation.AnimationUtils.currentAnimationTimeMillis() < android.os.SystemClock.uptimeMillis()
            ) {
                last = now
                return@withFrameNanos
            }
            last = now
            val step: Float
            var done = false
            if (coasting && left * speed > 0f && abs(speed) > SETTLED_SPEED) {
                // Distance R left at speed v, slowing as (1 - t/T)^2: T = 3R/v.
                val span = 3f * left / speed
                if (dt >= span) {
                    step = left
                    done = true
                } else {
                    val k = 1f - dt / span
                    step = left * (1f - k * k * k)
                    speed *= k * k
                }
            } else {
                val e = exp(-SNAP_OMEGA * dt)
                val c = SNAP_OMEGA * left - speed
                val next = (left + c * dt) * e
                speed = -(c - SNAP_OMEGA * (left + c * dt)) * e
                done = abs(next) < 0.5f && abs(speed) < SETTLED_SPEED
                step = if (done) left else left - next
            }
            val used = carry.scroll(state) { scrollBy(step) }
            // The row's end, reached early: it stops there.
            if (done || (abs(step) > 1f && abs(used) < abs(step) * 0.5f)) {
                carry.px = 0f
                finished = true
            } else left = distanceTo(target)?.let { it - carry.px } ?: (left - used)
        }
        return 0f
    }

    private fun distanceTo(index: Int): Float? {
        val info = state.layoutInfo
        return info.visibleItemsInfo.firstOrNull { it.index == index }?.let { Reach(info).of(it) }
    }
}

private class RowSpeed {
    var value = 0f
}

/**
 * How far the row has scrolled past what its layout shows. The list lays its games out on whole pixels and keeps
 * the rest of each scroll to itself: read from the layout alone, a glide's last steps came out as 1, 0, 1, 0 px,
 * and the cases, led by their own last step, shook a pixel either way as the row came to rest.
 */
internal class RowCarry {
    var px by mutableFloatStateOf(0f)

    /** Runs [scrollBy], a scroll of the row, and keeps what the layout did not move of it. */
    inline fun scroll(state: LazyListState, scrollBy: () -> Float): Float {
        val before = state.layoutInfo.visibleItemsInfo
        // Read before the scroll: the list moves these same items in place.
        val firstKey = before.firstOrNull()?.key
        val firstAt = before.firstOrNull()?.offset ?: 0
        val lastKey = before.lastOrNull()?.key
        val lastAt = before.lastOrNull()?.offset ?: 0
        val used = scrollBy()
        val after = state.layoutInfo.visibleItemsInfo
        val moved = after.firstOrNull { it.key == firstKey }?.let { firstAt - it.offset }
            ?: after.firstOrNull { it.key == lastKey }?.let { lastAt - it.offset }
        val next = if (moved == null) 0f else px + used - moved
        px = if (abs(next) <= 1f) next else 0f
        return used
    }
}

/**
 * The row chases one target on a critically damped spring: a new step moves the target and keeps the row's speed.
 * Not the desktop's first-order 105 ms chase, which jolts the speed at every step: under a held pad on the Thor the
 * carousel moved 7 times less smoothly than under a finger. 90 % of a step still takes 250 ms.
 */
private suspend fun glide(state: LazyListState, target: () -> Int, smooth: Boolean, speed: RowSpeed, carry: RowCarry) {
    if (!smooth) {
        speed.value = 0f
        while (true) {
            waitForShelfLayout(state)
            val info = state.layoutInfo
            val index = target().coerceIn(0, info.totalItemsCount - 1)
            if (info.visibleItemsInfo.any { it.index == index }) {
                state.scroll {
                    val delta = shelfDelta(state.layoutInfo, index, carry.px)
                    carry.scroll(state) { scrollBy(delta) }
                    carry.px = 0f
                }
                return
            }
            carry.px = 0f
            state.scrollToItem(index)
        }
    }

    waitForShelfLayout(state)
    if (abs(shelfDelta(state.layoutInfo, target(), carry.px)) <= 1f && abs(speed.value) < SETTLED_SPEED) {
        speed.value = 0f
        carry.px = 0f
        return
    }
    state.scroll {
        var last = 0L
        var done = false
        while (!done) withFrameNanos { now ->
            val info = state.layoutInfo
            if (info.visibleItemsInfo.isEmpty()) {
                done = true
                return@withFrameNanos
            }
            val delta = shelfDelta(info, target(), carry.px)
            val dt = if (last == 0L) 1f / 60f else ((now - last) / 1e9f).coerceAtMost(1f / 30f)
            last = now
            val k = exp(-GLIDE_OMEGA * dt)
            val c = GLIDE_OMEGA * delta - speed.value
            val next = (delta + c * dt) * k
            speed.value = -(c - GLIDE_OMEGA * (delta + c * dt)) * k
            val settled = abs(next) < 0.5f && abs(speed.value) < SETTLED_SPEED
            val step = if (settled) delta else delta - next
            val used = carry.scroll(state) { scrollBy(step) }
            done = settled || (abs(used) < 0.01f && abs(step) >= 0.01f)
        }
        speed.value = 0f
        carry.px = 0f
    }
}

private suspend fun waitForShelfLayout(state: LazyListState) {
    if (state.layoutInfo.visibleItemsInfo.isEmpty()) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
    }
}

private fun shelfDelta(info: LazyListLayoutInfo, index: Int, carry: Float): Float {
    if (info.visibleItemsInfo.isEmpty()) return 0f
    val reach = Reach(info)
    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
    // A target past the screen slides towards the centre from its estimated position.
    return (if (item != null) reach.of(item) else beyond(info, index, reach.middle)) - carry
}

/** How far game [index], not laid out yet, stands from the middle: the nearest visible game's, plus the slots between. */
private fun beyond(info: LazyListLayoutInfo, index: Int, middle: Float): Float {
    val items = info.visibleItemsInfo
    val near = items.minBy { abs(it.index - index) }
    val first = items.first()
    val last = items.last()
    val pitch = if (last.index > first.index) (last.offset - first.offset).toFloat() / (last.index - first.index)
    else (near.size + info.mainAxisItemSpacing).toFloat()
    return near.offset + near.size / 2f - middle + (index - near.index) * pitch
}

private const val GLIDE_OMEGA = 16f
/** A frame, and how far before its frame Android dates the finger's move it brings. */
private const val RESAMPLE_MS = 5L
private const val SNAP_OMEGA = 18f
private const val HANDOVER_SHARE = 0.12f
private const val RELEASE_FRAMES = 2
private val FINGERED = Any()
private val STANDING: () -> Stand = { Stand.Up }
private const val MIN_RISEN = 0.05f
private val RISEN: () -> Float = { 1f }
private val FLICK = 400.dp
private const val SETTLED_SPEED = 20f
private const val GROW = 1.15f

private data class RowStep(val selected: Int, val rows: Int, val fingered: Boolean, val list: Any?)

private const val REST_ALPHA = 0.58f
internal val SHELF_SPRING = androidx.compose.animation.core.CubicBezierEasing(0.34f, 1.3f, 0.64f, 1f)
internal val ShelfShape = RoundedCornerShape(12.dp)
private val ShelfRingShape = RoundedCornerShape(14.dp)
/** The neon cursor's soft glow beyond its band. */
private val HALO = 14.dp

/** The row's band over its tallest case grown: a PSP, Switch, Wii or PS2 case is the cover's full height, a DS or 3DS one a tenth less. */
internal fun shelfHeadroom(cover: Dp): Dp = ((cover * GROW) * 0.12f).coerceIn(4.dp, 24.dp) + HALO

/** The row's whole height for a [cover]: the selection grown, the cursor's band over it and under it. */
internal fun shelfBand(cover: Dp): Dp = cover * GROW + shelfHeadroom(cover) * 2

/** The largest cover whose row stands in [band]. */
internal fun coverIn(band: Dp): Dp = (band - (24.dp + HALO) * 2) / GROW

/** Tall retail cases leave less space between neighbouring covers. */
private fun slotShare(rom: Rom) = when (shelfModel(rom.console)) {
    "gamecube", "wii", "wiiu", "ps2" -> PS2_SLOT
    "psp", "switch" -> .69f
    else -> 1f
}

@JvmInline
internal value class ShelfEdge private constructor(private val fraction: Float) {
    // Borrow some of the gap for narrow cases, returning it before the slot is full.
    private val extra get() = 1.2f * fraction * (1f - fraction) * (1f - fraction)
    val scale get() = fraction + extra
    fun shift(width: Float) = width * ((1f - fraction) / 2f + extra * (0.5f + SPINE))

    companion object {
        private const val SPINE = 0.08f
        val Full = ShelfEdge(1f)
        fun fit(right: Float, width: Float): ShelfEdge {
            val span = width * (1f + SPINE)
            return if (right >= span || span <= 0f) Full else ShelfEdge((right / span).coerceAtLeast(0f))
        }
    }
}

internal fun shelfScale(rom: Rom) = if (rom.console == eu.emufii.app.library.Console.GBA) .92f else 1f

private fun entryScale(entry: ShelfEntry) = entry.rom?.let(::shelfScale) ?: MEDAL_SHARE

/** What the case takes of its slot's height: one wider than tall is drawn to the slot's width. */
private fun caseHeight(entry: ShelfEntry): Float {
    val solid = entry.rom?.console?.takeUnless { it.usesShelfIcon } ?: return entryScale(entry)
    return entryScale(entry) / FACE_ASPECT.getValue(shelfModel(solid)).coerceAtLeast(1f)
}

/** A medal's height, for a case's of one. */
private const val MEDAL_SHARE = 0.8f

private const val PS2_SLOT = 0.78f
private val ZONE_FOOT = 8.dp
private const val ROW_DEPTH = 2.5f
