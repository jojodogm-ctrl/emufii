package eu.emufii.app.ui.screens.session

import eu.emufii.app.ui.components.fadingScroll
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.tappableElementIgnoringVisibility
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.library.Rom
import eu.emufii.app.network.RelayRegion
import eu.emufii.app.network.RelayRegions
import eu.emufii.app.ui.components.SessionCartridge
import eu.emufii.app.ui.components.latencyColor
import eu.emufii.app.ui.components.regionName
import eu.emufii.app.secondscreen.PanelStep
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import eu.emufii.app.ui.LocalGlassPane
import eu.emufii.app.ui.PageArt
import eu.emufii.app.ui.PageGlass
import eu.emufii.app.ui.frostFace
import eu.emufii.app.ui.riseIn
import eu.emufii.app.ui.screens.library.HeroBackdrop
import eu.emufii.app.ui.screens.library.HeroLogo
import eu.emufii.app.ui.screens.library.WindowBleed
import eu.emufii.app.ui.screens.library.FACTS_HEIGHT
import eu.emufii.app.ui.screens.library.coverTone
import eu.emufii.app.ui.screens.library.factsFill
import eu.emufii.app.ui.screens.library.factsRim
import eu.emufii.app.ui.dual.DualPanel
import eu.emufii.app.ui.dual.PanelWindow
import eu.emufii.app.ui.dual.dualScreen
import eu.emufii.app.ui.sky.SkyCoverEffect
import eu.emufii.app.ui.sky.LocalShellPadding
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.statusBoxTop
import eu.emufii.app.ui.theme.Day
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import kotlinx.coroutines.flow.StateFlow

@Composable
private fun floorInk(): Color = when {
    LocalEmufiiOledTheme.current && LocalEmufiiDarkTheme.current -> Color.Black
    LocalEmufiiDarkTheme.current -> Night.floorLow
    else -> Day.floor
}

/** The game's art over the whole screen, as the library's top stage, with the floor rising at its foot where the cartridge stands. */
@Composable
internal fun SessionBackdrop(rom: Rom?) {
    val art = rememberLayerBackdrop()
    PageArt(art)
    Box(Modifier.fillMaxSize().layerBackdrop(art)) {
        // Softened a little, as a backdrop: the art stays the game's, the text over it reads.
        WindowBleed { HeroBackdrop(rom, Modifier.fillMaxSize(), floorFrom = 1.08f, softDp = BACKDROP_SOFT_DP, onShown = SessionCartridge::backdropShown) }
        val floor = floorInk()
        // Upright, the seats and the plate stand over the art itself, far above the band: the floor rises behind them.
        val upright = LocalSkyLayout.current.isCompact
        Spacer(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(Brush.verticalGradient(0f to floor.copy(alpha = 0.55f), 0.2f to Color.Transparent, endY = size.height))
                    drawRect(
                        Brush.verticalGradient(
                            if (upright) 0.2f to floor.copy(alpha = 0.45f) else 0.38f to Color.Transparent,
                            1f - SessionCartridge.BAND_HEIGHT to floor.copy(alpha = 0.62f),
                            0.9f to floor.copy(alpha = 0.92f),
                            1f to floor,
                            endY = size.height
                        )
                    )
                }
        )
    }
}

/**
 * The session's screen, the same for every console: the game's art, its logo with the session's facts and who is in
 * under it, and the plate on the right; on two screens the plate stands on the panel.
 */
@Composable
internal fun SessionRoom(
    rom: Rom?,
    title: String,
    facts: @Composable () -> Unit,
    seats: @Composable (face: Dp) -> Unit,
    card: @Composable (compact: Boolean, maxHeight: Dp) -> Unit,
    modifier: Modifier = Modifier,
    panelWindow: FrameLayout? = null,
    reserveLauncherSpace: Boolean = true,
    over: @Composable BoxScope.() -> Unit = {},
) {
    val hero by eu.emufii.app.artwork.rememberHeroArt(rom)
    hero?.let { SkyCoverEffect(it) }
    val dual = dualScreen()
    // Its own page of glass: the room is also shown where no page holds it, before a game of its own window starts.
    PageGlass(LocalGlassPane.current) {
        Box(modifier.fillMaxSize()) {
            SessionBackdrop(rom)
            Box(Modifier.fillMaxSize().sessionReveal(0f)) {
                SessionScene(
                    logo = { w, h -> SessionLogo(rom, title, w, h) },
                    facts = facts,
                    seats = seats,
                    reserveLauncherSpace = dual || reserveLauncherSpace,
                    card = if (dual) null else { _, maxHeight -> card(reserveLauncherSpace || maxHeight < FULL_CARD_HEIGHT, maxHeight) },
                )
                over()
            }
        }
    }
    val tone = rom?.let { coverTone(it) }
    val panel: @Composable () -> Unit = { SessionPanel(tone, hero) { _, maxHeight -> card(false, maxHeight) } }
    if (panelWindow != null) PanelWindow(panelWindow, panel) else DualPanel(backdrop = false, content = panel)
}

/**
 * The logo with the session's facts and the seats under it, above the cartridge band, as the library shows a game.
 * [card] is the one-screen plate, on the right above the band; upright, under the seats.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SessionScene(
    logo: @Composable (maxWidth: Dp, maxHeight: Dp) -> Unit,
    facts: @Composable () -> Unit,
    seats: @Composable (face: Dp) -> Unit,
    reserveLauncherSpace: Boolean,
    card: (@Composable (width: Dp, maxHeight: Dp) -> Unit)?,
) {
    val page = LocalShellPadding.current
    val direction = LocalLayoutDirection.current
    val layout = LocalSkyLayout.current
    val statusBox = if (reserveLauncherSpace) statusBoxTop() else 0.dp
    // A taskbar or a 3-button bar is drawn opaque at the foot: the band stands on it, as the planted media does.
    val foot = WindowInsets.tappableElementIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight - foot
        val top = page.calculateTopPadding()
        val start = page.calculateStartPadding(direction) + layout.gutter
        val end = page.calculateEndPadding(direction) + layout.gutter
        val portrait = w < 600.dp && h > w

        if (portrait && card != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .height((if (reserveLauncherSpace) maxHeight - statusBox else h) - 8.dp)
                    .fadingScroll()
                    .padding(start = start, end = end, top = top + 12.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, if (reserveLauncherSpace) Alignment.Top else Alignment.CenterVertically)
            ) {
                Box(Modifier.riseIn(0)) { logo(w * 0.8f, 96.dp) }
                Box(Modifier.riseIn(1)) { facts() }
                Box(Modifier.riseIn(2)) { seats(44.dp) }
                Box(Modifier.riseIn(3).padding(top = 2.dp)) { card(w - start - end, Dp.Infinity) }
            }
        } else {
            val cardWidth = if (card != null) minOf(CARD_MAX_SINGLE, w * 0.5f - end) else 0.dp
            val sceneEnd = if (card != null) end + cardWidth + 16.dp else end
            val low = if (reserveLauncherSpace) h * (1f - MEDIA_FOOT) else h - 10.dp
            val sceneBottom = if (reserveLauncherSpace) h * (1f - SessionCartridge.BAND_HEIGHT) else low
            Column(
                Modifier
                    .padding(start = start, end = sceneEnd)
                    .fillMaxWidth()
                    .midScreen(top + 14.dp, h / 2, low)
                    .heightIn(max = (sceneBottom - top - 14.dp).coerceAtLeast(0.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth().riseIn(0), contentAlignment = Alignment.Center) {
                    logo(minOf(maxWidth, w * 0.5f), maxHeight)
                }
                Box(Modifier.riseIn(1)) { facts() }
                Box(Modifier.riseIn(2).padding(bottom = 6.dp)) { seats(if (card != null) 44.dp else 50.dp) }
            }
            if (card != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = end)
                        .width(cardWidth)
                        .midScreen(top + 10.dp, h / 2, low)
                        .riseIn(3)
                ) {
                    card(cardWidth, (low - top - 10.dp).coerceAtLeast(160.dp))
                }
            }
        }
    }
}

/** The title in Figtree Black when the game has no art of its own to stand in for it. */
@Composable
internal fun SessionLogo(rom: Rom?, title: String, maxWidth: Dp, maxHeight: Dp) {
    if (rom != null) {
        HeroLogo(rom, maxWidth = maxWidth, maxHeight = maxHeight, fontSize = (maxHeight.value * 0.3f).coerceIn(26f, 64f).sp)
        return
    }
    Text(
        title,
        style = FigtreeStyle.copy(
            fontSize = 34.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.03).em,
            fontWeight = FontWeight.Black,
            color = Color.White,
            shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 4f), 24f),
            textAlign = TextAlign.Center,
        ),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(maxWidth)
    )
}

/**
 * The session's facts on the library's facts plate, under the logo as a game's are: your part in it, the console, and
 * the round trip to the server, named when the session says which, when there is one.
 */
@Composable
internal fun SessionFacts(parts: List<String>, region: String?, ping: StateFlow<Int?>?, peerMs: Int? = null) {
    val frost = eu.emufii.app.ui.frost()
    val ink = if (frost != null) MaterialTheme.colorScheme.onSurface else Color.White
    val style = FigtreeStyle.copy(
        fontSize = 12.5.sp,
        fontWeight = FontWeight.ExtraBold,
        color = ink,
        fontFeatureSettings = "tnum",
        shadow = if (frost != null) null else Shadow(Color.Black.copy(alpha = 0.75f), Offset(0f, 2f), 10f),
    )
    val rim = factsRim()
    Row(
        Modifier
            .height(FACTS_HEIGHT)
            .then(
                if (frost != null) Modifier.frostFace(frost, CircleShape)
                else Modifier.clip(CircleShape).background(factsFill()).then(if (rim.alpha > 0f) Modifier.border(1.dp, rim, CircleShape) else Modifier)
            )
            .animateContentSize(tween(SWAP_IN_MS))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(parts.joinToString("  ·  "), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (ping != null) {
            val ms = peerMs ?: ping.collectAsStateWithLifecycle().value
            Text("·", style = style)
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (ms == null) ink.copy(alpha = 0.5f) else latencyColor(ms.toDouble(), LocalEmufiiDarkTheme.current))
            )
            val trip = ms?.let { stringResource(eu.emufii.app.R.string.hint_sheet_ping_ms, it) } ?: stringResource(eu.emufii.app.R.string.sessions_measuring)
            val route = if (peerMs != null) stringResource(eu.emufii.app.R.string.session_player_link) else region?.let { regionLabel(it) }
            FadingText(listOfNotNull(route, trip).joinToString("  ·  "), style)
        }
    }
}

@Composable
internal fun regionLabel(id: String): String {
    val options by RelayRegions.options.collectAsStateWithLifecycle()
    return regionName(options.firstOrNull { it.region.id == id }?.region ?: RelayRegion(id, "", ""))
}

internal enum class LineState { Idle, Busy, Waiting, Done }

internal fun lineState(step: PanelStep): LineState = when {
    step.done -> LineState.Done
    step.busy -> LineState.Busy
    step.waiting -> LineState.Waiting
    else -> LineState.Idle
}

/** A line whose words change in place: the new ones fade in over the old, nothing blinks. */
@Composable
internal fun FadingText(text: String, style: TextStyle, maxLines: Int = 1, modifier: Modifier = Modifier, align: Alignment = Alignment.CenterStart) {
    AnimatedContent(
        targetState = text,
        transitionSpec = { fadeIn(tween(SWAP_IN_MS, delayMillis = SWAP_OUT_MS / 2)) togetherWith fadeOut(tween(SWAP_OUT_MS)) },
        contentAlignment = align,
        label = "fading-text",
        modifier = modifier
    ) { shown ->
        Text(shown, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** Text over the art: a soft shadow on the night, none by day where the floor under it is light. */
@Composable
internal fun sceneShadow(): Shadow? = if (LocalEmufiiDarkTheme.current) SCENE_SHADOW else null

private val SCENE_SHADOW = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 2f), 12f)
internal const val SWAP_IN_MS = 180
private const val BACKDROP_SOFT_DP = 5f
internal const val SWAP_OUT_MS = 110
private val CARD_MAX_SINGLE = 420.dp
private val FULL_CARD_HEIGHT = 400.dp
// The planted media's tallest share of the screen at its foot: a Wii disc, 0.21.
private const val MEDIA_FOOT = 0.22f

/** Its middle level with [middle], no higher than [top], its foot no lower than [bottom]. */
private fun Modifier.midScreen(top: Dp, middle: Dp, bottom: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0))
    val y = (middle.roundToPx() - placeable.height / 2)
        .coerceAtMost(bottom.roundToPx() - placeable.height)
        .coerceAtLeast(top.roundToPx())
    layout(placeable.width, constraints.maxHeight) { placeable.place(0, y) }
}
