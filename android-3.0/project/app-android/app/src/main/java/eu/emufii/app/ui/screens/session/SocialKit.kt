package eu.emufii.app.ui.screens.session

import androidx.compose.runtime.getValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import eu.emufii.app.R
import eu.emufii.app.artwork.COVER_REQUEST_PX
import eu.emufii.app.artwork.rememberTileArt
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.components.ChevronLeft
import eu.emufii.app.ui.components.CrossIcon
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.LocalShellPadding
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyTone
import eu.emufii.app.ui.sky.buttonGlow
import eu.emufii.app.ui.sky.color
import eu.emufii.app.ui.sky.fadedOff
import eu.emufii.app.ui.sky.ink
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.Soft
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import eu.emufii.app.ui.theme.onSocialUi
import eu.emufii.app.ui.theme.socialUi

enum class BackMark { Chevron, Cross }

/** A full-screen social page on the sky: a round back key, an optional title, and room below for [content]. */
@Composable
internal fun SocialFrame(
    onBack: () -> Unit,
    title: String? = null,
    back: BackMark = BackMark.Chevron,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable BoxScope.(top: Dp) -> Unit,
) {
    val page = LocalShellPadding.current
    val direction = LocalLayoutDirection.current
    val layout = LocalSkyLayout.current
    Box(Modifier.fillMaxSize()) {
        content(page.calculateTopPadding() + HEADER)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = page.calculateStartPadding(direction) + layout.gutter,
                    end = page.calculateEndPadding(direction) + layout.gutter,
                    top = page.calculateTopPadding() + 10.dp
                )
                .heightIn(min = 48.dp)
        ) {
            RoundKey(onClick = onBack, name = stringResource(R.string.panel_hint_back)) { tint ->
                if (back == BackMark.Cross) CrossIcon(size = 16.dp, color = tint) else ChevronLeft(size = 20.dp, color = tint)
            }
            if (title != null) {
                Text(
                    title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else Box(Modifier.weight(1f))
            trailing?.invoke(this)
        }
    }
}

private val HEADER = 68.dp

@Composable
internal fun RoundKey(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    preferred: Boolean = false,
    size: Dp = 44.dp,
    fill: Color = Soft.button(),
    name: String? = null,
    icon: @Composable (Color) -> Unit,
) {
    Box(
        modifier = modifier
            .size(size)
            .then(if (name != null) Modifier.semantics { contentDescription = name } else Modifier)
            .skyTap(CircleShape, enabled = enabled, preferred = preferred, name = name, onClick = onClick)
            .background(fill)
            .fadedOff(enabled, 0.45f),
        contentAlignment = Alignment.Center
    ) { icon(MaterialTheme.colorScheme.onSurface) }
}

enum class Tone { Teal, Coral, SoftCoral, SoftTeal, Ghost, Quiet, Danger }

/** The desktop's pill buttons: 44 dp, 14 sp ExtraBold, a coloured glow under the filled ones. */
@Composable
internal fun Pill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Teal,
    enabled: Boolean = true,
    preferred: Boolean = false,
    big: Boolean = false,
    leading: (@Composable (Color) -> Unit)? = null,
) {
    val dark = LocalEmufiiDarkTheme.current
    val (fill, ink) = when (tone) {
        Tone.Teal -> accentUi() to onAccentUi()
        Tone.Coral -> socialUi() to onSocialUi()
        Tone.SoftCoral -> SkyTone.Coral.color().copy(alpha = 0.18f) to SkyTone.Coral.ink()
        Tone.SoftTeal -> SkyTone.Teal.color().copy(alpha = 0.16f) to SkyTone.Teal.ink()
        Tone.Ghost -> Soft.button() to MaterialTheme.colorScheme.onSurface
        Tone.Quiet -> Color.Transparent to MaterialTheme.colorScheme.onSurfaceVariant
        Tone.Danger -> danger().copy(alpha = 0.14f) to danger()
    }
    val glow = enabled && dark && (tone == Tone.Teal || tone == Tone.Coral)
    Row(
        modifier = modifier
            .heightIn(min = if (big) 52.dp else 44.dp)
            .then(if (glow) Modifier.buttonGlow(fill) else Modifier)
            .skyTap(PillShape, enabled = enabled, preferred = preferred, onClick = onClick)
            .background(fill)
            .fadedOff(enabled, 0.5f)
            .padding(horizontal = if (big) 26.dp else 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading?.invoke(ink)
        Text(
            label,
            fontSize = if (big) 16.sp else 14.sp,
            fontWeight = FontWeight.ExtraBold,
            color = ink,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** `.ss-kicker` / `.sky-card-kicker`: a lit dot and a spaced capital line. */
@Composable
internal fun Kicker(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    live: Boolean = true,
    size: TextUnit = 12.sp,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (live) LiveDot(color)
        Text(
            text.uppercase(),
            fontSize = size,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.14.em,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** `.ss-live`: a dot whose ring widens and fades every two seconds. */
@Composable
internal fun LiveDot(color: Color, size: Dp = 8.dp) {
    val moving = rememberAnimationsEnabled()
    val pulse = remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    // On the slow grid, not every display frame: an infinite transition kept the panel and the top screen redrawing
    // 60 times a second for an 8 dp dot.
    if (moving) LaunchedEffect(Unit) {
        var frame = eu.emufii.app.ui.halfRateFrame(0L)
        val start = frame
        while (true) {
            frame = eu.emufii.app.ui.halfRateFrame(frame)
            pulse.floatValue = (((frame - start) / 1e6f) % LIVE_PERIOD_MS) / LIVE_PERIOD_MS
        }
    }
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val p = pulse.floatValue
        drawCircle(color.copy(alpha = 0.6f * (1f - p)), radius = r + p * 5.dp.toPx(), style = Stroke(r * 0.9f))
        drawCircle(color, radius = r)
    }
}

/** A page's content on the rear panel, over the panel's own sky. */
@Composable
internal fun PanelFloor(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 22.dp),
        content = content
    )
}

/** `.ss-art`: the cover at its own proportions inside a square frame, so square, tall and wide boxes all fit. */
@Composable
internal fun FramedCover(rom: Rom?, title: String, frame: Dp, modifier: Modifier = Modifier, corner: Dp = 16.dp) {
    val shape = RoundedCornerShape(corner)
    Box(modifier.size(frame), contentAlignment = Alignment.Center) {
        val art = rom?.let { rememberTileArt(it).value }
        val model = art?.model
        if (model == null) {
            LetterArt(title, Modifier.size(frame * COVER_RATIO, frame), (frame.value * 0.22f).sp, shape)
            return@Box
        }
        val context = LocalContext.current
        val painter = rememberAsyncImagePainter(
            ImageRequest.Builder(context).data(model).size(COVER_REQUEST_PX).build(),
            filterQuality = if (art.isPixelArt) FilterQuality.None else FilterQuality.High
        )
        val state by painter.state.collectAsState()
        val loaded = state is AsyncImagePainter.State.Success
        val ratio = painter.intrinsicSize.takeIf { loaded && it.width > 0f && it.height > 0f }
            ?.let { it.width / it.height } ?: COVER_RATIO
        val (w, h) = if (ratio >= 1f) frame to frame / ratio else frame * ratio to frame
        if (loaded) {
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(w, h)
                    .shadow(24.dp, shape, ambientColor = eu.emufii.app.ui.theme.ShadowTone.ambient, spotColor = eu.emufii.app.ui.theme.ShadowTone.spot)
                    .clip(shape)
            )
        } else {
            LetterArt(title, Modifier.size(w, h), (frame.value * 0.22f).sp, shape)
        }
    }
}

/** Initials on a gradient drawn from the title: a game with no cover still looks like itself. */
@Composable
internal fun LetterArt(title: String, modifier: Modifier, size: TextUnit, shape: Shape? = null) {
    val (from, to) = remember(title) { titleHues(title) }
    Box(
        (if (shape != null) modifier.clip(shape) else modifier).background(Brush.linearGradient(listOf(from, to))),
        contentAlignment = Alignment.Center
    ) {
        Text(initials(title), color = Color.White.copy(alpha = 0.92f), fontWeight = FontWeight.Black, fontSize = size, maxLines = 1)
    }
}

internal fun initials(title: String): String =
    title.split(' ', '-', ':', '_', '.').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
        .ifEmpty { "?" }

internal fun titleHues(seed: String): Pair<Color, Color> {
    val hue = (seed.hashCode().toLong() and 0xFFFF).toFloat() % 360f
    return Color.hsl(hue, 0.45f, 0.48f) to Color.hsl((hue + 48f) % 360f, 0.5f, 0.34f)
}

private const val COVER_RATIO = 0.72f

/** `.sky-card.arrive > *`: each part rises 10 dp into place, 30 ms after the one above it. Key the caller on what changed. */
@Composable
internal fun Modifier.arrive(index: Int): Modifier {
    val moving = rememberAnimationsEnabled()
    val a = remember { Animatable(if (moving) 0f else 1f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(520, delayMillis = index * 30, easing = Ease.Rail)) }
    return this.graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 10.dp.toPx()
    }
}

/** A bare TextStyle given to a Text drops the theme's Figtree for the system font: styles built here start from this one. */
internal val FigtreeStyle: androidx.compose.ui.text.TextStyle get() = androidx.compose.ui.text.TextStyle(fontFamily = eu.emufii.app.ui.theme.Typography.bodyLarge.fontFamily)

/** Tabular figures for codes, ports and counts. */
internal val Tnum = FigtreeStyle.copy(fontFeatureSettings = "tnum")

private const val LIVE_PERIOD_MS = 2000f
