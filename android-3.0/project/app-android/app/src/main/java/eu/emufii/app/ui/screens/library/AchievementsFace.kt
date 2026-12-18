package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.theme.themeColor

import eu.emufii.app.ui.components.fadingScroll
import kotlin.math.abs
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import eu.emufii.app.ui.components.SkeletonSheen
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.components.skeleton
import eu.emufii.app.ui.components.skeletonStage
import eu.emufii.app.ui.nav.LocalNavHold
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.theme.TouchTarget
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.retroachievements.RaAchievement
import eu.emufii.app.retroachievements.RaAward
import eu.emufii.app.retroachievements.RaException
import eu.emufii.app.retroachievements.RaFailure
import eu.emufii.app.retroachievements.RaIdentity
import eu.emufii.app.retroachievements.RaLink
import eu.emufii.app.retroachievements.RaProgress
import eu.emufii.app.retroachievements.RaSystems
import eu.emufii.app.retroachievements.RaType
import eu.emufii.app.retroachievements.RetroAchievements
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavBumpers
import eu.emufii.app.ui.nav.windowRect
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.accentUi
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

internal enum class RaFilter { All, Unlocked, Locked }

/** Where one game's achievements stand on this card. */
internal sealed interface RaPhase {
    data object NoAccount : RaPhase
    data object Identifying : RaPhase
    data class Loading(val link: RaLink) : RaPhase
    data class Ready(val link: RaLink, val progress: RaProgress, val failure: RaFailure?) : RaPhase
    data class NotFound(val identity: RaIdentity) : RaPhase
    data class Failed(val failure: RaFailure) : RaPhase
}

/** What the top screen shows while the panel holds the list: the game, and the achievement under the cursor. */
@Stable
internal object AchievementStageState {
    var rom by mutableStateOf<Rom?>(null)
    var phase by mutableStateOf<RaPhase?>(null)
    var focused by mutableStateOf<RaAchievement?>(null)
}

/**
 * The card's Achievements tile, for consoles RetroAchievements follows only: null hides it, true lights it once the game
 * is beaten or mastered. A tile, not a line: on the Thor's 468 dp the card already stands at the screen's height.
 */
@Suppress("ComposableNaming")
@Composable
internal fun achievementsTile(rom: Rom): Boolean? {
    if (RaSystems.of(rom.console) == null) return null
    val context = LocalContext.current
    val ra = remember(context) { RetroAchievements.get(context) }
    val account by ra.account.collectAsStateWithLifecycle()
    val revision by ra.revision.collectAsStateWithLifecycle()
    val link = remember(rom.uri, revision, account) { ra.cachedLink(rom).takeIf { account.ready } }
    var lit by remember(rom.uri) { mutableStateOf(link?.let { ra.peekProgress(it.gameId) }?.award != null) }
    // Back from a game, the tile catches up while the card is open: one request, only for a game already linked.
    LaunchedEffect(link?.gameId, revision) {
        if (link == null) return@LaunchedEffect
        val cached = ra.cachedProgress(link.gameId)
        lit = cached?.award != null
        if (!ra.isFresh(cached)) runCatching { ra.progress(link.gameId) }
    }
    return lit
}

@Composable
internal fun ColumnScope.AchievementsFace(rom: Rom, enabled: Boolean, dual: Boolean) {
    val context = LocalContext.current
    val ra = remember(context) { RetroAchievements.get(context) }
    val account by ra.account.collectAsStateWithLifecycle()
    var phase by remember(rom.uri) { mutableStateOf(initialPhase(ra, rom, account.ready)) }
    var attempt by remember(rom.uri) { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) attempt++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(rom.uri, account, attempt) { phase = load(ra, rom, account.ready, phase) { phase = it } }

    var filter by remember(rom.uri) { mutableStateOf(RaFilter.All) }
    var focused by remember(rom.uri) { mutableStateOf<RaAchievement?>(null) }
    DisposableEffect(rom.uri) {
        AchievementStageState.rom = rom
        onDispose {
            if (AchievementStageState.rom?.uri == rom.uri) {
                AchievementStageState.rom = null
                AchievementStageState.phase = null
                AchievementStageState.focused = null
            }
        }
    }
    androidx.compose.runtime.SideEffect {
        AchievementStageState.phase = phase
        AchievementStageState.focused = focused
    }

    val ready = phase as? RaPhase.Ready
    val sheen = rememberSkeletonSheen()
    // The list is the face's give: the card is held within the screen, its other lines are laid out first and the
    // list takes what they leave. Guessed from the screen's height, a header with a note or two pushed the card
    // against the screen's edges, and the key hints under it were cut.
    val cardRoom = LocalCardRoom.current
    val screen = eu.emufii.app.ui.sky.LocalSkyLayout.current.height
    val room = (if (cardRoom != Dp.Unspecified) cardRoom else screen - LIST_RESERVE).coerceIn(LIST_MIN, LIST_MAX)
    val measured = Modifier.weight(1f, fill = false)
    // Handed to the top screen at once: kept for a SideEffect, a new row never recomposed this face and the top
    // screen stayed on the first achievement.
    val focus: (RaAchievement?) -> Unit = {
        focused = it
        AchievementStageState.focused = it
    }
    val waiting = phase is RaPhase.Identifying || phase is RaPhase.Loading
    // The list that follows a wait comes in from its placeholders; one shown from the cache comes in as it is.
    val waited = remember(rom.uri) { booleanArrayOf(false) }
    if (waiting) waited[0] = true
    RaHeader(rom, ready, waiting, sheen)
    when (val p = phase) {
        is RaPhase.Ready -> {
            if (p.progress.total > 0) ProgressStrip(p.progress)
            if (p.link.byTitle) QuietNote(stringResource(R.string.ra_by_title), warn = true)
            p.failure?.let { QuietNote(failureText(it, cachedAt = p.progress.fetchedAt), warn = false) }
            val all = p.progress.achievements
            if (all.isEmpty()) {
                QuietNote(stringResource(R.string.ra_state_no_set), warn = false)
            } else {
                val counts = mapOf(RaFilter.All to all.size, RaFilter.Unlocked to all.count { it.unlocked }, RaFilter.Locked to all.count { !it.unlocked })
                val turn: (Int) -> Unit = { step ->
                    Sfx.click()
                    filter = RaFilter.entries[(filter.ordinal + step + RaFilter.entries.size) % RaFilter.entries.size]
                }
                NavBumpers(enabled = enabled && !dual) { turn(it) }
                CardLine(
                    stringResource(R.string.ra_filter),
                    { drawFilterGlyph(it) },
                    { turn(1) },
                    enabled,
                    plain = true,
                    cycle = CardCycle(filterLabel(filter, counts.getValue(filter)), filter.ordinal, RaFilter.entries.size) { turn(it) },
                )
                AchievementList(p.progress, filter, enabled, dual, waited[0], sheen, room, measured, focus)
            }
        }
        RaPhase.NoAccount -> QuietState(stringResource(R.string.ra_state_no_account), stringResource(R.string.ra_unlock_note))
        RaPhase.Identifying -> WaitingRows(stringResource(R.string.ra_state_identifying), byTitle = false, sheen, room, measured)
        is RaPhase.Loading -> WaitingRows(stringResource(R.string.ra_state_loading), p.link.byTitle, sheen, room, measured)
        is RaPhase.NotFound -> when (val id = p.identity) {
            is RaIdentity.Unknown -> QuietState(
                stringResource(R.string.ra_state_unknown),
                id.hash?.let { stringResource(R.string.ra_state_unknown_hint, it) } ?: stringResource(R.string.ra_state_unknown_nohash),
            )
            else -> QuietState(stringResource(R.string.ra_state_unreadable), null)
        }
        is RaPhase.Failed -> {
            QuietState(failureText(p.failure, null), null)
            if (p.failure !is RaFailure.NoAccount && p.failure !is RaFailure.BadKey) {
                CardLine(stringResource(R.string.ra_retry), { drawRetryGlyph(it) }, { attempt++ }, enabled, preferred = true)
            }
        }
    }
    Spacer(Modifier.height(2.dp))
    if (ready != null && ready.progress.achievements.isNotEmpty()) {
        PopupFooter(
            "A" to stringResource(R.string.ra_hint_details),
            (if (dual) "◀ ▶" else "LB RB") to stringResource(R.string.ra_hint_filter),
            "B" to stringResource(R.string.panel_hint_back),
        )
    } else {
        PopupFooter("B" to stringResource(R.string.panel_hint_back))
    }
}

private fun initialPhase(ra: RetroAchievements, rom: Rom, ready: Boolean): RaPhase {
    if (!ready) return RaPhase.NoAccount
    val link = ra.cachedLink(rom) ?: return RaPhase.Identifying
    val cached = ra.peekProgress(link.gameId) ?: return RaPhase.Loading(link)
    return RaPhase.Ready(link, cached, null)
}

/** Shows what the cache holds first, then asks; a failure keeps what was shown and says so. */
private suspend fun load(ra: RetroAchievements, rom: Rom, ready: Boolean, shown: RaPhase, show: (RaPhase) -> Unit): RaPhase {
    if (!ready) return RaPhase.NoAccount
    val link = ra.cachedLink(rom) ?: try {
        when (val identity = ra.identify(rom)) {
            is RaIdentity.Linked -> identity.link
            else -> return RaPhase.NotFound(identity)
        }
    } catch (e: RaException) {
        return RaPhase.Failed(e.failure)
    }
    val cached = (shown as? RaPhase.Ready)?.progress?.takeIf { it.gameId == link.gameId } ?: ra.cachedProgress(link.gameId)
    if (cached != null && ra.isFresh(cached)) return RaPhase.Ready(link, cached, null)
    show(if (cached != null) RaPhase.Ready(link, cached, null) else RaPhase.Loading(link))
    return try {
        RaPhase.Ready(link, ra.progress(link.gameId), null)
    } catch (e: RaException) {
        if (cached != null) RaPhase.Ready(link, cached, e.failure) else RaPhase.Failed(e.failure)
    }
}

@Composable
private fun failureText(failure: RaFailure, cachedAt: Long?): String = when {
    cachedAt != null && failure is RaFailure.Offline -> stringResource(R.string.ra_state_cached, shortDate(cachedAt, withTime = true))
    failure is RaFailure.NoAccount -> stringResource(R.string.ra_state_no_account)
    failure is RaFailure.BadKey -> stringResource(R.string.ra_state_bad_key)
    failure is RaFailure.NoUser -> stringResource(R.string.ra_state_no_user)
    failure is RaFailure.Server -> stringResource(R.string.ra_state_server, failure.status)
    else -> stringResource(R.string.ra_state_offline)
}

@Composable
private fun filterLabel(filter: RaFilter, count: Int): String = when (filter) {
    RaFilter.All -> stringResource(R.string.ra_filter_all, count)
    RaFilter.Unlocked -> stringResource(R.string.ra_filter_unlocked, count)
    RaFilter.Locked -> stringResource(R.string.ra_filter_locked, count)
}

@Composable
private fun RaHeader(rom: Rom, ready: RaPhase.Ready?, waiting: Boolean, sheen: SkeletonSheen) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The game's own cover until RetroAchievements' icon has come and faded in over it.
        Box(Modifier.size(46.dp)) {
            CoverArt(rom, Modifier.size(46.dp), shape = RoundedCornerShape(9.dp), initialsSize = 15.sp)
            ready?.progress?.iconUrl?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(46.dp).clip(RoundedCornerShape(9.dp))) }
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.ra_title), fontSize = 17.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            Text(
                ready?.progress?.title?.takeIf { it.isNotBlank() } ?: rom.displayName,
                fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        val ring = ready?.progress?.takeIf { it.total > 0 }
        if (ring != null || waiting) {
            Crossfade(ring != null, animationSpec = tween(RING_SWAP_MS), label = "ra-ring-wait") { real ->
                val shown = ready?.progress?.takeIf { it.total > 0 }
                if (real && shown != null) ProgressRing(shown, 46.dp, 4.5.dp, 11.5.sp)
                else Box(Modifier.size(46.dp).skeleton(sheen, ring = 4.5.dp))
            }
        }
    }
}

@Composable
internal fun AwardChip(award: RaAward, large: Boolean = false) {
    val tone = awardTone(award)
    val label = when (award) {
        RaAward.MASTERED -> stringResource(R.string.ra_award_mastered)
        RaAward.COMPLETED -> stringResource(R.string.ra_award_completed)
        RaAward.BEATEN_HARDCORE -> stringResource(R.string.ra_award_beaten_hardcore)
        RaAward.BEATEN_SOFTCORE -> stringResource(R.string.ra_award_beaten_softcore)
    }
    Row(
        Modifier.clip(CircleShape).background(tone.copy(alpha = 0.16f)).padding(horizontal = if (large) 14.dp else 10.dp, vertical = if (large) 6.dp else 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(if (large) 16.dp else 12.dp)) { drawTrophyGlyph(tone) }
        Text(label, fontSize = if (large) 15.sp else 12.sp, fontWeight = FontWeight.ExtraBold, color = tone, maxLines = 1)
    }
}

/** Gold for a mastery or completion, as RetroAchievements frames them; a beaten game takes the accent. */
@Composable
internal fun awardTone(award: RaAward): Color = when (award) {
    RaAward.MASTERED, RaAward.COMPLETED -> goldTone()
    else -> accentUi()
}

@Composable
internal fun goldTone(): Color = if (LocalEmufiiDarkTheme.current) themeColor("library.achievements.gold-dark", 0xFFF2C14E) else themeColor("library.achievements.gold-light", 0xFFB7860B)

/** One line under the header: the counts, the bar, the award; the list below keeps the card's height. */
@Composable
private fun ProgressStrip(progress: RaProgress) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                listOfNotNull(
                    stringResource(R.string.ra_count_of, progress.unlocked, progress.total),
                    stringResource(R.string.ra_points_of, progress.earnedPoints, progress.points),
                ).joinToString(" · "),
                fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            ProgressBar(progress, 5.dp)
        }
        progress.award?.let { AwardChip(it) }
    }
}

@Composable
internal fun ProgressRing(progress: RaProgress, size: Dp, stroke: Dp, textSize: androidx.compose.ui.unit.TextUnit) {
    val share = if (progress.total == 0) 0f else progress.unlocked.toFloat() / progress.total
    val hard = if (progress.total == 0) 0f else progress.hardcore.toFloat() / progress.total
    val shown by animateFloatAsState(share, tween(600), label = "ra-ring")
    val shownHard by animateFloatAsState(hard, tween(600), label = "ra-ring-hard")
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
    val tone = progress.award?.let { awardTone(it) } ?: accentUi()
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = stroke.toPx()
            val inset = w / 2
            val arc = Size(this.size.width - w, this.size.height - w)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
            drawArc(tone.copy(alpha = 0.45f), -90f, 360f * shown, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
            if (shownHard > 0f) drawArc(tone, -90f, 360f * shownHard, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text(
            NumberFormat.getPercentInstance().format(share.toDouble()),
            fontSize = textSize, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface, maxLines = 1
        )
    }
}

/** Softcore unlocks in the accent's shade, hardcore ones over them in full. */
@Composable
internal fun ProgressBar(progress: RaProgress, height: Dp) {
    val share = if (progress.total == 0) 0f else progress.unlocked.toFloat() / progress.total
    val hard = if (progress.total == 0) 0f else progress.hardcore.toFloat() / progress.total
    val shown by animateFloatAsState(share, tween(600), label = "ra-bar")
    val shownHard by animateFloatAsState(hard, tween(600), label = "ra-bar-hard")
    val tone = progress.award?.let { awardTone(it) } ?: accentUi()
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
    Canvas(Modifier.fillMaxWidth().height(height).clip(CircleShape)) {
        drawRect(track)
        drawRoundRect(tone.copy(alpha = 0.45f), size = Size(this.size.width * shown, this.size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(this.size.height / 2))
        drawRoundRect(tone, size = Size(this.size.width * shownHard, this.size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(this.size.height / 2))
    }
}

@Composable
private fun AchievementList(
    progress: RaProgress,
    filter: RaFilter,
    enabled: Boolean,
    dual: Boolean,
    fromSkeleton: Boolean,
    sheen: SkeletonSheen,
    room: Dp,
    measured: Modifier,
    onFocus: (RaAchievement?) -> Unit,
) {
    val density = LocalDensity.current
    val moving = rememberAnimationsEnabled()
    var expanded by remember(progress.gameId) { mutableStateOf<Int?>(null) }
    var viewport by remember { mutableStateOf<Rect?>(null) }
    val scroll = rememberScrollState()
    var shown by remember(progress.gameId) { mutableStateOf(filter) }
    val list = remember(progress, shown) { filtered(progress.achievements, shown) }
    var rowPx by remember { mutableIntStateOf(0) }
    val gapPx = with(density) { ROW_GAP.toPx() }
    val roomPx = with(density) { room.toPx() }
    val pitch = maxOf(rowPx.toFloat(), with(density) { TouchTarget.toPx() }) + gapPx
    val fits = kotlin.math.ceil((roomPx + gapPx) / pitch).toInt()
    // Every filter is a part of All: the area keeps All's height, and the card stays put whichever is shown.
    val padPx = with(density) { RING_ROOM.toPx() }
    val floor = with(density) { minOf(roomPx, progress.achievements.size * pitch - gapPx + 2 * padPx).coerceAtLeast(0f).toDp() }
    val swap = remember(progress.gameId) { FilterSwap(if (fromSkeleton && moving) fits else 0, minOf(list.size, fits)) }
    var composed by remember(progress.gameId) { mutableIntStateOf(minOf(list.size, fits + 1)) }

    LaunchedEffect(filter) {
        if (filter == shown && !swap.running) return@LaunchedEffect
        if (!moving) {
            shown = filter
            expanded = null
            composed = filtered(progress.achievements, filter).size
            scroll.scrollTo(0)
            return@LaunchedEffect
        }
        if (!swap.running) {
            val at = Nav.current?.bounds()?.center
            swap.landFirst = at != null && viewport?.contains(at) == true
            val first = ((scroll.value - padPx) / pitch).toInt().coerceAtLeast(0)
            swap.leaving = minOf(list.size - first, fits + 1).coerceAtLeast(0)
            swap.shift.snapTo(-(scroll.value - first * pitch))
            swap.clock.snapTo(0f)
            swap.swapped = false
            swap.running = true
        }
        if (filter != shown) {
            val t = swap.clock.value
            if (t > LEAVE_MS) {
                swap.leaving = maxOf(swap.leaving, swap.arriving)
                swap.clock.animateTo(LEAVE_MS.toFloat(), tween(((t - LEAVE_MS) / 2).toInt(), easing = LinearEasing))
            } else {
                swap.clock.animateTo(LEAVE_MS.toFloat(), tween((LEAVE_MS - t).toInt(), easing = LinearEasing))
            }
            val next = filtered(progress.achievements, filter)
            shown = filter
            expanded = null
            swap.arriving = minOf(next.size, fits)
            composed = minOf(next.size, fits + 1)
            swap.swapped = true
            scroll.scrollTo(0)
        }
        coroutineScope {
            launch { swap.shift.animateTo(0f, tween(SETTLE_MS, easing = FastOutSlowInEasing)) }
            swap.clock.animateTo(swap.end, tween((swap.end - swap.clock.value).toInt().coerceAtLeast(0), easing = LinearEasing))
        }
        swap.running = false
        swap.landFirst = false
    }
    // The rows under the window's edge come a few per frame once the swap is over: 54 at once held a frame 90 ms.
    LaunchedEffect(shown, swap.running, list.size) {
        if (swap.running) return@LaunchedEffect
        while (composed < list.size) {
            withFrameNanos { }
            composed = minOf(list.size, composed + ROWS_PER_FRAME)
        }
    }

    val parent = LocalNavHold.current
    val hold = remember(swap) { derivedStateOf { parent?.value == true || swap.running } }
    Box(Modifier.fillMaxWidth().heightIn(min = floor).then(measured)) {
        CompositionLocalProvider(LocalNavHold provides hold) {
            key(shown) {
                if (list.isEmpty()) {
                    Box(Modifier.graphicsLayer { alpha = swap.content(0) }) {
                        QuietNote(stringResource(if (shown == RaFilter.Unlocked) R.string.ra_empty_unlocked else R.string.ra_empty_locked), warn = false)
                    }
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = room)
                            .onGloballyPositioned { viewport = it.windowRect() }
                            // Still scrolled while the rows leave; from the swap on, at the top, where the shift holds them.
                            .graphicsLayer { translationY = if (swap.swapped) swap.shift.value else 0f }
                            .fadingScroll(scroll)
                            // The ring's room inside the window: the first and last rows come in whole with it, never against the edge.
                            .padding(vertical = RING_ROOM),
                        verticalArrangement = Arrangement.spacedBy(ROW_GAP)
                    ) {
                        val rise = with(density) { RISE.toPx() }
                        list.take(composed).forEachIndexed { i, a ->
                            AchievementRow(
                                progress, a, enabled,
                                open = expanded == a.id && !dual,
                                viewport = { viewport },
                                sheen = sheen,
                                well = { swap.well(i) },
                                fade = Modifier.graphicsLayer {
                                    alpha = swap.content(i)
                                    translationY = (1f - swap.rise(i)) * rise
                                    compositingStrategy = CompositingStrategy.ModulateAlpha
                                },
                                preferred = swap.landFirst && i == 0,
                                onMeasured = if (i == 0) { h -> rowPx = h } else null,
                                onFocus = onFocus,
                            ) {
                                Sfx.click()
                                expanded = if (expanded == a.id) null else a.id
                                onFocus(a)
                            }
                        }
                    }
                }
            }
        }
        if (swap.running) {
            Box(Modifier.matchParentSize().clipToBounds().skeletonStage(sheen)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = RING_ROOM)
                        .wrapContentHeight(Alignment.Top, unbounded = true)
                        .graphicsLayer { translationY = swap.shift.value },
                    verticalArrangement = Arrangement.spacedBy(ROW_GAP)
                ) {
                    repeat(maxOf(swap.leaving, swap.arriving)) { i ->
                        SkeletonRow(sheen, i, Modifier.graphicsLayer {
                            alpha = swap.cover(i)
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        })
                    }
                }
            }
        }
    }
}

private fun filtered(all: List<RaAchievement>, filter: RaFilter): List<RaAchievement> = when (filter) {
    RaFilter.All -> all
    RaFilter.Unlocked -> all.filter { it.unlocked }.sortedByDescending { it.unlockedAt }
    RaFilter.Locked -> all.filter { !it.unlocked }
}

/**
 * One filter change on a single clock, in ms: the shown rows fade into their placeholders, the list is swapped under
 * them, then each placeholder resolves into its row, top first. Only layers and draws read it.
 */
@Stable
private class FilterSwap(leaving: Int, arriving: Int) {
    val clock = Animatable(LEAVE_MS.toFloat())
    val shift = Animatable(0f)
    var running by mutableStateOf(leaving > 0)
    var leaving by mutableIntStateOf(leaving)
    var arriving by mutableIntStateOf(arriving)
    var landFirst by mutableStateOf(false)

    var swapped by mutableStateOf(false)
    val end: Float get() = REVEAL_AT_MS + (maxOf(arriving, 1) - 1) * STAGGER_MS + ROW_IN_MS.toFloat()

    fun rise(i: Int): Float {
        if (!running || clock.value < LEAVE_MS) return 1f
        val k = minOf(i, maxOf(arriving, 1) - 1)
        return ease((clock.value - REVEAL_AT_MS - k * STAGGER_MS) / ROW_IN_MS)
    }

    fun content(i: Int): Float = when {
        !running -> 1f
        clock.value < LEAVE_MS -> 1f - ease(clock.value / LEAVE_MS)
        else -> rise(i)
    }

    fun cover(i: Int): Float {
        if (!running) return 0f
        val t = clock.value
        if (t < LEAVE_MS) return if (i < leaving) ease(t / LEAVE_MS) else 0f
        val after = ease((t - LEAVE_MS) / LEAVE_MS)
        val there = if (i < leaving) 1f else after
        return if (i < arriving) there * (1f - rise(i)) else there * (1f - after)
    }

    /** A row the leaving list did not have grows its well with its placeholder's, never in one frame. */
    fun well(i: Int): Float =
        if (!running || clock.value < LEAVE_MS || i < leaving) 1f else ease((clock.value - LEAVE_MS) / LEAVE_MS)

    private fun ease(x: Float): Float = FastOutSlowInEasing.transform(x.coerceIn(0f, 1f))
}

@Composable
private fun AchievementRow(
    progress: RaProgress,
    a: RaAchievement,
    enabled: Boolean,
    open: Boolean,
    viewport: () -> Rect?,
    sheen: SkeletonSheen,
    well: () -> Float,
    fade: Modifier,
    preferred: Boolean,
    onMeasured: ((Int) -> Unit)?,
    onFocus: (RaAchievement?) -> Unit,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    val ink = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    val wellColor = wellInk()
    var rect by remember { mutableStateOf<Rect?>(null) }
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val margin = with(LocalDensity.current) { RING_ROOM.toPx() }
    // Details grow the row under the list's edge: once grown, the whole row is scrolled in.
    LaunchedEffect(open) {
        if (open) {
            kotlinx.coroutines.delay(DETAILS_SETTLE_MS)
            bring.reveal(rect?.size, margin)
        }
    }
    val focused by remember {
        derivedStateOf {
            Nav.moved.intValue
            // Under a finger the cursor stays where the pad left it, unseen: rows scrolled under it took the top
            // screen from the row just tapped.
            if (!Nav.keyboard) return@derivedStateOf false
            val at = Nav.current?.bounds()?.center
            val mine = rect
            at != null && mine != null && mine.contains(at)
        }
    }
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        onFocus(a)
        bring.reveal(rect?.size, margin)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned {
                rect = it.windowRect()
                if (!open) onMeasured?.invoke(it.size.height)
            }
            .bringIntoViewRequester(bring)
            // The ring hugs the row, grown or not, and never leaves the list's window while it scrolls.
            .skyTap(
                shape,
                enabled = enabled,
                preferred = preferred,
                ringWidth = 3.dp,
                ringMax = 6.dp,
                navBounds = { r -> viewport()?.let { v -> if (r.overlaps(v)) r.intersect(v) else null } ?: r },
                ringClip = viewport,
                onClick = onClick,
            )
            .drawBehind { drawRect(wellColor, alpha = well()) }
            .padding(horizontal = 8.dp, vertical = 7.dp)
            .animateContentSize(tween(180)),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = if (open) Alignment.Top else Alignment.CenterVertically
    ) {
        Box(fade) { Badge(a, 44.dp, sheen) }
        Column(Modifier.weight(1f).then(fade), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                a.title, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                color = if (a.unlocked) ink else ink.copy(alpha = 0.72f), maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                a.description, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold,
                color = secondary, maxLines = if (open) 8 else 1, overflow = TextOverflow.Ellipsis
            )
            if (open) {
                Spacer(Modifier.height(2.dp))
                factsOf(progress, a).forEach { line ->
                    Text(line, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = secondary, maxLines = 2)
                }
            }
        }
        Column(fade, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            PointsPill(a.points, a.unlocked)
            val side = a.unlockedAt?.let { shortDate(it, withTime = false) }
                ?: progress.rarity(a)?.let { percent(it) }
            if (side != null && !open) Text(side, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = secondary, maxLines = 1)
        }
    }
}

/** Room for the ring above and below: a row reached at the list's edge comes in whole. */
private suspend fun androidx.compose.foundation.relocation.BringIntoViewRequester.reveal(size: Size?, margin: Float) {
    if (size == null) return
    runCatching { bringIntoView(Rect(0f, -margin, size.width, size.height + margin)) }
}

/**
 * A row's placeholder, laid out as [AchievementRow] with transparent text of the same styles: its height is the row's
 * at any font scale, and each block sits where the badge, the title, the description, the points and the date will.
 */
@Composable
private fun SkeletonRow(sheen: SkeletonSheen, index: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(PopupTokens.itemCorner)
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(TouchTarget, TouchTarget)
            .background(wellInk(), shape)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(44.dp).skeleton(sheen, RoundedCornerShape(44.dp * 0.18f)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                " ", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color.Transparent, maxLines = 1,
                modifier = Modifier.fillMaxWidth(TITLE_SHARES[index % TITLE_SHARES.size]).skeleton(sheen, bar = 11.dp)
            )
            Text(
                " ", fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.Transparent, maxLines = 1,
                modifier = Modifier.fillMaxWidth(LINE_SHARES[index % LINE_SHARES.size]).skeleton(sheen, bar = 8.dp)
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                stringResource(R.string.ra_points, 10), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = Color.Transparent, maxLines = 1,
                modifier = Modifier.skeleton(sheen).padding(horizontal = 8.dp, vertical = 2.dp)
            )
            Text("00 %", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.Transparent, maxLines = 1, modifier = Modifier.skeleton(sheen, bar = 8.dp))
        }
    }
}

/**
 * While the dump is hashed or the list asked for: the strip, the filter and the rows the list will stand in, in its
 * places and at its height, so the list resolves out of them without the card moving.
 */
@Composable
private fun WaitingRows(label: String, byTitle: Boolean, sheen: SkeletonSheen, room: Dp, measured: Modifier) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.fillMaxWidth().height(5.dp).skeleton(sheen))
        }
    }
    if (byTitle) QuietNote(stringResource(R.string.ra_by_title), warn = true)
    CardLine(stringResource(R.string.ra_filter), { drawFilterGlyph(it) }, {}, enabled = false, blocked = true, plain = true)
    val count = kotlin.math.ceil((room + ROW_GAP) / (TouchTarget + ROW_GAP)).toInt()
    Box(Modifier.fillMaxWidth().height(room).then(measured).clipToBounds().skeletonStage(sheen)) {
        Column(Modifier.fillMaxWidth().padding(top = RING_ROOM).wrapContentHeight(Alignment.Top, unbounded = true), verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
            repeat(count) { SkeletonRow(sheen, it) }
        }
    }
}

/** Unlock date, hardcore, rarity and kind, one line each: what the top screen shows large on two screens. */
@Composable
internal fun factsOf(progress: RaProgress, a: RaAchievement): List<String> = listOfNotNull(
    a.unlockedAt?.let {
        stringResource(R.string.ra_unlocked_on, shortDate(it, withTime = true)) +
            if (a.earnedHardcoreAt != null) " · " + stringResource(R.string.ra_hardcore) else ""
    } ?: stringResource(R.string.ra_locked),
    progress.rarity(a)?.let { stringResource(R.string.ra_rarity, percent(it)) },
    when (a.type) {
        RaType.PROGRESSION -> stringResource(R.string.ra_type_progression)
        RaType.WIN -> stringResource(R.string.ra_type_win)
        RaType.MISSABLE -> stringResource(R.string.ra_type_missable)
        RaType.OTHER -> null
    },
)

/**
 * A badge as RetroAchievements draws it: its grey `_lock` twin while locked, a gold frame once earned in hardcore. In a
 * list ([sheen]), the light of the list's placeholders keeps crossing it until its image is in.
 */
@Composable
internal fun Badge(a: RaAchievement, size: Dp, sheen: SkeletonSheen? = null) {
    val corner = RoundedCornerShape(size * 0.18f)
    val frame = if (a.earnedHardcoreAt != null) Modifier.border(2.dp, goldTone(), corner) else Modifier
    val model = if (a.unlocked) a.badgeUrl else a.lockedBadgeUrl
    var painted by remember(model) { mutableStateOf(false) }
    val well = if (sheen != null && !painted) Modifier.skeleton(sheen, corner) else Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
    AsyncImage(
        model = model,
        contentDescription = a.title,
        contentScale = ContentScale.Crop,
        alpha = if (a.unlocked) 1f else 0.85f,
        onSuccess = { painted = true },
        onError = { painted = true },
        modifier = Modifier.size(size).clip(corner).then(well).then(frame)
    )
}

@Composable
internal fun PointsPill(points: Int, lit: Boolean, large: Boolean = false) {
    val tone = if (lit) accentUi() else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        stringResource(R.string.ra_points, points),
        fontSize = if (large) 15.sp else 11.5.sp,
        fontWeight = FontWeight.ExtraBold,
        color = tone,
        maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(tone.copy(alpha = 0.14f)).padding(horizontal = if (large) 12.dp else 8.dp, vertical = if (large) 4.dp else 2.dp)
    )
}

@Composable
private fun QuietState(title: String, hint: String?) {
    Column(
        Modifier.fillMaxWidth().background(wellInk(), RoundedCornerShape(PopupTokens.itemCorner)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f))
        if (hint != null) Text(hint, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QuietNote(text: String, warn: Boolean) {
    Text(
        text,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (warn) warnTone() else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 6.dp)
    )
}

internal fun shortDate(at: Long, withTime: Boolean): String =
    (if (withTime) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) else DateFormat.getDateInstance(DateFormat.MEDIUM)).format(Date(at))

internal fun percent(share: Float): String =
    NumberFormat.getPercentInstance().apply { maximumFractionDigits = if (share < 0.1f) 1 else 0 }.format(share.toDouble())

internal fun DrawScope.drawTrophyGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.09f
    val cup = androidx.compose.ui.graphics.Path().apply {
        moveTo(s * 0.28f, s * 0.14f)
        lineTo(s * 0.72f, s * 0.14f)
        lineTo(s * 0.70f, s * 0.42f)
        cubicTo(s * 0.68f, s * 0.58f, s * 0.32f, s * 0.58f, s * 0.30f, s * 0.42f)
        close()
    }
    drawPath(cup, color, style = Stroke(width = w, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    drawArc(color, 90f, 180f, false, Offset(s * 0.12f, s * 0.18f), Size(s * 0.2f, s * 0.2f), style = Stroke(width = w))
    drawArc(color, -90f, 180f, false, Offset(s * 0.68f, s * 0.18f), Size(s * 0.2f, s * 0.2f), style = Stroke(width = w))
    drawLine(color, Offset(s / 2, s * 0.58f), Offset(s / 2, s * 0.74f), strokeWidth = w)
    drawLine(color, Offset(s * 0.32f, s * 0.84f), Offset(s * 0.68f, s * 0.84f), strokeWidth = w * 1.2f, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.38f, s * 0.74f), Offset(s * 0.62f, s * 0.74f), strokeWidth = w, cap = StrokeCap.Round)
}

private fun DrawScope.drawFilterGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.1f
    drawLine(color, Offset(s * 0.14f, s * 0.26f), Offset(s * 0.86f, s * 0.26f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.26f, s * 0.5f), Offset(s * 0.74f, s * 0.5f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.4f, s * 0.74f), Offset(s * 0.6f, s * 0.74f), strokeWidth = w, cap = StrokeCap.Round)
}

private fun DrawScope.drawRetryGlyph(color: Color) {
    val s = size.minDimension
    val w = s * 0.1f
    drawArc(color, -60f, 300f, false, Offset(s * 0.16f, s * 0.16f), Size(s * 0.68f, s * 0.68f), style = Stroke(width = w, cap = StrokeCap.Round))
    drawLine(color, Offset(s * 0.76f, s * 0.1f), Offset(s * 0.76f, s * 0.3f), strokeWidth = w, cap = StrokeCap.Round)
    drawLine(color, Offset(s * 0.76f, s * 0.3f), Offset(s * 0.56f, s * 0.3f), strokeWidth = w, cap = StrokeCap.Round)
}

private val LIST_RESERVE = 190.dp
private val LIST_MIN = 150.dp
private val RING_ROOM = 10.dp
private const val DETAILS_SETTLE_MS = 200L
private val LIST_MAX = 520.dp
private val ROW_GAP = 5.dp
private val RISE = 5.dp
private const val RING_SWAP_MS = 220
private const val ROWS_PER_FRAME = 4
private const val LEAVE_MS = 100f
private const val REVEAL_AT_MS = 150f
private const val STAGGER_MS = 34f
private const val ROW_IN_MS = 200
private const val SETTLE_MS = 260
private val TITLE_SHARES = floatArrayOf(0.62f, 0.8f, 0.5f, 0.72f, 0.56f, 0.86f, 0.66f)
private val LINE_SHARES = floatArrayOf(0.84f, 0.66f, 0.92f, 0.74f, 0.88f, 0.6f, 0.78f)
