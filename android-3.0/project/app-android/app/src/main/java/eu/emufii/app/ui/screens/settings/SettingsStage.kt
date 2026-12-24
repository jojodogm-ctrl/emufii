package eu.emufii.app.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.beat
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.library.HeroBackdrop
import eu.emufii.app.ui.screens.library.HeroLogo
import eu.emufii.app.ui.screens.library.NameLine
import eu.emufii.app.ui.screens.library.PopupTokens
import eu.emufii.app.ui.screens.library.WindowBleed
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.screens.library.wellInk
import eu.emufii.app.ui.sky.LocalSky
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.themeSurface

/** The section a face belongs to, named over its explanation. */
@Composable
internal fun sectionTitle(face: SettingsFace): String {
    if (face == SettingsFace.Credits || face.parent == SettingsFace.Credits) {
        return stringResource(R.string.settings_credits)
    }
    var at = face
    while (at.parent != null && at.parent != SettingsFace.Home) at = at.parent
    return stringResource(
        when (at) {
            SettingsFace.Profile -> R.string.settings_page_profile
            SettingsFace.Online -> R.string.emufii_online
            SettingsFace.Library -> R.string.settings_page_library
            SettingsFace.Consoles -> R.string.settings_page_consoles
            SettingsFace.Appearance -> R.string.settings_page_appearance
            SettingsFace.Artwork -> R.string.settings_page_artwork
            SettingsFace.System -> R.string.settings_page_system
            SettingsFace.About -> R.string.settings_page_about
            else -> R.string.settings_title
        }
    )
}

/**
 * What the cursor is on, explained in full: its glyph, the value, every sentence, the steps of a setup and the choices
 * of a list. A new line crosses over the old one; a value changing on the same line changes in place.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Explain(kicker: String, info: RowInfo?, large: Boolean, modifier: Modifier = Modifier, top: (@Composable () -> Unit)? = null) {
    val shown = info ?: return
    val scale = if (large) 1.3f else 1f
    val ink = MaterialTheme.colorScheme.onSurface
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val enter = beat<Float>(EXPLAIN_IN_MS, Ease.Settle, EXPLAIN_OVERLAP_MS)
    val exit = beat<Float>(EXPLAIN_OUT_MS, Ease.Dissolve)
    // [top] stands above the lines that cross over: inside them it was built again on every line, a flash each time.
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp * scale)) {
    top?.invoke()
    AnimatedContent(
        targetState = kicker to shown,
        contentKey = { (section, row) -> section to row.title },
        transitionSpec = { (fadeIn(enter) togetherWith fadeOut(exit)).using(null) },
        contentAlignment = Alignment.TopStart,
        label = "settings-explain",
    ) { (section, row) ->
        val danger = row.tone == RowTone.DANGER
        val fit = remember { mutableFloatStateOf(1f) }
        val room = remember { intArrayOf(0) }
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * fit.floatValue)) {
            Column(
                Modifier.fitHeight(fit, room),
                verticalArrangement = Arrangement.spacedBy(6.dp * scale)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp * scale)) {
                    row.glyph?.let { glyph ->
                        val tint = if (danger) toneInk(RowTone.DANGER, ink) else accentUi()
                        Box(Modifier.size(40.dp * scale).clip(CircleShape).background(ink.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.size(20.dp * scale)) { drawSettingGlyph(glyph, tint) }
                        }
                    }
                    Column {
                        Text(section.uppercase(), fontSize = 11.sp * scale, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp, color = quiet.copy(alpha = 0.8f), maxLines = 1)
                        Text(
                            row.title,
                            fontSize = 20.sp * scale,
                            lineHeight = 24.sp * scale,
                            fontWeight = FontWeight.Black,
                            color = if (danger) toneInk(RowTone.DANGER, ink) else ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                row.value?.let { value ->
                    AnimatedContent(
                        targetState = value,
                        // One word after the other: crossed over in the same place, two values read as one jumble.
                        transitionSpec = { fadeIn(tween(EXPLAIN_IN_MS, delayMillis = EXPLAIN_OUT_MS)) togetherWith fadeOut(tween(EXPLAIN_OUT_MS)) using SizeTransform(clip = false) { _, _ -> snap() } },
                        label = "settings-explain-value"
                    ) { v ->
                        Text(v, fontSize = 15.sp * scale, fontWeight = FontWeight.ExtraBold, color = toneInk(row.tone, accentUi()), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                row.body?.let {
                    Text(marked(it, accentUi(), quiet), fontSize = 13.5.sp * scale, lineHeight = 19.sp * scale, color = ink.copy(alpha = 0.86f), modifier = Modifier.padding(top = 2.dp))
                }
                row.steps.forEachIndexed { i, step -> StepLine(i + 1, step, scale) }
                if (row.options.isNotEmpty()) {
                    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.options.forEach { option ->
                            val current = option == row.value
                            Text(
                                option,
                                fontSize = 12.sp * scale,
                                fontWeight = FontWeight.Bold,
                                color = if (current) accentUi() else quiet,
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(if (current) accentUi().copy(alpha = 0.15f) else ink.copy(alpha = 0.06f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                row.preview?.let { Box(Modifier.padding(top = 6.dp).widthIn(max = PREVIEW_MAX)) { it() } }
            }
        }
    }
    }
}

/**
 * An explanation's marks: `[[a name]]` stands out in the accent, `((a licence, an address))` steps back. Text without
 * them comes out as it is.
 */
internal fun marked(text: String, accent: Color, quiet: Color): androidx.compose.ui.text.AnnotatedString {
    if (!text.contains("[[") && !text.contains("((")) return androidx.compose.ui.text.AnnotatedString(text)
    val out = androidx.compose.ui.text.AnnotatedString.Builder()
    var at = 0
    while (at < text.length) {
        val name = text.indexOf("[[", at)
        val note = text.indexOf("((", at)
        val open = listOf(name, note).filter { it >= 0 }.minOrNull() ?: break
        val close = text.indexOf(if (open == name) "]]" else "))", open + 2)
        if (close < 0) break
        out.append(text, at, open)
        val style = if (open == name) androidx.compose.ui.text.SpanStyle(color = accent, fontWeight = FontWeight.ExtraBold)
        else androidx.compose.ui.text.SpanStyle(color = quiet, fontWeight = FontWeight.SemiBold)
        out.pushStyle(style)
        out.append(text, open + 2, close)
        out.pop()
        at = close + 2
    }
    out.append(text, at, text.length)
    return out.toAnnotatedString()
}

/**
 * The explanation is never scrolled: taller than its plate, its type shrinks until it fits. Only ever down, so a
 * line read once settles in a frame and never swings between two sizes.
 */
internal fun Modifier.fitHeight(fit: MutableFloatState, room: IntArray): Modifier = layout { measurable, constraints ->
    // A window grown taller (a fold opened) gives the type its size back before fitting it again.
    if (constraints.hasBoundedHeight && constraints.maxHeight > room[0]) {
        if (room[0] > 0) fit.floatValue = 1f
        room[0] = constraints.maxHeight
    }
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    if (constraints.hasBoundedHeight && placeable.height > constraints.maxHeight && fit.floatValue > FIT_MIN) {
        fit.floatValue = (fit.floatValue * constraints.maxHeight / placeable.height * FIT_STEP).coerceAtLeast(FIT_MIN)
    }
    layout(placeable.width, placeable.height.coerceAtMost(constraints.maxHeight)) { placeable.place(0, 0) }
}

@Composable
private fun StepLine(number: Int, step: RowStep, scale: Float) {
    val tint = if (step.done) accentUi() else WARN_INK
    Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(20.dp * scale).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Text(if (step.done) "✓" else number.toString(), fontSize = 11.sp * scale, fontWeight = FontWeight.Black, color = tint)
        }
        Text(step.text, fontSize = 13.sp * scale, lineHeight = 17.sp * scale, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** A plate of the family for what is read rather than pressed: no stop on it. */
@Composable
internal fun ReadingPlate(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape: Shape = RoundedCornerShape(PopupTokens.plateCorner)
    val frost = frost()
    Box(
        modifier
            .shadow(16.dp, shape, clip = false, ambientColor = eu.emufii.app.ui.theme.ShadowTone.ambient, spotColor = eu.emufii.app.ui.theme.ShadowTone.spot)
            .then(if (frost == null) Modifier.background(plateInk(), shape) else Modifier.frostFace(frost, shape, plateInk()))
            .themeSurface(eu.emufii.app.ui.theme.SurfaceNames.CARD, shape)
            .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.035f), 0.3f to Color.Transparent), shape)
            .clip(shape)
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) { OnGlass(content) }
}

/**
 * The library's hero for [rom], as the home screen draws it with the atmosphere set now: shade, vignette, logo size
 * and its arrival. Comes and goes as a fade; the sky under it is only switched off once the art covers it.
 */
@Composable
internal fun HeroPreview(
    visible: Boolean,
    rom: Rom?,
    fullBleed: Boolean,
    logoWidth: Dp,
    logoHeight: Dp,
    modifier: Modifier = Modifier,
    logoAlignment: Alignment = Alignment.Center,
    logoPadding: Dp = 0.dp,
    /** The page's own backdrop already hides the sky: it stays hidden once the hero has gone. */
    skyCovered: Boolean = false,
) {
    val sky = LocalSky.current
    val moving = rememberAnimationsEnabled()
    val shown = remember { Animatable(if (visible) 1f else 0f) }
    var drawn by remember(rom) { mutableStateOf(false) }
    LaunchedEffect(visible, drawn) {
        if (visible) {
            if (moving) shown.animateTo(1f, tween(HERO_IN_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))) else shown.snapTo(1f)
            if (fullBleed && drawn) sky?.covered = true
        } else {
            sky?.covered = skyCovered
            if (moving) shown.animateTo(0f, tween(HERO_OUT_MS, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f))) else shown.snapTo(0f)
        }
    }
    DisposableEffect(Unit) { onDispose { sky?.covered = false } }
    val gone = remember { androidx.compose.runtime.derivedStateOf { !visible && shown.value == 0f } }
    if (gone.value) return
    // Faded per draw: through a layer, the whole screen went offscreen and back on every frame of the fade.
    BoxWithConstraints(modifier.graphicsLayer { alpha = shown.value; compositingStrategy = CompositingStrategy.ModulateAlpha }) {
        // The preview never hides the sky itself: it fades over it, and the sky is switched off above once it is opaque.
        CompositionLocalProvider(LocalSky provides null) {
            if (fullBleed) WindowBleed { HeroBackdrop(rom, Modifier.fillMaxSize(), floorFrom = 1.08f, onShown = { drawn = true }) }
            else HeroBackdrop(rom, Modifier.fillMaxSize(), floorFrom = 1.08f, onShown = { drawn = true })
        }
        HeroLogo(
            rom,
            maxWidth = logoWidth,
            maxHeight = logoHeight,
            fontSize = (logoHeight.value * 0.3f).coerceIn(22f, 72f).sp,
            modifier = Modifier.align(logoAlignment).padding(logoPadding)
        )
    }
}

/** The hero framed small, inside the explanation, for a single screen. */
@Composable
internal fun MiniStage(rom: Rom?) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().aspectRatio(if (eu.emufii.app.ui.sky.LocalSkyLayout.current.isCompact) MINI_RATIO_UPRIGHT else MINI_RATIO).clip(RoundedCornerShape(PopupTokens.itemCorner)).background(wellInk())
    ) {
        HeroPreview(true, rom, fullBleed = false, logoWidth = maxWidth * 0.55f, logoHeight = maxHeight * 0.42f, modifier = Modifier.fillMaxSize())
    }
}

/** Two screens: what is being typed on the panel's keyboard, large on the top screen. */
@Composable
internal fun TypingStage(title: String, text: String, hint: String?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title.uppercase(), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NameLine(text, if (text.length > 18) 30.sp else 40.sp)
        if (hint != null) Text(hint, fontSize = 15.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Two screens, a section with nothing to show: its glyph drawn large and faint at the right, crossing with the line. */
@Composable
internal fun StageMark(glyph: SettingGlyph?, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
    AnimatedContent(
        targetState = glyph,
        transitionSpec = { fadeIn(tween(HERO_IN_MS)) togetherWith fadeOut(tween(HERO_OUT_MS)) using SizeTransform(clip = false) { _, _ -> snap() } },
        label = "settings-mark",
        modifier = modifier
    ) { shown ->
        Canvas(Modifier.fillMaxSize()) { if (shown != null) drawSettingGlyph(shown, ink, stroke = 1.1f) }
    }
}

private val PREVIEW_MAX = 520.dp
private const val FIT_MIN = 0.7f
private const val FIT_STEP = 0.97f
private const val MINI_RATIO = 2.2f
// Upright, a lower hero: under the plate, it shares a 320 dp reading plate with the whole explanation.
private const val MINI_RATIO_UPRIGHT = 2.8f
private const val EXPLAIN_IN_MS = 160
private const val EXPLAIN_OUT_MS = 90
internal const val EXPLAIN_VALUE_MS = EXPLAIN_OUT_MS + EXPLAIN_IN_MS
private const val EXPLAIN_OVERLAP_MS = 24
private const val HERO_IN_MS = 320
private const val HERO_OUT_MS = 200
