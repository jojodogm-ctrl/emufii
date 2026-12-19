package eu.emufii.app.ui.screens.library

import com.kyant.backdrop.Backdrop

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import eu.emufii.app.ui.sky.dissolve
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.skyTap
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme

private class RoomInk(
    val centre: Color,
    val middle: Color,
    val edge: Color,
    val floorBack: Color,
    val floorFront: Color,
    val front: Color,
    val shadow: Color,
)

/** What stands on the floor casts this under its foot. */
@Composable
internal fun roomShadow(): Color = roomInk().shadow.copy(alpha = if (LocalEmufiiDarkTheme.current) 0.7f else 0.24f)

@Composable
internal fun roomWallIsOpaque(): Boolean = roomInk().run {
    centre.alpha == 1f && middle.alpha == 1f && edge.alpha == 1f
}

@Composable
private fun roomInk(): RoomInk {
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    return when {
        oled && dark -> RoomInk(
            Color.Black, Color.Black, Color.Black, Color.Black, themeColor("library.shelf-room.dark-floor-far", 0xFF07060A), Color.Black, Color.Black,
        )
        dark -> RoomInk(
            themeColor("library.shelf-room.dark-wall-top", 0xFF13111C), themeColor("library.shelf-room.dark-wall-middle", 0xFF0C0A12), themeColor("library.shelf-room.dark-floor-far", 0xFF07060A), themeColor("library.shelf-room.dark-shelf", 0xFF100E17), themeColor("library.shelf-room.dark-shelf-edge", 0xFF1A1723), themeColor("library.shelf-room.dark-floor", 0xFF0A090F),
            Color.Black,
        )
        else -> RoomInk(
            themeColor("library.shelf-room.light-wall-top", 0xFFF6F4F0), themeColor("library.shelf-room.light-wall-middle", 0xFFEDEAE4), themeColor("library.shelf-room.light-floor-far", 0xFFE2DFD7), themeColor("library.shelf-room.light-shelf", 0xFFE4E0D8), themeColor("library.shelf-room.light-shelf-edge", 0xFFD9D4CA), themeColor("library.shelf-room.light-floor", 0xFFD2CDC3),
            themeColor("library.shelf-room.light-shadow", 0xFF3A3226),
        )
    }
}

/**
 * The panel's room: a dark gradient, a light from above tinted by the selected cover, and the floor the cases
 * stand on from [floorY] to its front edge at [lipY], both in root pixels, the floor [raised] by so many pixels
 * while what stands on it stands higher. No sky, no stars. [design]: the height the room is drawn for; a taller
 * window adds its extra height above it, the wall and the light keeping their place over the floor.
 */
@Composable
internal fun ShelfRoom(
    tone: Color?,
    floorY: Float,
    lipY: Float,
    caseWidth: Dp,
    modifier: Modifier = Modifier,
    light: () -> Float = { 1f },
    raised: () -> Float = { 0f },
    caseShadow: () -> Float = { 1f },
    design: Dp = Dp.Unspecified,
) {
    val ink = roomInk()
    val dark = LocalEmufiiDarkTheme.current
    val fade = rememberRoomLight(tone)
    val origin = remember { floatArrayOf(0f) }
    Spacer(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { origin[0] = it.positionInRoot().y }
            // A layer of its own: the floor rising under the apps redrew, at each frame, the whole page it shared one with.
            .graphicsLayer()
            .drawBehind {
                val light = fade.now()
                val w = size.width
                val above = if (design.isSpecified) (size.height - design.toPx()).coerceAtLeast(0f) else 0f
                val h = size.height - above
                val floor = (floorY - origin[0] - raised()).takeIf { floorY > 0f } ?: (above + h * 0.58f)
                val lip = (lipY - origin[0]).takeIf { lipY > floorY } ?: (floor + h * 0.22f)
                val strength = (if (dark) 1f else 0.55f) * light()
                val sourceY = above + (floor - above) * 0.42f

                drawRect(
                    Brush.radialGradient(
                        0f to ink.centre, 0.5f to ink.middle, 1f to ink.edge,
                        center = Offset(w / 2f, above + h * 0.4f),
                        radius = maxOf(w, h) * 0.8f
                    )
                )
                // The light has no drawn source: only the air it crosses and the floor it lands on.
                scale(1f, 1.7f, pivot = Offset(w / 2f, sourceY)) {
                    drawCircle(
                        Brush.radialGradient(
                            0f to light.copy(alpha = 0.30f * strength),
                            0.55f to light.copy(alpha = 0.10f * strength),
                            1f to Color.Transparent,
                            center = Offset(w / 2f, sourceY),
                            radius = w * 0.34f
                        ),
                        radius = w * 0.34f,
                        center = Offset(w / 2f, sourceY)
                    )
                }

                drawRect(
                    Brush.verticalGradient(
                        0f to ink.floorBack.copy(alpha = 0f), 0.3f to ink.floorBack, 1f to ink.floorFront,
                        startY = floor, endY = lip
                    ),
                    topLeft = Offset(0f, floor),
                    size = Size(w, lip - floor)
                )
                scale(1f, 0.32f, pivot = Offset(w / 2f, floor)) {
                    drawCircle(
                        Brush.radialGradient(
                            0f to light.copy(alpha = 0.5f * strength),
                            1f to Color.Transparent,
                            center = Offset(w / 2f, floor),
                            radius = w * 0.36f
                        ),
                        radius = w * 0.36f,
                        center = Offset(w / 2f, floor)
                    )
                }
                drawRect(
                    Brush.verticalGradient(0f to ink.front, 0.45f to ink.middle, 1f to ink.edge, startY = lip, endY = size.height),
                    topLeft = Offset(0f, lip),
                    size = Size(w, size.height - lip)
                )
                fadeSides(ink.edge, floor, size.height)
                drawRect(
                    Brush.horizontalGradient(
                        0.08f to Color.Transparent, 0.5f to light.copy(alpha = 0.55f * strength), 0.92f to Color.Transparent
                    ),
                    topLeft = Offset(0f, lip),
                    size = Size(w, 1.dp.toPx())
                )
                val cast = caseShadow()
                if (caseWidth > 0.dp && cast > 0f) contactShadow(ink.shadow, floor, caseWidth.toPx() * cast, dark, cast)
            }
    )
}

private class RoomLight(start: Color) {
    var from by mutableStateOf(start)
    var to by mutableStateOf(start)
    val t = Animatable(1f)
    fun now() = dissolve(from, to, t.value)
}

/** The sky's dissolve: one mixed colour, never a tween through grey; a cover not read yet keeps the last light. */
@Composable
private fun rememberRoomLight(tone: Color?): RoomLight {
    val goal = tone ?: lastLight ?: NEUTRAL_LIGHT
    val fade = remember { RoomLight(lastLight ?: goal) }
    val moving = rememberAnimationsEnabled()
    LaunchedEffect(goal) {
        lastLight = goal
        if (goal == fade.to) return@LaunchedEffect
        fade.from = fade.now()
        fade.to = goal
        if (!moving) return@LaunchedEffect fade.t.snapTo(1f)
        fade.t.snapTo(0f)
        fade.t.animateTo(1f, tween(TONE_MS, easing = androidx.compose.animation.core.CubicBezierEasing(0.42f, 0f, 0.58f, 1f)))
    }
    return fade
}

private var lastLight: Color? = null

/** The floor and its front fade into the room at both sides: nothing frames the screen edge to edge. */
private fun DrawScope.fadeSides(edge: Color, top: Float, bottom: Float) {
    drawRect(
        Brush.horizontalGradient(0f to edge, 0.14f to edge.copy(alpha = 0f), 0.86f to edge.copy(alpha = 0f), 1f to edge),
        topLeft = Offset(0f, top),
        size = Size(size.width, bottom - top)
    )
}

private fun DrawScope.contactShadow(shadow: Color, floor: Float, caseWidth: Float, dark: Boolean, strength: Float) {
    val w = size.width
    val depth = 9.dp.toPx()
    scale(1f, depth * 2f / w, pivot = Offset(w / 2f, floor)) {
        drawCircle(
            Brush.radialGradient(
                0f to shadow.copy(alpha = (if (dark) 0.55f else 0.16f) * strength),
                1f to Color.Transparent,
                center = Offset(w / 2f, floor),
                radius = w / 2f
            ),
            radius = w / 2f,
            center = Offset(w / 2f, floor)
        )
    }
    val half = caseWidth * 0.56f
    scale(1f, depth * 1.4f / half, pivot = Offset(w / 2f, floor)) {
        drawCircle(
            Brush.radialGradient(
                0f to shadow.copy(alpha = (if (dark) 0.85f else 0.28f) * strength),
                1f to Color.Transparent,
                center = Offset(w / 2f, floor),
                radius = half
            ),
            radius = half,
            center = Offset(w / 2f, floor)
        )
    }
}

/**
 * The consoles on the one-screen strip's plate, the app folder's disc beside it. The strip scrolls one console at a
 * time with a glimpse of the next.
 */
@Composable
internal fun ShelfRayons(
    backdrop: Backdrop,
    consoles: List<ConsoleCount>,
    total: Int,
    favorites: Int,
    order: List<String>,
    selected: LibraryTab,
    onSelect: (LibraryTab) -> Unit,
    onApps: () -> Unit,
    appsEnabled: Boolean,
    appsShown: Boolean,
    apps: AppTabs?,
    onRomm: (() -> Unit)?,
    modifier: Modifier = Modifier,
    viewport: Dp = RAYON_VIEWPORT,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ConsoleStripTabs(
            backdrop = backdrop,
            consoles = consoles,
            total = total,
            favorites = favorites,
            order = order,
            selected = selected,
            onSelect = onSelect,
            modifier = Modifier.widthIn(max = viewport),
            peek = RAYON_PEEK,
            away = appsShown,
            apps = apps,
            onRomm = onRomm,
        )
        Spacer(Modifier.width(6.dp))
        AppsButton(enabled = appsEnabled, shown = appsShown, onClick = onApps, strip = false)
    }
}

/**
 * The apps' shelf, beside the consoles': a pad stop, unlike the shelves that LB and RB step through. While the apps
 * are [shown] it is the open shelf, an ink disc with its dots in the strip's floor, and pressing it goes back to the games.
 */
@Composable
internal fun AppsButton(enabled: Boolean, shown: Boolean, onClick: () -> Unit, strip: Boolean = true) {
    val label = stringResource(R.string.panel_apps)
    val ink = MaterialTheme.colorScheme.onSurface
    val floor = stripFloor()
    val open = androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, eu.emufii.app.ui.beat(200), label = "apps-open")
    val inset = with(androidx.compose.ui.platform.LocalDensity.current) { FLOOR_INSET.toPx() }
    Box(
        Modifier
            .size(eu.emufii.app.ui.theme.TouchTarget)
            .stripPlate(StripDisc)
            .drawBehind {
                if (open.value > 0f) drawOutline(StripDisc.createOutline(size, layoutDirection, this), ink.copy(alpha = open.value))
            }
            .semantics {
                contentDescription = label
                selected = shown
            }
            // The strip drops into the row's band, level with the grown case's top: seen whole, the button was not
            // above the row, and Up from the carousel found nothing.
            .skyTap(CircleShape, enabled = enabled, navBounds = if (strip) ({ it.copy(bottom = it.top + inset) }) else null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { AppsGlyph { androidx.compose.ui.graphics.lerp(ink.copy(alpha = 0.85f), floor, open.value) } }
}

@Composable
private fun AppsGlyph(ink: () -> Color) {
    Spacer(
        Modifier.size(16.dp).drawBehind {
            val tint = ink()
            val r = 2.6.dp.toPx()
            val step = (size.width - r * 2) / 2f
            for (row in 0..2) for (col in 0..2) drawCircle(tint, r, Offset(r + col * step, r + row * step))
        }
    )
}

/**
 * The selected game's facts under its case, on the one-screen facts plate. Its line crossfades in place, centred, and
 * only the plate behind it eases to the next game's width, drawn and not laid out: resized by animateContentSize, the
 * label was measured again at every frame and its centred text crept sideways a pixel at a time under the clip.
 */
@Composable
internal fun ShelfLabel(rom: Rom?, friends: List<LibraryFriend>) {
    val moving = rememberAnimationsEnabled()
    val fill = factsFill()
    val rim = factsRim()
    val plate = remember { Animatable(0f) }
    val fade = rememberLineFade()
    var target by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(target, moving) {
        if (target <= 0f) return@LaunchedEffect
        // The row's own glide, critically damped at the same rate: the plate settles with the case it names.
        if (!moving || plate.value == 0f) plate.snapTo(target)
        else plate.animateTo(target, androidx.compose.animation.core.spring(1f, LABEL_GLIDE_OMEGA * LABEL_GLIDE_OMEGA))
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .padding(top = 4.dp)
                .fillMaxWidth()
                .height(FACTS_HEIGHT),
            contentAlignment = Alignment.Center
        ) {
            Spacer(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        val w = plate.value
                        if (w <= 0f) return@drawBehind
                        val at = Offset((size.width - w) / 2f, 0f)
                        val box = Size(w, size.height)
                        val corner = CornerRadius(size.height / 2f)
                        drawRoundRect(fill, at, box, corner)
                        if (rim.alpha > 0f) drawRoundRect(rim, at, box, corner, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                        drawLineSkeleton(at.x, w, fade)
                    }
            )
            val hair = with(androidx.compose.ui.platform.LocalDensity.current) { PLATE_HAIR.toPx() }
            SettledLine(
                rom,
                key = { it?.libraryKey },
                modifier = Modifier.widthIn(max = LABEL_WIDTH_MAX),
                onWidth = { if (it != target) target = it },
                ready = { plateSettled({ plate.value }, { target }, hair) },
                fade = fade,
            ) { shown ->
                Box(Modifier.height(FACTS_HEIGHT).padding(start = 12.dp, end = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (shown != null) CaptionLine(shown, friends, onArt = true)
                    else Text(stringResource(R.string.library_add_games), fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1)
                }
            }
        }
    }
}

/**
 * The pad's keys at the foot of the shelf: the games' while [games] is 1, the apps' while [apps] is, one fading for
 * the other in place. LB and RB are shown on the consoles' strip itself for the games.
 */
@Composable
internal fun ShelfHints(
    modifier: Modifier = Modifier,
    onYHint: (Rect) -> Unit = {},
    onAppsYHint: (Rect) -> Unit = {},
    games: () -> Float = { 1f },
    apps: (() -> Float)? = null,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Row(
            Modifier.graphicsLayer { alpha = games() },
            horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PanelHint("A", stringResource(R.string.library_play))
            PanelHint("Y", stringResource(R.string.library_hint_multi), Modifier.onGloballyPositioned { onYHint(it.boundsInRoot()) })
            PanelHint("Select", stringResource(R.string.lib_search))
        }
        if (apps != null) Row(
            Modifier.graphicsLayer { alpha = apps() },
            horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PanelHint("A", stringResource(R.string.panel_hint_open_top))
            PanelHint("Y", stringResource(R.string.library_hint_multi), Modifier.onGloballyPositioned { onAppsYHint(it.boundsInRoot()) })
            PanelHint("B", stringResource(R.string.apps_hint_games))
        }
    }
}

/** A key as the one-screen strip shows Y: an ink disc lettered in the strip's floor, its name in ink beside it. */
@Composable
internal fun PanelHint(key: String, label: String, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        KeyFace(key, HINT_DISC, ink, stripFloor(), 12.sp)
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1)
    }
}

private val NEUTRAL_LIGHT: Color get() = themeColor("library.shelf-room.neutral-light", 0xFFB9C3D6)
private const val TONE_MS = 900
private val RAYON_VIEWPORT = 420.dp
private val RAYON_PEEK = 44.dp
private val HINT_DISC = 24.dp
private val LABEL_WIDTH_MAX = 470.dp
/** Quicker than Shelf.kt's GLIDE_OMEGA: the line waits for the plate before it shows. */
private const val LABEL_GLIDE_OMEGA = 22f
private val PLATE_HAIR = 2.dp
