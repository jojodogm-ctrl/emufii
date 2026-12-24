package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.theme.themeColor

import eu.emufii.app.ui.components.fadingScroll
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.PopupMotion
import eu.emufii.app.ui.ShadowsFollow
import eu.emufii.app.ui.nav.LocalNavHold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.CompositingStrategy
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.SkyPlate
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.ink
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.CardShape
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.Oled
import eu.emufii.app.ui.theme.accentUi
import kotlin.math.roundToInt
import eu.emufii.app.ui.plateFade

internal enum class EntryTone { Play, Social, Plain }

/** One line of a menu; [gapBefore] opens a new group. */
internal class MenuEntry(
    val label: String,
    val tone: EntryTone = EntryTone.Plain,
    val gapBefore: Boolean = false,
    val glyph: DrawScope.(Color) -> Unit,
    val onClick: () -> Unit,
    /** Housekeeping (icon, rename, hide…): a tile in the bottom row of the large menu, under the actions. */
    val secondary: Boolean = false,
    /** A row that turns a value in place (the sort): Left and Right step it, A steps it forward. */
    val cycle: ((Int) -> Unit)? = null,
    val cycleLabel: String? = null,
    val value: String? = null,
    val step: Int = 0,
    val steps: Int = 0,
    val values: List<String> = emptyList(),
)

/**
 * A menu over the page, opening from [anchor] (a cover's window bounds) or centred without one. Opaque, its own
 * navigator layer: B closes it, the cursor lands on its first line. Kept composed with [shown] false, it plays its
 * way out; [onGone] then says when to drop it.
 */
@Composable
internal fun MenuSheet(
    rom: Rom?,
    title: String,
    subtitle: String?,
    entries: List<MenuEntry>,
    anchor: Rect?,
    onDismiss: () -> Unit,
    columns: Int = 1,
    shown: Boolean = true,
    onGone: () -> Unit = {},
) {
    // Over the whole app, rail included, as the game's card is: laid out in the page, the shade stopped at the rail.
    val locals = androidx.compose.runtime.currentCompositionLocalContext
    eu.emufii.app.ui.OverAll {
        CompositionLocalProvider(locals) {
            CompositionLocalProvider(eu.emufii.app.ui.LocalSharedMotion provides null) {
                eu.emufii.app.ui.GlassPane { MenuOverPage(rom, title, subtitle, entries, anchor, onDismiss, columns, shown, onGone) }
            }
        }
    }
}

@Composable
private fun MenuOverPage(
    rom: Rom?,
    title: String,
    subtitle: String?,
    entries: List<MenuEntry>,
    anchor: Rect?,
    onDismiss: () -> Unit,
    columns: Int,
    shown: Boolean,
    onGone: () -> Unit,
) {
    val moving = rememberAnimationsEnabled()
    val open = remember { Animatable(if (moving) 0f else 1f) }
    LaunchedEffect(shown) {
        if (shown) {
            if (moving) {
                PopupMotion.warm()
                open.animateTo(1f, PopupMotion.opening())
            } else open.snapTo(1f)
        } else {
            if (moving) open.animateTo(0f, PopupMotion.closing()) else open.snapTo(0f)
            onGone()
        }
    }
    val live = androidx.compose.runtime.rememberUpdatedState(shown)
    val origin = remember { floatArrayOf(0f, 0f) }
    val fromBelow = remember { mutableFloatStateOf(1f) }
    val hold = remember { derivedStateOf { !live.value || open.value < PopupMotion.RING_AT } }
    NavLayer(onBack = { if (shown) onDismiss() }) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned {
                    val at = it.positionInWindow()
                    origin[0] = at.x
                    origin[1] = at.y
                }
        ) {
            // The veil alone fades: with the plate inside its layer, the whole screen went through an offscreen buffer.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = open.value.coerceIn(0f, 1f); compositingStrategy = CompositingStrategy.ModulateAlpha }
                    .background(SCRIM)
                    .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            )
            CompositionLocalProvider(LocalNavHold provides hold) {
            ShadowsFollow({ PopupMotion.shadowAt(open.value) }) {
            MenuPlate(
                rom = rom,
                title = title,
                subtitle = subtitle,
                entries = entries,
                columns = columns,
                width = if (columns > 1) 460.dp else 300.dp,
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val margin = 12.dp.roundToPx()
                        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            val w = placeable.width
                            val h = placeable.height
                            val a = anchor
                            val x: Int
                            val y: Int
                            if (a == null) {
                                x = (constraints.maxWidth - w) / 2
                                y = (constraints.maxHeight - h) / 2
                            } else {
                                val cx = a.center.x - origin[0]
                                x = (cx - w / 2f).roundToInt()
                                val above = a.top - origin[1] - h - margin
                                val below = a.bottom - origin[1] + margin
                                y = when {
                                    above >= margin -> above.roundToInt().also { fromBelow.floatValue = 1f }
                                    below + h <= constraints.maxHeight - margin -> below.roundToInt().also { fromBelow.floatValue = 0f }
                                    else -> ((constraints.maxHeight - h) / 2).also { fromBelow.floatValue = 0.5f }
                                }
                            }
                            placeable.place(
                                x.coerceIn(margin, (constraints.maxWidth - w - margin).coerceAtLeast(margin)),
                                y.coerceIn(margin, (constraints.maxHeight - h - margin).coerceAtLeast(margin))
                            )
                        }
                    }
                    .graphicsLayer {
                        plateFade(open.value, live.value)
                    }
                    .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            )
            }
            }
        }
    }
}

/** The menu's card: the game's cover and name over the lines, the first line the landing stop. */
@Composable
internal fun MenuPlate(
    rom: Rom?,
    title: String,
    subtitle: String?,
    entries: List<MenuEntry>,
    modifier: Modifier = Modifier,
    width: Dp = 300.dp,
    columns: Int = 1,
) {
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    SkyPlate(
        lift = Lift.floating,
        shape = CardShape,
        fill = when {
            eu.emufii.app.ui.frost() != null -> null
            oled && dark -> Oled.plate
            dark -> Night.panel
            else -> Color.White
        },
        modifier = modifier.width(width)
    ) {
        Column(Modifier.fadingScroll().padding(vertical = 10.dp)) {
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (rom != null) CoverArt(rom, Modifier.size(44.dp), shape = RoundedCornerShape(10.dp), initialsSize = 14.sp)
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) {
                        Text(subtitle, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val split = if (columns > 1) entries.indexOfLast { it.gapBefore }.takeIf { it > 0 } else null
            if (split == null) {
                Entries(entries, first = true)
            } else {
                Row {
                    Column(Modifier.weight(1f)) { Entries(entries.subList(0, split), first = true) }
                    Column(Modifier.weight(1f)) { Entries(entries.subList(split, entries.size), first = false, leadingGap = false) }
                }
            }
        }
    }
}

@Composable
private fun Entries(entries: List<MenuEntry>, first: Boolean, leadingGap: Boolean = true) {
    entries.forEachIndexed { i, entry ->
        if (entry.gapBefore && (i > 0 || leadingGap)) {
            Box(Modifier.padding(horizontal = 18.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)))
        }
        EntryRow(entry, preferred = first && i == 0)
    }
}

@Composable
private fun EntryRow(entry: MenuEntry, preferred: Boolean) {
    val ink = when (entry.tone) {
        EntryTone.Play -> accentUi()
        EntryTone.Social -> SkyTone.Coral.ink()
        EntryTone.Plain -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .heightIn(min = 44.dp)
            .skyTap(RoundedCornerShape(14.dp), preferred = preferred, onClick = entry.onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(18.dp)) { entry.glyph(this, ink) }
        Text(entry.label, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun DrawScope.drawPlayGlyph(color: Color) {
    val s = size.minDimension
    drawPath(Path().apply { moveTo(s * 0.26f, s * 0.14f); lineTo(s * 0.88f, s * 0.5f); lineTo(s * 0.26f, s * 0.86f); close() }, color)
}

internal fun DrawScope.drawHostGlyph(color: Color) {
    val s = size.minDimension
    val stroke = Stroke(width = s * 0.1f)
    drawCircle(color, radius = s * 0.15f, center = Offset(s / 2, s / 2), style = stroke)
    drawContext.canvas.save()
    drawContext.canvas.translate(s / 2, s / 2)
    drawContext.canvas.rotate(-20f)
    drawOval(color, topLeft = Offset(-s * 0.42f, -s * 0.17f), size = Size(s * 0.84f, s * 0.34f), style = stroke)
    drawContext.canvas.restore()
}

internal fun DrawScope.drawLockGlyph(color: Color) {
    val s = size.minDimension
    val stroke = Stroke(width = s * 0.1f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    drawRoundRect(color, Offset(s * 0.19f, s * 0.46f), Size(s * 0.62f, s * 0.42f), androidx.compose.ui.geometry.CornerRadius(s * 0.1f), style = stroke)
    drawPath(Path().apply {
        moveTo(s * 0.33f, s * 0.46f); lineTo(s * 0.33f, s * 0.31f)
        cubicTo(s * 0.33f, s * 0.08f, s * 0.67f, s * 0.08f, s * 0.67f, s * 0.31f); lineTo(s * 0.67f, s * 0.46f)
    }, color, style = stroke)
}

internal fun DrawScope.drawGlobeGlyph(color: Color) {
    val s = size.minDimension
    val stroke = Stroke(width = s * 0.09f)
    drawCircle(color, radius = s * 0.4f, center = Offset(s / 2, s / 2), style = stroke)
    drawOval(color, topLeft = Offset(s * 0.32f, s * 0.1f), size = Size(s * 0.36f, s * 0.8f), style = stroke)
    drawLine(color, Offset(s * 0.1f, s / 2), Offset(s * 0.9f, s / 2), strokeWidth = s * 0.09f)
}

internal fun DrawScope.drawSlidersGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.09f
    listOf(0.28f to 0.35f, 0.5f to 0.68f, 0.72f to 0.45f).forEach { (y, knob) ->
        drawLine(color, Offset(s * 0.1f, s * y), Offset(s * 0.9f, s * y), strokeWidth = w)
        drawCircle(color, radius = s * 0.09f, center = Offset(s * knob, s * y))
    }
}

internal fun DrawScope.drawLensGlyph(color: Color) {
    val s = size.minDimension
    drawCircle(color, radius = s * 0.28f, center = Offset(s * 0.42f, s * 0.42f), style = Stroke(width = s * 0.1f))
    drawLine(color, Offset(s * 0.63f, s * 0.63f), Offset(s * 0.88f, s * 0.88f), strokeWidth = s * 0.11f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
}

private const val PLATE_SHOWN = 0.3f
private const val ANCHORED_FROM = 0.5f
private const val CENTRED_FROM = 0.86f
private val SCRIM: Color get() = themeColor("library.game-menu.scrim", 0x8C08060E)

