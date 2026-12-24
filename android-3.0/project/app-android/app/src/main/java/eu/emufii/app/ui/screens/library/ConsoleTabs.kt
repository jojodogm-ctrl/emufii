package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.ui.Beat
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.components.SkeletonSheen
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.components.horizontalScrollFade
import eu.emufii.app.ui.components.skeleton
import eu.emufii.app.ui.components.skeletonStage
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.oledInk
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Oled
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.ShadowTone
import eu.emufii.app.ui.theme.TouchTarget
import eu.emufii.app.ui.theme.accentUi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A tab of the library: All games, the favourites, or one console. [shelved] is a pile no strip shows, opened from
 * the page: the games played online, a folder of the player's.
 */
internal data class LibraryTab(val console: Console? = null, val favorites: Boolean = false, val shelved: PileId? = null) {
    /** How the tab is stored in the player's order. */
    val token: String get() = when {
        shelved != null -> shelved.token
        favorites -> eu.emufii.app.settings.SettingsStore.TAB_FAVORITES
        console != null -> console.name
        else -> eu.emufii.app.settings.SettingsStore.TAB_ALL
    }

    /** Where [order] puts the tab; one it leaves out keeps its own place: All, then the favourites, then the consoles. */
    fun rankIn(order: List<String>): Int {
        val at = order.indexOf(token)
        if (at >= 0) return at
        return when {
            shelved != null -> order.size + Console.entries.size
            console == null && !favorites -> -2
            favorites -> -1
            else -> order.size + console!!.ordinal
        }
    }

    companion object {
        val All = LibraryTab()
        val Favorites = LibraryTab(favorites = true)

        /** The tab that opens [pile]. */
        fun of(pile: PileId): LibraryTab = when (pile) {
            PileId.Favorites -> Favorites
            is PileId.OfConsole -> LibraryTab(pile.console)
            else -> LibraryTab(shelved = pile)
        }
    }
}

/** A tab as the strips show it: what it opens and how many games it holds. */
internal class TabEntry(val tab: LibraryTab, val count: Int)

/**
 * Every tab in bumper order, the player's: All games, the favourites once one game is, and the consoles, wherever
 * they were put. The favourites stay out of the way until they mean something.
 */
internal fun tabEntries(consoles: List<ConsoleCount>, total: Int, favorites: Int, order: List<String>): List<TabEntry> = buildList {
    add(TabEntry(LibraryTab.All, total))
    if (favorites > 0) add(TabEntry(LibraryTab.Favorites, favorites))
    consoles.forEach { add(TabEntry(LibraryTab(it.console), it.count)) }
}.sortedBy { it.tab.rankIn(order) }

internal fun tabOrder(consoles: List<ConsoleCount>, favorites: Int, order: List<String>): List<LibraryTab> =
    tabEntries(consoles, 0, favorites, order).map { it.tab }

@Composable
internal fun TabEntry.label(): String = when {
    tab.favorites -> stringResource(R.string.library_tab_favorites)
    tab.console != null -> tab.console.label
    else -> stringResource(R.string.library_tab_all)
}

@Composable
private fun StripBumper(previous: Boolean, target: TabEntry, apps: AppTabs?, onSelect: (LibraryTab) -> Unit) {
    val destination = if (apps == null) target.label() else stringResource(
        if (apps.favoritesOnly) R.string.apps_tab_all else R.string.apps_tab_favorites
    )
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val accent = accentUi()
    val ink = MaterialTheme.colorScheme.onSurface
    val pad = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val pointsLeft = previous == (LocalLayoutDirection.current == LayoutDirection.Ltr)
    Box(
        Modifier.size(TouchTarget)
            .focusProperties { canFocus = false }
            .semantics { contentDescription = destination }
            .tap(interactionSource = source, indication = null, role = Role.Button) {
                if (apps == null) onSelect(target.tab) else apps.onPick(!apps.favoritesOnly)
            }
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = 21.dp.toPx()
                val glow = Brush.radialGradient(
                    listOf(accent.copy(alpha = if (pressed) 0.32f else 0.16f), Color.Transparent),
                    center = center, radius = radius
                )
                val keyWidth = if (pad) 30.dp.toPx() else 24.dp.toPx()
                val keyHeight = 22.dp.toPx()
                val key = RoundRect(
                    center.x - keyWidth / 2, center.y - keyHeight / 2,
                    center.x + keyWidth / 2, center.y + keyHeight / 2, CornerRadius(keyHeight / 2)
                )
                val sign = if (pointsLeft) -1f else 1f
                val dx = 2.7.dp.toPx() * sign
                val dy = 4.3.dp.toPx()
                val arrow = Path().apply {
                    moveTo(center.x - dx, center.y - dy)
                    lineTo(center.x + dx, center.y)
                    lineTo(center.x - dx, center.y + dy)
                }
                val line = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                onDrawBehind {
                    drawCircle(glow, radius)
                    drawOutline(Outline.Rounded(key), ink.copy(alpha = 0.06f))
                    drawOutline(Outline.Rounded(key), ink.copy(alpha = 0.14f), style = Stroke(0.75.dp.toPx()))
                    if (!pad) drawPath(arrow, accent, style = line)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (pad) KeyFace(
            stringResource(if (previous) R.string.library_bumper_left else R.string.library_bumper_right),
            22.dp, Color.Transparent, accent, 10.sp
        )
    }
}

/** A pill drawn [dx] and [dy] inside its bounds: the strip lays out 48 dp to the finger and draws smaller. */
internal class InsetPill(private val dx: Dp, private val dy: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val x = dx.toPx()
        val y = dy.toPx()
        Outline.Rounded(RoundRect(x, y, size.width - x, size.height - y, CornerRadius((size.height - y * 2) / 2f)))
    }
}

/** The open console's chip, from [left] to [right] in the tabs' row. */
private class ChipShape(private val left: Float, private val right: Float, private val inset: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(left, inset, right, size.height - inset, CornerRadius((size.height - inset * 2) / 2f)))
}

/** The strip's floor over the art: opaque, the picture under it never decides whether its names read. */
@Composable
internal fun stripFloor(): Color = if (oledInk()) Color.Black else wellInk(onGlass = false)

@Composable
private fun chipInk(): Color = when {
    oledInk() -> Color.Black
    LocalEmufiiDarkTheme.current -> CHIP_NIGHT
    else -> Color.White
}

@Composable
internal fun Modifier.selectorRim(shape: Shape, strength: Float = 1f): Modifier {
    val ink = MaterialTheme.colorScheme.onSurface
    val oled = oledInk()
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val edge = if (oled) {
            val hairline = Oled.hairline
            SolidColor(hairline.copy(alpha = (hairline.alpha * strength).coerceAtMost(1f)))
        } else Brush.verticalGradient(
            listOf(ink.copy(alpha = 0.22f * strength), ink.copy(alpha = 0.07f * strength))
        )
        val stroke = Stroke(1.dp.toPx() * strength)
        onDrawWithContent {
            drawContent()
            drawOutline(outline, edge, style = stroke)
        }
    }
}

@Composable
internal fun Modifier.stripPlate(shape: Shape = StripFloor, backdrop: Backdrop? = null, rim: Boolean = false): Modifier {
    val oled = oledInk()
    val fill = stripFloor()
    val surface = eu.emufii.app.ui.theme.themeSurfacePaint(eu.emufii.app.ui.theme.SurfaceNames.STRIP)
    val lifted = if (oled) this else this.shadow(STRIP_LIFT, shape, clip = false, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
    val plate = if (backdrop != null && !oled) lifted.drawBackdrop(
        backdrop = backdrop, shape = { shape }, effects = { blur(12.dp.toPx()) }, highlight = null, shadow = null
    ) else lifted
    val face = if (backdrop != null && !oled) fill.copy(alpha = 0.74f) else fill
    val framed = if (oled || rim) plate.selectorRim(shape) else plate
    return framed.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind {
            drawOutline(outline, face)
            surface?.draw(this, outline)
        }
    }
}

/** The apps' two shelves as the strip names them, in the consoles' place while the apps show. */
internal data class AppTabs(val all: Int, val favorites: Int, val favoritesOnly: Boolean, val onPick: (favoritesOnly: Boolean) -> Unit)

/**
 * The one-screen strip's consoles, the panel's shelves made small: a floor of their own over the art, the open one a
 * raised chip sliding between them. Every tab is the strip's full 48 dp to the finger. [away], the apps show: their
 * two tabs take the consoles' place inside the same plate, which keeps the consoles' size, so nothing beside it moves.
 */
@Composable
internal fun ConsoleStripTabs(
    consoles: List<ConsoleCount>,
    total: Int,
    favorites: Int,
    order: List<String>,
    selected: LibraryTab,
    onSelect: (LibraryTab) -> Unit,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.5.sp,
    peek: Dp = 14.dp,
    away: Boolean = false,
    apps: AppTabs? = null,
    backdrop: Backdrop? = null,
) {
    val tabs = remember(consoles, total, favorites, order) { tabEntries(consoles, total, favorites, order) }
    val here = animateFloatAsState(if (away) 0f else 1f, beat(STRIP_SWAP_MS), label = "strip-here")
    // The apps' tabs are there only while they show: their placeholders' clock stops with them.
    var appsLaid by remember { mutableStateOf(away) }
    LaunchedEffect(away) {
        if (away) appsLaid = true else {
            snapshotFlow { here.value }.first { it >= 1f }
            appsLaid = false
        }
    }
    val selectedIndex = tabs.indexOfFirst { it.tab == selected }.coerceAtLeast(0)
    val activeApps = apps.takeIf { away }
    val peekPx = with(androidx.compose.ui.platform.LocalDensity.current) { peek.toPx() }
    val scroll = rememberScrollState()
    val slots = remember { mutableStateMapOf<Int, Rect>() }
    val chip = rememberStripChip(slots[selectedIndex], scroll, peekPx)
    // Where LB and RB together grow the order card from.
    BoxWithConstraints(modifier.height(TouchTarget).onGloballyPositioned { ConsoleOrder.strip = it.boundsInRoot() }) {
        val showBumpers = maxWidth >= 192.dp && (tabs.size > 1 || activeApps != null)
        Box(Modifier.matchParentSize().stripPlate(ConsoleFloor, backdrop, rim = true))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showBumpers) {
                StripBumper(true, tabs[(selectedIndex - 1 + tabs.size) % tabs.size], activeApps, onSelect)
            }
            Box(
                Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = FLOOR_GAP)
                    .horizontalScrollFade(scroll) { here.value }
            ) {
                // Kept laid out under the apps' tabs: the plate is as wide as its consoles whichever shows.
                Box(
                    Modifier
                        .graphicsLayer {
                            alpha = here.value
                            translationY = (here.value - 1f) * SWAP_SLIDE.toPx()
                        }
                        .horizontalScroll(scroll, enabled = !away)
                ) {
                    ChipPlate(chip, Modifier.matchParentSize())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        tabs.forEachIndexed { i, entry ->
                            key(entry.tab) {
                                StripTab(
                                    label = entry.label(),
                                    count = entry.count,
                                    selected = i == selectedIndex && !away,
                                    fontSize = fontSize,
                                    enabled = !away,
                                    onClick = { onSelect(entry.tab) },
                                    modifier = Modifier.onGloballyPositioned { slots[i] = it.boundsInParent() }.slideOnReorder()
                                )
                            }
                        }
                    }
                }
                if (appsLaid && apps != null) AppStripTabs(
                    tabs = apps,
                    live = away,
                    fontSize = fontSize,
                    peekPx = peekPx,
                    modifier = Modifier.matchParentSize().graphicsLayer {
                        alpha = 1f - here.value
                        translationY = here.value * SWAP_SLIDE.toPx()
                    }
                )
            }
            if (showBumpers) {
                StripBumper(false, tabs[(selectedIndex + 1) % tabs.size], activeApps, onSelect)
            }
        }
    }
}

private class StripChip {
    val left = Animatable(Float.NaN)
    val right = Animatable(Float.NaN)
}

/** The raised chip under the open tab at [target], in the tabs' row: it slides to it, and the row scrolls it into view. */
@Composable
private fun rememberStripChip(target: Rect?, scroll: ScrollState, peekPx: Float): StripChip {
    val moving = rememberAnimationsEnabled()
    val chip = remember { StripChip() }
    val viewport = scroll.viewportSize
    LaunchedEffect(target, viewport, peekPx, moving) {
        val r = target ?: return@LaunchedEffect
        if (chip.left.value.isNaN() || !moving) {
            chip.left.snapTo(r.left)
            chip.right.snapTo(r.right)
        } else {
            val spec = tween<Float>(Beat.INDICATOR, easing = Ease.Rail)
            launch { chip.left.animateTo(r.left, spec) }
            launch { chip.right.animateTo(r.right, spec) }
        }
        if (viewport <= 0) return@LaunchedEffect
        val peek = peekPx.coerceAtMost(((viewport - r.width) / 2f).coerceAtLeast(0f))
        val to = when {
            r.width >= viewport -> r.left
            r.left - peek < scroll.value -> r.left - peek
            r.right + peek > scroll.value + viewport -> r.right + peek - viewport
            else -> return@LaunchedEffect
        }
        val at = to.toInt().coerceIn(0, scroll.maxValue)
        if (moving) scroll.animateScrollTo(at, tween(Beat.INDICATOR, easing = Ease.Rail)) else scroll.scrollTo(at)
    }
    return chip
}

@Composable
private fun ChipPlate(chip: StripChip, modifier: Modifier) {
    val oled = oledInk()
    val accent = accentUi()
    val ink = accent.copy(alpha = if (oled) 0.14f else 0.17f).compositeOver(chipInk())
    val rim = if (oled) accent.copy(alpha = 0.22f).compositeOver(CHIP_RIM_OLED) else accent.copy(alpha = 0.42f)
    Box(
        modifier
            .graphicsLayer {
                val l = chip.left.value
                if (l.isNaN()) return@graphicsLayer
                shape = ChipShape(l, chip.right.value, CHIP_INSET.toPx())
                clip = false
                shadowElevation = if (oled) 0f else CHIP_LIFT.toPx()
                ambientShadowColor = ShadowTone.ambient
                spotShadowColor = ShadowTone.spot
            }
            .drawBehind {
                val l = chip.left.value
                if (l.isNaN()) return@drawBehind
                val outline = ChipShape(l, chip.right.value, CHIP_INSET.toPx()).createOutline(size, layoutDirection, this)
                drawOutline(outline, ink)
                drawOutline(outline, rim, style = Stroke(1.dp.toPx()))
            }
    )
}

/** All apps and the favourites on the consoles' plate, then placeholders over what is left of its width. */
@Composable
private fun AppStripTabs(tabs: AppTabs, live: Boolean, fontSize: TextUnit, peekPx: Float, modifier: Modifier) {
    val sheen = rememberSkeletonSheen()
    val scroll = rememberScrollState()
    val slots = remember { mutableStateMapOf<Int, Rect>() }
    val chip = rememberStripChip(slots[if (tabs.favoritesOnly) 1 else 0], scroll, peekPx)
    Layout(
        content = {
            Box(Modifier.horizontalScroll(scroll, enabled = live)) {
                ChipPlate(chip, Modifier.matchParentSize())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StripTab(
                        label = stringResource(R.string.apps_tab_all),
                        count = tabs.all,
                        selected = !tabs.favoritesOnly,
                        fontSize = fontSize,
                        enabled = live,
                        onClick = { tabs.onPick(false) },
                        modifier = Modifier.onGloballyPositioned { slots[0] = it.boundsInParent() }
                    )
                    StripTab(
                        label = stringResource(R.string.apps_tab_favorites),
                        count = tabs.favorites,
                        selected = tabs.favoritesOnly,
                        fontSize = fontSize,
                        enabled = live,
                        onClick = { tabs.onPick(true) },
                        modifier = Modifier.onGloballyPositioned { slots[1] = it.boundsInParent() }
                    )
                }
            }
            StripRest(sheen)
        },
        modifier = modifier
    ) { measurables, constraints ->
        val shelves = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val rest = measurables[1].measure(Constraints.fixed((constraints.maxWidth - shelves.width).coerceAtLeast(0), constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) {
            shelves.place(0, (constraints.maxHeight - shelves.height) / 2)
            rest.place(shelves.width, 0)
        }
    }
}

/** Placeholders to the plate's end: the last one takes what is left, never cut by the edge. */
@Composable
private fun StripRest(sheen: SkeletonSheen) {
    Layout(
        content = { repeat(REST_BLOCKS.size) { Box(Modifier.skeleton(sheen)) } },
        modifier = Modifier.skeletonStage(sheen)
    ) { measurables, constraints ->
        val bar = REST_BAR.roundToPx()
        val gap = REST_GAP.roundToPx()
        val edge = REST_EDGE.roundToPx()
        var x = edge
        val placed = ArrayList<Pair<Placeable, Int>>()
        for ((i, block) in measurables.withIndex()) {
            val left = constraints.maxWidth - edge - x
            if (left < REST_LEAST.roundToPx()) break
            val w = REST_BLOCKS[i].roundToPx().let { if (left - it - gap < REST_LEAST.roundToPx()) left else it }
            placed += block.measure(Constraints.fixed(w, bar)) to x
            x += w + gap
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placed.forEach { (block, at) -> block.place(at, (constraints.maxHeight - bar) / 2) }
        }
    }
}

@Composable
private fun StripTab(label: String, count: Int, selected: Boolean, fontSize: TextUnit, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = accentUi()
    val text by animateColorAsState(if (selected) ink else ink.copy(alpha = STRIP_REST), beat(200), label = "strip-tab-ink")
    val number by animateColorAsState(if (selected) accent else ink.copy(alpha = 0.65f), beat(200), label = "strip-tab-count")
    val badge by animateColorAsState(if (selected) accent.copy(alpha = 0.13f) else Color.Transparent, beat(200), label = "strip-count-fill")
    Box(
        modifier
            .height(TouchTarget)
            .widthIn(min = TouchTarget)
            .semantics { this.selected = selected }
            .focusProperties { canFocus = false }
            .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = fontSize, fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold, color = text, maxLines = 1)
            Text(
                count.toString(),
                fontSize = fontSize * 0.85f,
                fontWeight = FontWeight.Bold,
                color = number,
                maxLines = 1,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                modifier = Modifier.background(badge, PillShape).padding(horizontal = 5.dp),
            )
        }
    }
}

/** Y's hint over the art, on the consoles' floor. Shown to the finger too, with dots for the key: it opens what Y opens. */
@Composable
internal fun StripOptions(pad: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, label: Boolean = true) {
    val ink = MaterialTheme.colorScheme.onSurface
    val floor = stripFloor()
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed) 1f else 0f, Motion.press(), label = "options-press")
    Row(
        modifier
            .height(TouchTarget)
            .graphicsLayer {
                val s = 1f - PRESS_DROP * sink
                scaleX = s
                scaleY = s
            }
            .stripPlate(if (label) StripFloor else StripDisc)
            .focusProperties { canFocus = false }
            .tap(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            // Without its word, a disc the apps' size.
            .padding(start = if (label) FLOOR_INSET else (TouchTarget - KEY_DISC) / 2, end = if (label) 15.dp else (TouchTarget - KEY_DISC) / 2),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (pad) KeyFace("Y", KEY_DISC, ink, floor, 12.sp) else MoreDots(ink, floor)
        if (label) Text(stringResource(R.string.library_hint_multi), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
    }
}

/**
 * What the row under it shows, on the plate the consoles had: the open pile's name and how many games it holds, or the
 * way [down] to the page when the row is every game; the apps' shelf while they show.
 */
@Composable
internal fun StripPage(label: String, count: Int?, backdrop: Backdrop, onClick: () -> Unit, modifier: Modifier = Modifier, down: Boolean = true) {
    val ink = MaterialTheme.colorScheme.onSurface
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed) 1f else 0f, Motion.press(), label = "page-press")
    Row(
        modifier
            .height(TouchTarget)
            .graphicsLayer {
                val s = 1f - PRESS_DROP * sink
                scaleX = s
                scaleY = s
            }
            .stripPlate(StripFloor, backdrop)
            .focusProperties { canFocus = false }
            .tap(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (down) Canvas(Modifier.size(11.dp, 6.dp)) {
            val w = 1.8.dp.toPx()
            drawLine(ink, Offset(0f, 0f), Offset(size.width / 2f, size.height), w, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(ink, Offset(size.width / 2f, size.height), Offset(size.width, 0f), w, androidx.compose.ui.graphics.StrokeCap.Round)
        }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
        if (count != null) Text(count.toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink.copy(alpha = 0.62f), maxLines = 1)
    }
}

@Composable
private fun MoreDots(disc: Color, dot: Color) {
    Canvas(Modifier.size(KEY_DISC)) {
        drawCircle(disc)
        val r = 1.7.dp.toPx()
        val step = 5.dp.toPx()
        for (i in -1..1) drawCircle(dot, r, center + Offset(i * step, 0f))
    }
}

/** 36 dp drawn in the 48 dp row; the chip 3 dp inside it, the key disc concentric with its rounded end. */
internal val FLOOR_INSET = 6.dp
private val CHIP_INSET = 9.dp
private val FLOOR_GAP = 3.dp
private val KEY_DISC = 24.dp
private val STRIP_LIFT = 6.dp
private val CHIP_LIFT = 3.dp
private val CHIP_NIGHT: Color get() = themeColor("library.console-tabs.chip-night", 0xFF2A2638)
private val CHIP_RIM_OLED: Color get() = themeColor("library.console-tabs.chip-rim-oled", 0x3DFFFFFF)
private const val STRIP_REST = 0.78f
private const val STRIP_SWAP_MS = 220
private val SWAP_SLIDE = 5.dp
private val REST_BLOCKS = listOf(58.dp, 44.dp, 72.dp, 50.dp, 64.dp, 46.dp, 70.dp, 54.dp)
private val REST_BAR = 10.dp
private val REST_GAP = 18.dp
private val REST_LEAST = 26.dp
private val REST_EDGE = 14.dp
private const val PRESS_DROP = 0.03f
internal val StripFloor: Shape = InsetPill(0.dp, FLOOR_INSET)
private val ConsoleFloor: Shape = InsetPill(0.dp, 4.dp)
internal val StripDisc: Shape = InsetPill(FLOOR_INSET, FLOOR_INSET)
