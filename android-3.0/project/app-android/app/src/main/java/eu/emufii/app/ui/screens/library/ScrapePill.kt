package eu.emufii.app.ui.screens.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.artwork.LibraryJingles
import eu.emufii.app.artwork.LibraryScrape
import eu.emufii.app.artwork.ScrapeProgress
import eu.emufii.app.artwork.ScrapeTarget
import eu.emufii.app.ui.screens.settings.scrapeSummary
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.TrailerSpinner
import eu.emufii.app.ui.components.CheckIcon
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.screens.session.Tnum
import eu.emufii.app.ui.sky.labelPlate
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Teal

/**
 * The library-wide artwork pass, while it runs and for a moment after. A plate of one size from start to end, so
 * nothing in it moves as the count goes: it comes down whole through the screen's top edge and leaves the same way.
 */
@Composable
internal fun ScrapePill(modifier: Modifier) {
    val scrape by LibraryScrape.progress.collectAsStateWithLifecycle()
    val automatic by LibraryJingles.progress.collectAsStateWithLifecycle()
    val progress = scrape?.takeUnless { it.finished } ?: automatic ?: scrape
    var last by remember { mutableStateOf<ScrapeProgress?>(null) }
    progress?.let { last = it }
    val out = remember { Animatable(1f) }
    val moving = rememberAnimationsEnabled()
    val shown = progress != null
    LaunchedEffect(shown) {
        if (shown) {
            if (moving) out.animateTo(0f, spring(ENTER_DAMPING, ENTER_STIFFNESS)) else out.snapTo(0f)
        } else {
            if (moving) out.animateTo(1f, tween(LEAVE_MS, easing = Ease.Leave)) else out.snapTo(1f)
            last = null
        }
    }
    val p = last ?: return
    val jingles = p.target == ScrapeTarget.JINGLES
    val reach = with(LocalDensity.current) { ABOVE.toPx() }
    val counting = !p.finished && !p.preparing && !p.waitingForLaunchBox && p.total > 0
    val count = if (counting || (p.finished && p.total > 0)) "${p.done} / ${p.total}" else null
    val disc = if (jingles) 28.dp else DISC
    val share by animateFloatAsState(
        when {
            p.finished -> 1f
            counting -> p.done.toFloat() / p.total
            else -> 0f
        },
        spring(1f, BAR_STIFFNESS),
        label = "scrape-share"
    )
    val bump = remember { Animatable(1f) }
    LaunchedEffect(p.finished) {
        if (p.finished && moving) bump.animateTo(1f, keyframes {
            durationMillis = BUMP_MS
            BUMP_SCALE at BUMP_PEAK_MS
        })
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = when {
        p.finished && p.incomplete -> MaterialTheme.colorScheme.error
        LocalEmufiiDarkTheme.current -> Teal.bright
        else -> Teal.deep
    }
    Box(
        modifier
            // Past the edge with its shadow: nothing of it shows before it starts down.
            .graphicsLayer { translationY = -out.value * (size.height + reach) }
            .width(if (jingles) 272.dp else WIDTH)
            .labelPlate(SHAPE, moved = { out.value })
            .clip(SHAPE)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = when {
                    p.finished -> ProgressBarRangeInfo(1f, 0f..1f)
                    counting -> ProgressBarRangeInfo(p.done.toFloat() / p.total, 0f..1f)
                    else -> ProgressBarRangeInfo.Indeterminate
                }
            }
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 16.dp, top = if (jingles) 6.dp else 10.dp, bottom = if (jingles) 9.dp else 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Box(
                Modifier.size(disc).graphicsLayer {
                    scaleX = bump.value
                    scaleY = bump.value
                },
                contentAlignment = Alignment.Center
            ) {
                when {
                    p.finished -> Box(Modifier.size(disc).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                        if (p.incomplete) Text("!", color = MaterialTheme.colorScheme.onError, fontWeight = FontWeight.Black)
                        else CheckIcon(size = 17.dp, color = if (LocalEmufiiDarkTheme.current) Teal.ink else Color.White)
                    }
                    jingles -> Box(Modifier.size(disc).background(accent.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(18.dp)) { drawNoteGlyph(ink) }
                    }
                    counting -> Canvas(Modifier.size(DISC)) {
                        val stroke = RING.toPx()
                        val inset = stroke / 2f
                        val arc = Size(size.width - stroke, size.height - stroke)
                        drawArc(ink.copy(alpha = 0.1f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                        drawArc(accent, -90f, 360f * share, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    else -> TrailerSpinner(color = accent, size = 22.dp, stroke = 2.5.dp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    stringResource(
                        when {
                            jingles && p.finished && p.incomplete -> R.string.jingle_preparation_incomplete
                            jingles && p.finished -> R.string.jingle_checked
                            jingles -> R.string.jingle_preparation
                            p.finished && p.incomplete -> R.string.artwork_incomplete
                            p.finished && p.total == 0 && p.withJingles == null -> R.string.scrape_nothing_missing
                            p.finished -> R.string.scrape_ready
                            else -> R.string.scrape_title
                        }
                    ),
                    fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val detail = when {
                    jingles && p.finished && p.jinglePackFailed -> stringResource(R.string.jingle_pack_failed)
                    jingles && p.finished && !p.incomplete && p.withJingles == 0 -> stringResource(R.string.jingle_none_new)
                    p.finished && !p.incomplete && p.total == 0 && p.withJingles == null -> stringResource(R.string.scrape_all_complete)
                    p.finished -> scrapeSummary(p)
                    jingles -> p.currentGame ?: stringResource(R.string.jingle_checking)
                    p.waitingForLaunchBox -> stringResource(R.string.scrape_index)
                    p.preparing -> stringResource(R.string.scrape_preparing)
                    else -> stringResource(R.string.scrape_fetching)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(detail, Modifier.weight(1f), fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold,
                        color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (jingles && count != null) Text(count, fontSize = 12.sp, lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold, color = ink, maxLines = 1, style = Tnum)
                }
            }
            if (!jingles) Box(Modifier.widthIn(min = COUNT), contentAlignment = Alignment.CenterEnd) {
                if (count != null) Text(
                    count,
                    fontSize = 14.sp, fontWeight = FontWeight.Black, color = ink, maxLines = 1, style = Tnum,
                )
            }
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(LINE).background(ink.copy(alpha = 0.08f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(accent))
        }
    }
}

private val SHAPE = RoundedCornerShape(18.dp)
private val WIDTH = 300.dp
private val DISC = 32.dp
private val RING = 3.5.dp
private val COUNT = 56.dp
private val LINE = 3.dp
/** The gap to the screen's top edge and the shadow's reach, cleared on the way in and out. */
private val ABOVE = 80.dp
private const val ENTER_DAMPING = 0.86f
private const val ENTER_STIFFNESS = 420f
private const val LEAVE_MS = 190
private const val BAR_STIFFNESS = 220f
private const val BUMP_MS = 280
private const val BUMP_PEAK_MS = 110
private const val BUMP_SCALE = 1.14f
