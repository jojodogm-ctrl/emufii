package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.rimBrush
import eu.emufii.app.ui.theme.ShadowTone
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.retroachievements.RaAchievement
import eu.emufii.app.retroachievements.RaProgress
import eu.emufii.app.ui.OnGlass
import eu.emufii.app.ui.components.SkeletonSheen
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.components.skeleton
import eu.emufii.app.ui.components.skeletonStage
import eu.emufii.app.ui.frost
import eu.emufii.app.ui.frostPane
import eu.emufii.app.ui.sky.LocalShellPadding

/**
 * Two screens: the panel holds the list, the top screen shows the game's standing and the achievement under the cursor
 * or the finger, on one plate of the app's own material over the art. Nothing here is only here: each fact is also on
 * the row's Details on one screen.
 */
@Composable
internal fun AchievementStage(shown: Boolean) {
    val phase = AchievementStageState.phase
    val ready = phase as? RaPhase.Ready
    val waiting = phase is RaPhase.Identifying || phase is RaPhase.Loading
    // The standing last shown, kept while the stage fades out; a new wait drops it for the placeholders.
    val last = remember { arrayOfNulls<RaPhase.Ready>(1) }
    if (ready != null) last[0] = ready
    if (waiting) last[0] = null
    AnimatedVisibility(
        visible = shown && (ready != null || waiting),
        enter = fadeIn(tween(STAGE_IN_MS)),
        exit = fadeOut(tween(STAGE_OUT_MS)),
        modifier = Modifier.fillMaxSize().zIndex(9f)
    ) {
        val sheen = rememberSkeletonSheen()
        // A plate in the theme's material, the art kept behind a light veil: dark type laid straight on a heavy veil
        // read as a grey page, not as the app.
        StageVeil(0.42f, Modifier.padding(horizontal = 40.dp, vertical = 28.dp), onVeil = false) {
            StagePlate(Modifier.widthIn(max = PLATE_MAX).fillMaxWidth()) {
                Crossfade(last[0] != null, animationSpec = tween(STAGE_SWAP_MS), label = "ra-stage-wait") { real ->
                    val progress = last[0]?.progress
                    if (real && progress != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Standing(progress)
                            val focused = AchievementStageState.focused?.takeIf { f -> progress.achievements.any { it.id == f.id } }
                                ?: progress.achievements.firstOrNull { !it.unlocked }
                                ?: progress.achievements.maxByOrNull { it.unlockedAt ?: 0L }
                            AnimatedContent(
                                targetState = focused,
                                transitionSpec = {
                                    (fadeIn(tween(200, delayMillis = 70)) + slideInVertically(tween(260)) { it / 14 }) togetherWith fadeOut(tween(110))
                                },
                                contentKey = { it?.id },
                                contentAlignment = Alignment.TopStart,
                                label = "ra-stage-focus",
                            ) { a -> if (a != null) Spotlight(progress, a) }
                        }
                    } else {
                        Column(Modifier.skeletonStage(sheen), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            StandingSkeleton(sheen)
                            SpotlightSkeleton(sheen)
                        }
                    }
                }
            }
        }
    }
}

/** The popups' plate: the theme's fill under the two drop shadows, a hairline where black meets black. */
@Composable
private fun StagePlate(modifier: Modifier, content: @Composable () -> Unit) {
    val frost = frost()
    val fill = plateInk().let { if (frost == null) it else it.copy(alpha = frost.face) }
    val rim = rimBrush(frost)
    Box(
        modifier
            .graphicsLayer {
                shape = PLATE_SHAPE
                clip = true
                shadowElevation = 24.dp.toPx()
                ambientShadowColor = ShadowTone.ambient
                spotShadowColor = ShadowTone.spot
            }
            .frostPane(frost)
            .background(fill)
            .then(if (rim != null) Modifier.border(1.dp, rim, PLATE_SHAPE) else Modifier)
            .padding(24.dp)
    ) { OnGlass(content) }
}

/** The game's line: icon, name, counts, award and ring, the bar under them. */
@Composable
private fun Standing(progress: RaProgress) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = progress.iconUrl
            if (icon != null) {
                AsyncImage(icon, null, contentScale = ContentScale.Crop, modifier = Modifier.size(ICON).clip(RoundedCornerShape(14.dp)))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(progress.title, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.ra_count_of, progress.unlocked, progress.total) + " · " + stringResource(R.string.ra_points_of, progress.earnedPoints, progress.points),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            progress.award?.let { AwardChip(it) }
            ProgressRing(progress, RING, 6.dp, 14.sp)
        }
        ProgressBar(progress, 6.dp)
    }
}

/** The achievement under the cursor, badge first, its facts on one line under its description. */
@Composable
private fun Spotlight(progress: RaProgress, a: RaAchievement) {
    Row(Modifier.fillMaxWidth().heightIn(min = BADGE), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Top) {
        Badge(a, BADGE)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PointsPill(a.points, a.unlocked, large = true)
            Text(a.title, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(a.description, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f), maxLines = 4, overflow = TextOverflow.Ellipsis)
            val facts = factsOf(progress, a)
            if (facts.isNotEmpty()) Text(
                facts.joinToString("  ·  "),
                fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** [Standing] and [Spotlight] in placeholders, block for block: the game's name is known, nothing else yet. */
@Composable
private fun StandingSkeleton(sheen: SkeletonSheen) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(ICON).skeleton(sheen, RoundedCornerShape(14.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    AchievementStageState.rom?.displayName.orEmpty(),
                    fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(" ", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.Transparent, maxLines = 1, modifier = Modifier.width(220.dp).skeleton(sheen, bar = 10.dp))
            }
            Box(Modifier.size(RING).skeleton(sheen, ring = 6.dp))
        }
        Box(Modifier.fillMaxWidth().height(6.dp).skeleton(sheen))
    }
}

@Composable
private fun SpotlightSkeleton(sheen: SkeletonSheen) {
    Row(Modifier.fillMaxWidth().heightIn(min = BADGE), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(BADGE).skeleton(sheen, RoundedCornerShape(BADGE * 0.18f)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.ra_points, 10), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Color.Transparent, maxLines = 1,
                modifier = Modifier.skeleton(sheen).padding(horizontal = 12.dp, vertical = 4.dp)
            )
            Text(" ", fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Black, color = Color.Transparent, maxLines = 1, modifier = Modifier.fillMaxWidth(0.7f).skeleton(sheen, bar = 18.dp))
            DESCRIPTION_SHARES.forEach {
                Text(" ", fontSize = 16.sp, lineHeight = 21.sp, color = Color.Transparent, maxLines = 1, modifier = Modifier.fillMaxWidth(it).skeleton(sheen, bar = 12.dp))
            }
        }
    }
}

private const val STAGE_IN_MS = 180
private const val STAGE_OUT_MS = 120
private const val STAGE_SWAP_MS = 240
private val DESCRIPTION_SHARES = listOf(0.94f, 0.62f)
private val PLATE_MAX = 720.dp
private val PLATE_SHAPE = RoundedCornerShape(24.dp)
private val ICON = 52.dp
private val RING = 56.dp
private val BADGE = 120.dp
