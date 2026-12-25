package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.Rim
import eu.emufii.app.ui.drawRim
import eu.emufii.app.ui.rim
import eu.emufii.app.ui.theme.Day
import eu.emufii.app.ui.theme.themeColor

import androidx.compose.ui.layout.layout
import androidx.compose.foundation.clickable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.ui.Frost
import eu.emufii.app.ui.LocalOnGlass
import eu.emufii.app.ui.PopupMotion
import eu.emufii.app.ui.PopupClock
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostPane
import eu.emufii.app.ui.grownPlate
import eu.emufii.app.ui.plateShadow
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.SurfacePaint
import kotlinx.coroutines.flow.first

/** What the panel's cards share, so they read as one family. */
internal object PopupTokens {
    val plateCorner = 15.dp
    val itemCorner = 10.dp
    const val VEIL = 0.62f
    val veilInk: Color get() = themeColor("library.popups.veil", 0xFF06050A)
}

@Composable
internal fun plateInk(): Color = when {
    LocalEmufiiOledTheme.current && LocalEmufiiDarkTheme.current -> Color.Black
    LocalEmufiiDarkTheme.current -> Night.label
    else -> Color.White
}

/** On a frosted plate the well is a shade of it, the picture still showing through: its own ink stood there as a block. */
@Composable
internal fun wellInk(onGlass: Boolean = LocalOnGlass.current): Color {
    val glass = onGlass && frost() != null
    return when {
        LocalEmufiiOledTheme.current && LocalEmufiiDarkTheme.current -> themeColor("library.popups.well-oled", 0xFF0F0F10)
        glass && LocalEmufiiDarkTheme.current -> Night.floor.copy(alpha = WELL_NIGHT)
        glass -> Day.ink.copy(alpha = WELL_DAY)
        LocalEmufiiDarkTheme.current -> themeColor("library.popups.well-dark", 0xFF17151F)
        else -> themeColor("library.popups.well-light", 0xFFF1EFEA)
    }
}

/** What lifts the choice taken off a glass: a light laid over it, where a plate's own shade would sink it. */
@Composable
internal fun raisedInk(): Color = if (LocalEmufiiDarkTheme.current) Color.White.copy(alpha = 0.16f) else Color.White

/** The tint that gives this colour once laid over [plate]. */
internal fun Color.tintOver(plate: Color): Color {
    fun part(own: Float, under: Float) = (under + (own - under) / WELL_ON_GLASS).coerceIn(0f, 1f)
    return Color(part(red, plate.red), part(green, plate.green), part(blue, plate.blue), WELL_ON_GLASS)
}

private const val WELL_ON_GLASS = 0.5f
private const val WELL_NIGHT = 0.34f
private const val WELL_DAY = 0.06f

@Composable
internal fun PopupHeader(title: String, count: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, Modifier.weight(1f, fill = false), fontSize = 17.sp, fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.size(3.dp).clip(CircleShape).background(themeColor("library.popups.background", 0xFF6F6884)))
        Text(
            count,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
internal fun PopupFooter(vararg hints: Pair<String, String>, labelColor: Color? = null) {
    // A hint that comes and goes with the cursor recentred the row in one frame: the two rows cross instead.
    val moving = eu.emufii.app.ui.rememberAnimationsEnabled()
    androidx.compose.animation.Crossfade(
        hints.toList(),
        Modifier.fillMaxWidth(),
        animationSpec = if (moving) androidx.compose.animation.core.tween(FOOTER_SWAP_MS) else androidx.compose.animation.core.snap(),
        label = "popup-footer"
    ) { shown ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            shown.forEach { (key, label) -> PopupHint(key, label, labelColor) }
        }
    }
}

private const val FOOTER_SWAP_MS = 180

@Composable
internal fun PopupHint(key: String, label: String, labelColor: Color? = null) {
    // Without a pad, B is the hint itself: a tap goes back exactly as the button would.
    val touch = if (key == "B") Modifier
        .focusProperties { canFocus = false }
        .clickable(remember { MutableInteractionSource() }, indication = null) { eu.emufii.app.ui.nav.Nav.back() }
    else Modifier
    Row(touch, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        KeyFace(
            key,
            20.dp,
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
            MaterialTheme.colorScheme.onSurfaceVariant,
            10.5.sp
        )
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = labelColor ?: if (LocalEmufiiDarkTheme.current)
                themeColor("library.popups.hint", MaterialTheme.colorScheme.onSurfaceVariant.toArgb().toLong())
            else themeColor("library.popups.hint", 0xFF6A6480),
            maxLines = 1
        )
    }
}

/** The plate's lit top edge and its theme's dressing, inside the outline [r] it has at the moment. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.platePaint(r: RoundRect, surface: eu.emufii.app.ui.theme.SurfacePaint?, edge: Color, rim: Rim?) {
    surface?.draw(this)
    drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.035f), 1f to Color.Transparent, startY = r.top, endY = r.top + 40.dp.toPx()))
    // Color.Transparent is black at alpha 0: lifted to 0.55 it drew a dark hairline across the plate's top.
    if (edge.alpha > 0f) drawRect(edge.copy(alpha = 0.55f), Offset(r.left, r.top), Size(r.width, 1.dp.toPx()))
    if (rim != null) drawRim(rim, Outline.Rounded(r))
}

// ---------------------------------------------------------------------------------------------------------------
// Bibliothèque: a card grown out of the Select hint.

/** A row that holds Left and Right itself: they turn its value, Up and Down leave it as from any other row. */
internal class CycleOwner : NavOwner() {
    var turn: (Int) -> Unit = {}
    var onActivate: () -> Unit = {}
    override val rests: Boolean get() = false
    override fun move(dir: NavDir): Boolean = when (dir) {
        NavDir.Left -> { turn(-1); true }
        NavDir.Right -> { turn(1); true }
        else -> false
    }
    override fun origin(): Rect? = containerBounds()
    override fun activate(): Boolean {
        onActivate()
        return true
    }
}

internal enum class CardEntrance { Grow, Fade, Notch }

private class CardOutline(private val rect: RoundRect) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rounded(rect)
}

@Composable
private fun Modifier.revealedCard(
    clock: PopupClock,
    notch: Rect?,
    fill: Color,
    surface: SurfacePaint?,
    edge: Color,
    rim: Rim?,
    frost: Frost?,
): Modifier {
    var position by remember { mutableStateOf(Offset.Zero) }
    val corner = PopupTokens.plateCorner
    val shape = remember { RoundedCornerShape(corner) }
    val outline: (Size, Float) -> RoundRect = { size, radius ->
        val full = Rect(Offset.Zero, size)
        val bounds = if (notch == null || clock.grown >= 1f) full else {
            val y = if (notch.center.y < position.y + full.center.y) 0f else size.height
            val left = (notch.left - position.x).coerceIn(0f, size.width)
            val right = (notch.right - position.x).coerceIn(left, size.width)
            lerp(Rect(left, y, right, y), full, clock.grown)
        }
        RoundRect(bounds, CornerRadius(minOf(radius, bounds.minDimension / 2f)))
    }
    return this
        .then(if (notch == null) Modifier else Modifier.onGloballyPositioned { position = it.positionInRoot() })
        .graphicsLayer {
            val progress = clock.grown
            alpha = progress
            this.shape = if (notch == null || progress >= 1f) shape else CardOutline(outline(size, corner.toPx()))
            clip = true
            translationY = if (notch == null) 0f else {
                val gap = if (notch.center.y < position.y + size.height / 2f) notch.bottom - position.y
                    else notch.top - position.y - size.height
                gap * (1f - progress)
            }
            plateShadow(progress)
        }
        .frostPane(frost) { shape }
        .background(frost?.face?.brush() ?: SolidColor(fill))
        .drawBehind { platePaint(outline(size, corner.toPx()), surface, edge, rim) }
}

/**
 * A card grown out of [anchor] (root pixels), or out of its own middle without one, then its rows; leaving, the rows
 * first, then the card folds back into it: [PopupMotion]. Its stops take the cursor at once, the ring waits for the
 * rows.
 */
@Composable
internal fun GrowCard(
    open: Boolean,
    anchor: Rect?,
    edge: Color,
    onProgress: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
    prepared: Boolean = false,
    entrance: CardEntrance = CardEntrance.Grow,
    clock: PopupClock = eu.emufii.app.ui.rememberPopupClock(open),
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (onProgress != null) LaunchedEffect(clock) { androidx.compose.runtime.snapshotFlow { clock.value }.collect(onProgress) }
    val opened = androidx.compose.runtime.rememberUpdatedState(open)
    val outer = eu.emufii.app.ui.nav.LocalNavHold.current
    val hold = remember(outer) { androidx.compose.runtime.derivedStateOf { outer?.value == true || !opened.value || !clock.settled } }
    val gone by remember { androidx.compose.runtime.derivedStateOf { clock.gone } }
    if (!open && gone && !prepared) return
    var room by remember { mutableStateOf(Dp.Unspecified) }
    val surface = eu.emufii.app.ui.theme.themeSurfacePaint(eu.emufii.app.ui.theme.SurfaceNames.CARD)
    val frost = frost()
    val rim = rim(frost)
    val fill = plateInk()
    val plate = when (entrance) {
        CardEntrance.Grow -> Modifier.grownPlate(clock, { anchor }, PopupTokens.plateCorner, fill, frost = frost, spill = true) { platePaint(it, surface, edge, rim) }
        CardEntrance.Fade -> Modifier.revealedCard(clock, null, fill, surface, edge, rim, frost)
        CardEntrance.Notch -> Modifier.revealedCard(clock, anchor, fill, surface, edge, rim, frost)
    }
    Box(
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    if (opened.value || !gone) placeable.place(0, 0)
                }
            }
            .then(plate)
    ) {
        val nav = eu.emufii.app.ui.nav.LocalNavLayer.current.takeUnless { prepared && !open }
        androidx.compose.runtime.CompositionLocalProvider(
            eu.emufii.app.ui.nav.LocalNavLayer provides nav,
            eu.emufii.app.ui.nav.LocalNavHold provides hold,
            LocalCardRoom provides room,
            LocalOnGlass provides true,
        ) {
            Column(
                Modifier
                    .then(if (entrance == CardEntrance.Notch) Modifier.graphicsLayer {
                        alpha = clock.rowsLight * ((clock.grown - 0.88f) / 0.12f).coerceIn(0f, 1f)
                    } else Modifier)
                    .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp)
                    .layout { measurable, constraints ->
                        if (constraints.hasBoundedHeight) constraints.maxHeight.toDp().let { if (it != room) room = it }
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
                verticalArrangement = Arrangement.spacedBy(5.dp),
                content = content
            )
        }
    }
}

/** The height a grown card's rows have at most, from the room its host leaves it; unspecified outside a card. */
internal val LocalCardRoom = androidx.compose.runtime.compositionLocalOf { Dp.Unspecified }

/** The arrows are silent: [cycle] plays its own sound, the menu-sounds line the new pack's click. */
@Composable
internal fun CycleValue(entry: MenuEntry, cycle: (Int) -> Unit, enabled: Boolean = true) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    var last by remember { mutableIntStateOf(entry.step) }
    val forward = entry.step >= last || (last == entry.steps - 1 && entry.step == 0)
    LaunchedEffect(entry.step) { last = entry.step }
    // The arrows stay put: the value's slot is as wide as its longest choice, or the longest seen when they are unknown.
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = LocalDensity.current
    val valueStyle = androidx.compose.material3.LocalTextStyle.current.merge(fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold)
    val widest = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val wanted = remember(entry.values, entry.value) {
        (entry.values + entry.value.orEmpty()).maxOf { measurer.measure(it, valueStyle, maxLines = 1).size.width.toFloat() }
    }
    if (wanted > widest.floatValue) widest.floatValue = wanted
    val slot = with(density) { widest.floatValue.toDp() }.coerceIn(70.dp, VALUE_SLOT_MAX)
    Row(
        if (enabled) Modifier else Modifier.alpha(BLOCKED_ALPHA),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("‹", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = secondary, modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled) { cycle(-1) })
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedContent(
                targetState = entry.value.orEmpty(),
                transitionSpec = {
                    val dir = if (forward) 1 else -1
                    (slideInVertically(tween(VALUE_IN_MS)) { dir * it / 2 } + fadeIn(tween(VALUE_IN_MS))) togetherWith
                        (slideOutVertically(tween(VALUE_OUT_MS)) { -dir * it / 2 } + fadeOut(tween(VALUE_OUT_MS)))
                },
                contentAlignment = Alignment.Center,
                label = "sort-value"
            ) { value ->
                Text(value, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(slot))
            }
            StepDots(entry.step, entry.steps, small = true)
        }
        Text("›", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = secondary, modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled) { cycle(1) })
    }
}

private val VALUE_SLOT_MAX = 170.dp
internal const val BLOCKED_ALPHA = 0.42f

@Composable
internal fun StepDots(at: Int, of: Int, small: Boolean) {
    if (of <= 1) return
    val on = MaterialTheme.colorScheme.onSurfaceVariant
    val off = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val d = if (small) 2.5.dp else 4.dp
    Row(horizontalArrangement = Arrangement.spacedBy(d), verticalAlignment = Alignment.CenterVertically) {
        repeat(of) { i ->
            Box(Modifier.width(if (i == at) d * 3 else d).height(d).clip(CircleShape).background(if (i == at) on else off))
        }
    }
}

private const val VALUE_IN_MS = 160
private const val VALUE_OUT_MS = 140
internal const val RING_AT = PopupMotion.RING_AT
private val CARD_WIDTH = 360.dp
private val ROW_HEIGHT = 38.dp
