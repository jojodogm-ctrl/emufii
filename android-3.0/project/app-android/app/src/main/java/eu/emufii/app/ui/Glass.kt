package eu.emufii.app.ui

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.sky.LocalSky
import eu.emufii.app.ui.sky.oledInk
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.Oled
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.ThemeRegistry
import eu.emufii.app.ui.theme.liftShadow
import eu.emufii.app.ui.theme.themeSurface

/**
 * The recorded layer a surface composed here frosts. Never one the surface is itself drawn into, nor another
 * window's: a layer drawn inside its own recording has no end. Null where none reaches; the face is then worn alone.
 */
val LocalGlassPane = compositionLocalOf<Backdrop?> { null }

/** The sky with the pages over it. Only for what is drawn over the pages ([OverAll], the notices): never inside one. */
val LocalOverPane = compositionLocalOf<Backdrop?> { null }

/** True on a frosted surface: a plate laid there is a light tint with its hairline, never a second blur. */
val LocalOnGlass = compositionLocalOf { false }

/** The least ink of a plate nothing is blurred behind in its own window: less where the window itself blurs what lies behind it. */
internal val LocalBareFace = compositionLocalOf { FROST_FACE_BARE }

/**
 * What wears the glass: a menu carries small type, a block of the page lets the picture through between its cases, the
 * rail and the status box are docked to the screen's edge.
 */
enum class FrostKind { Menu, Block, Rail, Status }

/** The ink a frosted plate wears over its pane, from its [top] to its [foot]. */
@Immutable
data class FrostFace(val top: Color, val foot: Color) {
    /** Over a plate lying from [from] to [to], in the pixels of what draws it. */
    fun brush(from: Float = 0f, to: Float = Float.POSITIVE_INFINITY): Brush = Brush.verticalGradient(listOf(top, foot), startY = from, endY = to)

    internal fun atLeast(alpha: Float) = FrostFace(top.copy(alpha = maxOf(top.alpha, alpha)), foot.copy(alpha = maxOf(foot.alpha, alpha)))
}

/** The edge a plate catches the light with: a [hairline] all round and a brighter [light] along its top. */
@Immutable
data class Rim(val hairline: Color, val light: Color)

/** How a surface is frosted here: [pane] through the [frosting] under its [face], or the face alone where [pane] is null. */
class Frost internal constructor(val pane: Backdrop?, val face: FrostFace, val rim: Rim, internal val frosting: Frosting) {
    /** For what is too small, or too many on a page, to blur anything. */
    internal fun bare() = Frost(null, face.atLeast(FROST_FACE_BARE), rim, frosting)

    /** Over a picture that is soft already: its colours go through the glass, and nothing is blurred twice. */
    internal fun still() = Frost(pane, face, rim, frosting.copy(radius = 0.dp))
}

/** Null where [surface] stays as it was: OLED's black plates, and a theme that lays its own picture on it. */
@Composable
fun frost(surface: String = SurfaceNames.CARD, kind: FrostKind = FrostKind.Menu): Frost? {
    val night = LocalEmufiiDarkTheme.current || LocalEmufiiOledTheme.current
    if (oledInk() || ThemeRegistry.active.surfaces.resolve(surface, night) != null) return null
    return frostOver(LocalGlassPane.current, kind)
}

/** [pane] frosted whatever the theme: the rail and what it unfolds wear their glass on OLED and under a theme's picture too. */
@Composable
internal fun frostOver(pane: Backdrop?, kind: FrostKind): Frost {
    val face = frostInk(kind)
    val radius = if (kind == FrostKind.Menu || kind == FrostKind.Block) MENU_BLUR else EDGE_BLUR
    return Frost(pane, if (pane == null) face.atLeast(LocalBareFace.current) else face, rim(), Frosting(LocalEmufiiDarkTheme.current, radius))
}

@Composable
private fun frostInk(kind: FrostKind): FrostFace {
    if (oledInk()) return OledFace
    if (LocalEmufiiDarkTheme.current) {
        val ink = Night.label
        return remember(ink) { FrostFace(ink.lit(NIGHT_TOP).copy(alpha = 0.50f), ink.lit(NIGHT_FOOT).copy(alpha = 0.58f)) }
    }
    return when (kind) {
        FrostKind.Menu -> DayMenu
        FrostKind.Block -> DayBlock
        FrostKind.Rail -> DayRail
        FrostKind.Status -> DayStatus
    }
}

/** A theme's plate ink, as light as frost makes it. */
private fun Color.lit(k: Float) = Color((red * k).coerceAtMost(1f), (green * k).coerceAtMost(1f), (blue * k).coerceAtMost(1f))

/** By value, so a plate composed again keeps the effect it already has. */
internal data class Frosting(val night: Boolean, val radius: Dp) : (BackdropEffectScope) -> Unit {
    override fun invoke(scope: BackdropEffectScope) = scope.frosting(night, radius)
}

/**
 * What the pane goes through: its colours deepened and brought down by night, washed lighter by day, so the small type
 * over them reads whatever cover they come from, then the blur.
 */
private fun BackdropEffectScope.frosting(night: Boolean, radius: Dp) {
    if (night) colorControls(-NIGHT_HOLD, 1f - 2f * NIGHT_HOLD, NIGHT_DEPTH) else colorControls(DAY_HOLD, 1f - 2f * DAY_HOLD, DAY_DEPTH)
    if (radius > 0.dp) blur(radius.toPx())
}

@Composable
internal fun rim(): Rim = when {
    oledInk() -> Rim(Oled.hairline, Color.Transparent)
    LocalEmufiiDarkTheme.current -> NightRim
    else -> DayRim
}

/** [rim] for a plate that paints its own edge; null where a theme's picture is the plate. */
@Composable
internal fun rim(frost: Frost?): Rim? = frost?.rim ?: if (oledInk()) rim() else null

/** In a plate already cut to [outline]: the outer half of each line falls outside the cut. */
internal fun DrawScope.drawRim(rim: Rim, outline: Outline) {
    val top = outline.bounds.top
    if (rim.light.alpha > 0f) drawOutline(
        outline, Brush.verticalGradient(listOf(rim.light, rim.light.copy(alpha = 0f)), startY = top, endY = top + RIM_FALL.toPx()),
        style = Stroke(RIM_LIGHT.toPx()),
    )
    drawOutline(outline, rim.hairline, style = Stroke(RIM_LINE.toPx()))
}

/** [drawRim] over what the plate holds. */
internal fun Modifier.frostRim(rim: Rim, shape: Shape): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawWithContent {
        drawContent()
        drawRim(rim, outline)
    }
}

/** The background of every panel, card, menu and prompt: [LocalGlassPane] frosted, cut to [shape]. */
@Composable
fun Modifier.glass(shape: Shape, lift: Dp = Lift.floating, surface: String = SurfaceNames.CARD, kind: FrostKind = FrostKind.Menu): Modifier {
    val frost = frost(surface, kind)
    val oled = oledInk()
    val lifted = liftShadow(shape, lift, LocalEmufiiDarkTheme.current, oled)
    if (frost != null) return lifted.frostFace(frost, shape)
    return lifted
        .background(plateInk(), shape)
        .themeSurface(surface, shape)
        .then(if (oled) Modifier.border(1.dp, Oled.hairline, shape) else Modifier)
        .clip(shape)
}

/**
 * The face under its [rim], for a plate that draws its own shadow. What follows it is cut to [shape]. The pane is taken
 * where the plate was last laid out: carried by a layer's translation instead, it reads [moved] to take it again.
 */
@Composable
fun Modifier.frostFace(frost: Frost, shape: Shape, moved: (() -> Float)? = null, rim: Boolean = true): Modifier {
    val face = remember(frost.face) { frost.face.brush() }
    // Cut outside the pane's layer, which keeps the outline it was first given when the shape changes at the same size.
    val plate = if (frost.pane == null) clip(shape).background(face) else clip(shape).drawBackdrop(
        backdrop = frost.pane,
        shape = { RectangleShape },
        effects = frost.frosting,
        highlight = null,
        shadow = null,
        onDrawSurface = {
            moved?.invoke()
            drawRect(face)
        }
    )
    return if (rim) plate.frostRim(frost.rim, shape) else plate
}

/** The pane alone, for a plate that paints its own face and rim over it in a layer already cut to its outline. */
fun Modifier.frostPane(frost: Frost?, shape: () -> Shape = { RectangleShape }): Modifier {
    val pane = frost?.pane ?: return this
    return drawBackdrop(backdrop = pane, shape = shape, effects = frost.frosting, highlight = null, shadow = null)
}

/** What is composed here frosts [pane] and lies on no glass yet: a layer over the pages, the root of a window. */
@Composable
fun GlassPane(pane: Backdrop? = LocalOverPane.current, bare: Float = FROST_FACE_BARE, content: @Composable () -> Unit) =
    CompositionLocalProvider(
        LocalGlassPane provides pane,
        LocalOnGlass provides false,
        LocalBareFace provides bare,
        LocalPagePane provides null,
        content = content
    )

/**
 * The root of a pop-up, which has no Window to blur with: where the device blurs across windows, its layout is told to
 * blur all that lies behind it, as far as [shown] has come, and its plates wear the frosted face over that.
 */
@Composable
fun PopupGlass(shown: () -> Float, content: @Composable () -> Unit) {
    val view = LocalView.current
    val windows = remember(view) { view.context.getSystemService(WindowManager::class.java) }
    val frosted = frost() != null
    val blurred = remember(windows, frosted) { frosted && windows.isCrossWindowBlurEnabled }
    if (blurred) {
        val blur = with(LocalDensity.current) { MENU_BLUR.toPx() }
        LaunchedEffect(view, blur) {
            snapshotFlow { (blur * shown().coerceIn(0f, 1f)).toInt() }.collect { radius ->
                val root = view.rootView
                val params = root.layoutParams as? WindowManager.LayoutParams
                if (params == null || !root.isAttachedToWindow) return@collect
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                params.blurBehindRadius = radius
                windows.updateViewLayout(root, params)
            }
        }
    }
    GlassPane(null, if (blurred) FROST_FACE_WINDOW else FROST_FACE_BARE, content)
}

/** A pane with [wall] behind it: a wallpaper on a surface of its own cuts a hole in what is recorded, down to the layer. */
@Composable
internal fun rememberWalledPane(wall: Color): LayerBackdrop = rememberLayerBackdrop {
    drawContent()
    drawRect(wall, blendMode = BlendMode.DstOver)
}

@Composable
fun OnGlass(content: @Composable () -> Unit) = CompositionLocalProvider(LocalOnGlass provides true, content = content)

@Stable
class PagePane {
    var art by mutableStateOf<Backdrop?>(null)
}

val LocalPagePane = staticCompositionLocalOf<PagePane?> { null }

/**
 * One page's plates: over [sky] with the picture the page has declared on it ([PageArt]); with none declared, over
 * [sky] alone unless the page hides it, where they would frost a sky no one sees.
 */
@Composable
fun PageGlass(sky: Backdrop?, hidden: Boolean = LocalSky.current?.covered == true, content: @Composable () -> Unit) {
    val page = remember { PagePane() }
    val art = page.art
    val pane = if (sky != null && art != null) rememberCombinedBackdrop(sky, art) else art ?: sky.takeUnless { hidden }
    CompositionLocalProvider(LocalPagePane provides page, LocalGlassPane provides pane, LocalOnGlass provides false, content = content)
}

/**
 * The picture this page paints over the sky, recorded as [backdrop]: what the page lays over it frosts that. Nothing
 * recorded in it may be a plate.
 */
@Composable
fun PageArt(backdrop: Backdrop) {
    val page = LocalPagePane.current ?: return
    DisposableEffect(page, backdrop) {
        page.art = backdrop
        onDispose { if (page.art === backdrop) page.art = null }
    }
}

/** Over a window's own blur, which holds none of the light behind it back. */
const val FROST_FACE_WINDOW = 0.8f

/** The same by day under a window's dim, which would grey the plate. */
const val FROST_FACE_DIMMED = 0.94f

/** With nothing blurred behind it, what lies under a plate shows sharp through it: it wears more ink. */
const val FROST_FACE_BARE = 0.9f

private val DayMenu = FrostFace(Color(0xFFF2F7FA).copy(alpha = 0.76f), Color(0xFFF9F8F6).copy(alpha = 0.90f))
private val DayBlock = FrostFace(Color(0xFFF6F8FA).copy(alpha = 0.30f), Color(0xFFF7F5F3).copy(alpha = 0.44f))
private val DayRail = FrostFace(Color(0xFFF0F6FA).copy(alpha = 0.74f), Color(0xFFF7F5F3).copy(alpha = 0.92f))
private val DayStatus = FrostFace(Color(0xFFF3F7FA).copy(alpha = 0.86f), Color(0xFFF3F7FA).copy(alpha = 0.86f))
private val OledFace = FrostFace(Color.Black.copy(alpha = 0.62f), Color.Black.copy(alpha = 0.74f))
private val DayRim = Rim(Color(0xFF605E6E).copy(alpha = 0.20f), Color.White.copy(alpha = 0.65f))
private val NightRim = Rim(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.20f))
private val RIM_LINE = 1.2.dp
private val RIM_LIGHT = 2.4.dp
private val RIM_FALL = 12.dp
private val MENU_BLUR = 18.dp
private val EDGE_BLUR = 13.dp
private const val NIGHT_TOP = 2.07f
private const val NIGHT_FOOT = 1.53f
private const val NIGHT_HOLD = 0.25f
private const val NIGHT_DEPTH = 1.5f
private const val DAY_HOLD = 0.1f
private const val DAY_DEPTH = 1.2f
