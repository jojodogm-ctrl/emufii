package eu.emufii.app.ui.screens.onboarding

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.SkeletonSheen
import eu.emufii.app.ui.components.accented
import eu.emufii.app.ui.components.skeleton
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.nav.ringCover
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.CardCycle
import eu.emufii.app.ui.screens.library.CycleValue
import eu.emufii.app.ui.screens.library.MenuEntry
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.raisedInk
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.screens.settings.LineOwner
import eu.emufii.app.ui.screens.settings.LineToggle
import eu.emufii.app.ui.screens.settings.SettingGlyph
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.buttonGlow
import eu.emufii.app.ui.sky.ink
import eu.emufii.app.ui.tap
import eu.emufii.app.ui.theme.ArtworkShape
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.GoodDark
import eu.emufii.app.ui.theme.GoodLight
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.plate
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.hairline
import eu.emufii.app.ui.theme.ShadowTone
import eu.emufii.app.ui.theme.Soft
import eu.emufii.app.ui.theme.Teal
import eu.emufii.app.ui.theme.WarnDark
import eu.emufii.app.ui.theme.WarnType
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.ui.theme.onSocialUi
import eu.emufii.app.ui.theme.socialUi
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush

/** False on the page leaving and under the keyboard: its stops stay drawn as they are and leave the cursor's way. */
internal val LocalOnbLive = compositionLocalOf { true }
internal val LocalOnbStep = compositionLocalOf<State<Float>?> { null }

/** A glyph on the 24-unit grid of the settings' own. */
internal class Mark(val path: Path, val filled: Boolean = false) {
    companion object {
        fun of(glyph: SettingGlyph) = Mark(glyph.path, glyph.filled)
    }
}

internal enum class OnbGlyph(d: String) {
    Spark("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8zM18.5 15.5l.8 2.2 2.2.8-2.2.8-.8 2.2-.8-2.2-2.2-.8 2.2-.8z"),
    Users("M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7ZM2.5 20c0-3.3 2.9-6 6.5-6s6.5 2.7 6.5 6M16 4.2a3.5 3.5 0 0 1 0 6.6M18 14.3c2.1.8 3.5 2.9 3.5 5.7"),
    Mic("M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3ZM5 11a7 7 0 0 0 14 0M12 18v3"),
    Layers("M12 3l9 5-9 5-9-5zM3 13l9 5 9-5"),
    Home("M3 11l9-7 9 7M5 10v10h14V10M10 20v-6h4v6"),
    Inbox("M3 13l3-8h12l3 8v6H3zM3 13h5l1 2h6l1-2h5"),
    Palette("M12 3a9 9 0 1 0 0 18c1.1 0 1.5-.8 1.5-1.5 0-1.2-1-1.5-1-2.5s.7-1.5 1.7-1.5H17a4 4 0 0 0 4-4c0-4.7-4-8.5-9-8.5ZM7.5 11.5v.01M10 7.5v.01M15 7.5v.01"),
    Screens("M3 4h12v9H3zM9 13v3M6 16h6M17 8h4v12h-8v-4"),
    Trophy("M8 4h8v6a4 4 0 0 1-8 0zM8 6H4.5c0 3 1.5 4.5 3.5 4.5M16 6h3.5c0 3-1.5 4.5-3.5 4.5M12 14v4M8 21h8"),
    Wand("M4 20L15 9M14 4v2M18 8h2M17.5 4.5l-1.4 1.4M19.5 11.5l-1.4-1.4"),
    Tick("M5 12.5l4.5 4.5L19 7"),
    Cross("M6 6l12 12M18 6L6 18"),
    Clock("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18ZM12 7v5l3 2"),
    Box("M12 3l8 4.5v9L12 21l-8-4.5v-9zM4 7.5l8 4.5 8-4.5M12 12v9");

    val mark: Mark by lazy { Mark(PathParser().parsePathString(d).toPath()) }
}

internal fun DrawScope.drawMark(mark: Mark, color: Color, stroke: Float = 2f) {
    val unit = size.minDimension / 24f
    scale(unit, unit, pivot = Offset.Zero) {
        if (mark.filled) drawPath(mark.path, color = color)
        else drawPath(mark.path, color = color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
internal fun MarkIcon(mark: Mark, color: Color, size: Dp, modifier: Modifier = Modifier, stroke: Float = 2f) {
    Canvas(modifier.size(size)) { drawMark(mark, color, stroke) }
}

@Composable
internal fun accentInk(): Color = accentUi()

@Composable
internal fun goodInk(): Color = if (LocalEmufiiDarkTheme.current) GoodDark else GoodLight

@Composable
internal fun warnInk(): Color = if (LocalEmufiiDarkTheme.current) WarnDark else WarnType

/** The step's mark in its tinted square: teal for the frontend, coral for what involves other players. */
@Composable
internal fun StepTile(mark: Mark, tone: SkyTone, size: Dp = 40.dp) {
    val ink = tone.ink()
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(ink.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center
    ) { MarkIcon(mark, ink, size * 0.5f) }
}

@Composable
internal fun Caps(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text.uppercase(),
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 0.9.sp,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
internal fun BodyText(text: String, modifier: Modifier = Modifier, size: TextUnit = 13.5.sp, color: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f), maxLines: Int = Int.MAX_VALUE) {
    Text(
        accented(text, accentInk()),
        fontSize = size,
        lineHeight = (size.value * 1.38f).sp,
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
internal fun SmallNote(text: String, modifier: Modifier = Modifier, warn: Boolean = false) {
    Text(
        accented(text, accentInk()),
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = if (warn) FontWeight.Bold else FontWeight.SemiBold,
        color = if (warn) warnInk() else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

/** A why / if-refused pair, the glyph in a 22 dp square in front. */
@Composable
internal fun Fact(mark: Mark, title: String, text: String, ink: Color, fill: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 1.dp).size(22.dp).clip(RoundedCornerShape(7.dp)).background(fill), contentAlignment = Alignment.Center) {
            MarkIcon(mark, ink, 13.dp, stroke = 2.6f)
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Caps(title)
            BodyText(text)
        }
    }
}

@Composable
internal fun StepList(vararg steps: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        steps.forEachIndexed { i, text ->
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.padding(top = 1.dp).size(19.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)),
                    contentAlignment = Alignment.Center
                ) {
                    DiscDigit(i + 1, 10.5.sp, MaterialTheme.colorScheme.onSurfaceVariant)
                }
                BodyText(text, size = 13.sp)
            }
        }
    }
}

internal enum class Tone { GOOD, WARN, BAD, PLAIN, BUSY }

/** A state word in its pill; the colour and the word change together, never the pill's place. */
@Composable
internal fun StatePill(tone: Tone, label: String, modifier: Modifier = Modifier) {
    val ink = when (tone) {
        Tone.GOOD -> goodInk()
        Tone.WARN -> warnInk()
        Tone.BAD -> if (LocalEmufiiDarkTheme.current) Coral.darkBright else Coral.deep
        Tone.BUSY -> accentInk()
        Tone.PLAIN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val shown by animateColorAsState(ink, Motion.tint(), label = "onb-pill")
    Row(
        modifier
            .clip(PillShape)
            .background(shown.copy(alpha = 0.13f))
            .animateContentSize(Motion.morph())
            .padding(start = 8.dp, end = 11.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(shown))
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = shown, maxLines = 1)
    }
}

internal enum class ButtonKind { PRIMARY, SOCIAL, GHOST }

/**
 * The onboarding's button, a flat plate with an 18 dp corner lifted by the plate's two shadows: teal for the game and
 * the system, coral for what involves other players, the page's own plate for the rest. [sizedFor] lists every label
 * the button can take: it is as wide as the widest from the start, so a label changing under the cursor never
 * resizes the ring around it.
 */
@Composable
internal fun OnbButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.PRIMARY,
    enabled: Boolean = true,
    preferred: Boolean = false,
    large: Boolean = false,
    sizedFor: List<String> = emptyList(),
    icon: (@Composable (Color) -> Unit)? = null,
) {
    val live = LocalOnbLive.current
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val (fill, ink) = when (kind) {
        ButtonKind.PRIMARY -> accentUi() to onAccentUi()
        ButtonKind.SOCIAL -> socialUi() to onSocialUi()
        ButtonKind.GHOST -> null to MaterialTheme.colorScheme.onSurface
    }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dim by animateFloatAsState(if (enabled) 1f else 0.45f, Motion.tint(), label = "onb-dim")
    val size = if (large) 16.sp else 14.5.sp
    Row(
        modifier
            .heightIn(min = if (large) 52.dp else 44.dp)
            // The ring is set on the plate as laid out: the press shrinks the plate under it, never its stop.
            .controlRing(ActionShape, width = ONB_RING, ringMax = ONB_RING, enabled = live && enabled, preferred = preferred)
            .plate(ActionShape, dark, oled, lift = if (enabled) Lift.card else Lift.chip, pressed = pressed, fill = fill, tint = fill)
            .tap(interactionSource = source, indication = null, enabled = live && enabled, role = Role.Button, onClick = onClick)
            .graphicsLayer { alpha = dim }
            .padding(horizontal = if (large) 26.dp else 20.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.invoke(ink)
        Box(contentAlignment = Alignment.Center) {
            sizedFor.forEach { other ->
                Text(other, fontSize = size, fontWeight = FontWeight.ExtraBold, color = Color.Transparent, maxLines = 1)
            }
            Text(label, fontSize = size, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
        }
    }
}

/** DESIGN.md's `rounded.action`: every button of the onboarding, and the segments of a choice. */
internal val ActionShape = RoundedCornerShape(18.dp)

/**
 * One line of a step, in the settings' family: the glyph in a disc, the label, then a value, a switch or a value
 * Left and Right turn. [loading] holds the value's place with a skeleton bar, so nothing moves when it arrives.
 */
@Composable
internal fun OnbLine(
    label: String,
    mark: Mark,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    sub: String? = null,
    value: String? = null,
    valueInk: Color? = null,
    toggle: Boolean? = null,
    cycle: CardCycle? = null,
    loading: Boolean = false,
    sheen: SkeletonSheen? = null,
    progress: Float? = null,
    preferred: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val live = LocalOnbLive.current
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val owner = remember { LineOwner() }
    val run by rememberUpdatedState(onClick ?: { cycle?.turn?.invoke(1) })
    owner.turn = cycle?.turn
    owner.onActivate = {
        if (toggle != null) Sfx.toggle() else if (cycle == null) Sfx.click()
        run?.invoke()
    }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val sink by animateFloatAsState(if (pressed) 1f else 0f, Motion.tween(150, easing = eu.emufii.app.ui.Ease.Glide), label = "onb-line-press")
    val clickable = onClick != null || cycle != null
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .navTarget(owner = owner, preferred = preferred, enabled = live && clickable, shape = shape, ringWidth = ONB_RING, ringMax = ONB_RING)
            .graphicsLayer {
                val s = 1f - 0.03f * sink
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .clickable(interactionSource = source, indication = null, enabled = live && clickable, role = if (toggle != null) Role.Switch else Role.Button) {
                owner.onActivate()
            }
            .background(wellInk())
            .then(if (progress != null) Modifier.progressFoot(progress, ink.copy(alpha = 0.10f), accentInk()) else Modifier)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(ink.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
            MarkIcon(mark, if (clickable && toggle == null && cycle == null) accentInk() else ink.copy(alpha = 0.8f), 16.dp, stroke = 2.1f)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(label, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(
                accented(sub, accentInk()),
                modifier = if (progress != null) Modifier.offset(y = (-3).dp) else Modifier,
                fontSize = 11.5.sp, lineHeight = 14.5.sp, fontWeight = FontWeight.SemiBold,
                color = secondary, maxLines = 3, overflow = TextOverflow.Ellipsis
            )
        }
        when {
            loading && sheen != null -> Box(Modifier.width(92.dp).height(16.dp).skeleton(sheen, PillShape))
            cycle != null -> CycleValue(
                MenuEntry(label = label, glyph = { drawMark(mark, it) }, onClick = { run?.invoke() }, value = cycle.value, step = cycle.step, steps = cycle.steps, values = cycle.values),
                cycle.turn
            )
            toggle != null -> LineToggle(toggle)
            value != null -> Text(
                value,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = valueInk ?: secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 170.dp)
            )
        }
        trailing?.invoke()
    }
}

/** The progress dots: past ones in teal at 55 %, the current one stretched. */
@Composable
internal fun Dots(current: Int, total: Int, modifier: Modifier = Modifier) {
    if (total <= 0) return
    val off = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.13f)
    val on = accentInk()
    val position = LocalOnbStep.current
    val units = total * 10 + 6
    Canvas(modifier.size(units.dp, 6.dp)) {
        val diameter = minOf(6f * size.width / units, size.height)
        stepDots(total, position?.value ?: current.toFloat(), size.width) { left, width, past, active ->
            val base = if (past) on.copy(alpha = 0.55f) else off
            drawRoundRect(androidx.compose.ui.graphics.lerp(base, on, active), Offset(left, center.y - diameter / 2f),
                Size(width, diameter), CornerRadius(diameter / 2f))
        }
    }
}

internal inline fun stepDots(total: Int, position: Float, available: Float, draw: (Float, Float, Boolean, Float) -> Unit) {
    if (total <= 0) return
    val step = position.coerceIn(0f, total - 1f)
    val unit = available / (total * 10 + 6)
    var left = 0f
    repeat(total) { i ->
        val active = (1f - kotlin.math.abs(step - i)).coerceAtLeast(0f)
        val width = (6f + 10f * active) * unit
        draw(left, width, i < step, active)
        left += width + 4f * unit
    }
}

/** One of several, once chosen. */
@Composable
internal fun Modifier.chosenPlate(shape: Shape, lift: Dp, pressed: Boolean = false): Modifier {
    val dark = LocalEmufiiDarkTheme.current
    if (frost() == null) return plate(shape, dark, LocalEmufiiOledTheme.current, lift = lift, pressed = pressed)
    return clip(shape).background(raisedInk()).border(1.dp, hairline(), shape)
}

/** The chapters as one strip, the current one on a plate that slides along it. */
@Composable
internal fun ChapterStrip(chapters: List<Pair<OnbChapter, String>>, current: OnbChapter, count: String, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val moving = rememberAnimationsEnabled()
    val lefts = remember { mutableMapOf<OnbChapter, Pair<Int, Int>>() }
    var revision by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val at = chapters.indexOfFirst { it.first == current }
    val slot = remember(revision, current) { lefts[current] }
    // The first place is taken at once: sliding in from the strip's start read as the chapter changing.
    var placed by remember { androidx.compose.runtime.mutableStateOf(false) }
    val glide = if (moving && placed) tween<Dp>(260, easing = eu.emufii.app.ui.Ease.Rail) else androidx.compose.animation.core.snap()
    val x by animateDpAsState(with(density) { (slot?.first ?: 0).toDp() }, glide, label = "onb-chap-x")
    val w by animateDpAsState(with(density) { (slot?.second ?: 0).toDp() }, glide, label = "onb-chap-w")
    if (slot != null && !placed) androidx.compose.runtime.SideEffect { placed = true }
    val dark = LocalEmufiiDarkTheme.current
    val frost = frost()
    val plate = when {
        LocalEmufiiOledTheme.current -> eu.emufii.app.ui.theme.PlateOled
        frost != null -> raisedInk()
        dark -> Night.panel
        else -> Color.White
    }
    Box(
        modifier
            .fitWidth()
            .height(36.dp)
            .then(
                if (frost != null) Modifier.frostFace(frost, PillShape)
                else Modifier.clip(PillShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.10f else 0.08f))
            )
            .padding(3.dp)
    ) {
        if (slot != null) {
            Box(
                Modifier
                    .width(with(density) { slot.second.toDp() })
                    .fillMaxHeight()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        translationX = x.toPx()
                        scaleX = w.toPx() / size.width.coerceAtLeast(1f)
                    }
                    .then(
                        if (plate.alpha < 1f) Modifier
                        else Modifier.shadow(3.dp, PillShape, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
                    )
                    .clip(PillShape)
                    .background(plate)
            )
        }
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            chapters.forEachIndexed { i, (chapter, name) ->
                val past = i < at
                val now = i == at
                Row(
                    Modifier
                        .fillMaxHeight()
                        .onGloballyPositioned {
                            val v = it.positionInParent().x.toInt() to it.size.width
                            if (lefts[chapter] != v) {
                                lefts[chapter] = v
                                revision++
                            }
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (past) MarkIcon(OnbGlyph.Tick.mark, goodInk(), 12.dp, stroke = 3f)
                    Text(
                        name,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (now || past) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    if (now) Text(count, fontSize = 12.5.sp, fontWeight = FontWeight.Black, color = accentInk(), maxLines = 1)
                }
            }
        }
    }
}

private fun androidx.compose.ui.layout.LayoutCoordinates.positionInParent(): Offset =
    parentLayoutCoordinates?.localPositionOf(this, Offset.Zero) ?: Offset.Zero

/** Wider than its room, the strip is drawn smaller rather than cut: upright, Finish ran off the screen. */
private fun Modifier.fitWidth(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
    if (!constraints.hasBoundedWidth || placeable.width <= constraints.maxWidth) {
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    } else {
        val fit = constraints.maxWidth.toFloat() / placeable.width
        layout(constraints.maxWidth, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                scaleX = fit
                scaleY = fit
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            }
        }
    }
}

/** `.ob-card`: kept for the account screen of installs that predate this onboarding. */
@Composable
internal fun Modifier.obCard(): Modifier {
    val dark = LocalEmufiiDarkTheme.current
    val fill = if (dark) Night.panel else Color.White
    val shape = RoundedCornerShape(32.dp)
    val frost = frost()
    return this
        .shadow(30.dp, shape, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
        .then(if (frost == null) Modifier.clip(shape).background(fill) else Modifier.frostFace(frost, shape))
        .drawBehind {
            drawRect(Brush.radialGradient(listOf(Coral.bright.copy(alpha = 0.16f), Color.Transparent), Offset(0f, 0f), size.width * 0.66f))
            drawRect(Brush.radialGradient(listOf(themeColor("onboarding.corner-glow", 0xFF6B72E0).copy(alpha = 0.18f), Color.Transparent), Offset(size.width, 0f), size.width * 0.55f))
        }
        .border(1.dp, Color.White.copy(alpha = if (dark) 0.05f else 0.6f), shape)
}

@Composable
internal fun StepMark(size: Dp = 64.dp, glyph: @Composable (Color) -> Unit) {
    val teal = if (LocalEmufiiDarkTheme.current) Teal.bright else Teal.deep
    Box(
        modifier = Modifier.size(size).clip(ArtworkShape).background(teal.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) { glyph(teal) }
}

@Composable
internal fun LogoMark(size: Dp = 96.dp) {
    Image(painter = painterResource(R.drawable.emufii_logo_v3), contentDescription = null, modifier = Modifier.size(size))
}

@Composable
internal fun laterText(where: Int): String = stringResource(R.string.onb_later_where, stringResource(where))

/** One thickness for every stop of the onboarding: the shared rule grew it with the element, to 24 dp on a plate. */
internal val ONB_RING = 4.dp

/** A download's progress drawn along the line's foot: shown or not, the line keeps its height, and its ring too. */
@Composable
private fun Modifier.progressFoot(progress: Float, track: Color, fill: Color): Modifier {
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), Motion.tint(), label = "onb-line-progress")
    return drawBehind {
        val h = 3.dp.toPx()
        val inset = 14.dp.toPx()
        val y = size.height - h - 4.dp.toPx()
        val w = size.width - 2 * inset
        drawRoundRect(track, Offset(inset, y), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
        drawRoundRect(fill, Offset(inset, y), androidx.compose.ui.geometry.Size(w * shown, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
    }
}

/**
 * A step's number in its disc. Figtree's line box carries the font's ascent and descent unevenly: centred as plain
 * text, the digit sat a pixel or two low in the circle.
 */
@Composable
internal fun DiscDigit(n: Int, size: TextUnit, color: Color) {
    Text(
        "$n",
        color = color,
        style = androidx.compose.ui.text.TextStyle(
            fontSize = size,
            lineHeight = size,
            fontWeight = FontWeight.Black,
            platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
            ),
        ),
    )
}

/** A word stamped across a line's corner, tilted a little, on the line's own teal: what the page advises. */
@Composable
internal fun RecommendedStamp(modifier: Modifier = Modifier) {
    val dark = LocalEmufiiDarkTheme.current
    val shape = RoundedCornerShape(7.dp)
    Text(
        stringResource(R.string.onb_recommended),
        fontSize = 10.5.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 0.3.sp,
        color = onAccentUi(),
        maxLines = 1,
        modifier = modifier
            // Laid out unturned, so the cover's outline is the stamp's own; the ring passes under it.
            .ringCover(7.dp, STAMP_TILT)
            .graphicsLayer { rotationZ = STAMP_TILT }
            .shadow(if (dark) 0.dp else 3.dp, shape, ambientColor = ShadowTone.ambient, spotColor = ShadowTone.spot)
            .clip(shape)
            .background(accentUi())
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

private const val STAMP_TILT = 4f
