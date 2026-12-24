package eu.emufii.app.ui

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import eu.emufii.app.ui.screens.library.plateInk
import eu.emufii.app.ui.sky.LocalSky
import eu.emufii.app.ui.sky.oledInk
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Oled
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.ThemeRegistry
import eu.emufii.app.ui.theme.liftShadow
import eu.emufii.app.ui.theme.plateColors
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

/** The face of a plate nothing is blurred behind in its own window: lighter where the window itself blurs what lies behind it. */
internal val LocalBareFace = compositionLocalOf { FROST_FACE_BARE }

/** How a surface is frosted here: [pane] through the [frosting] under its ink at [face], or the ink alone where [pane] is null. */
class Frost(val pane: Backdrop?, val face: Float, internal val frosting: BackdropEffectScope.() -> Unit = NightFrosting)

/** Null where [surface] stays as it was: OLED's black plates, and a theme that lays its own picture on it. */
@Composable
fun frost(surface: String = SurfaceNames.CARD): Frost? {
    val night = LocalEmufiiDarkTheme.current || LocalEmufiiOledTheme.current
    if (oledInk() || ThemeRegistry.active.surfaces.resolve(surface, night) != null) return null
    val pane = LocalGlassPane.current
    return frostOver(pane, if (pane == null) LocalBareFace.current else FROST_FACE)
}

/** [pane] under a face of its own, for what the rail unfolds: its glass is worn on OLED and under a theme's picture too. */
@Composable
internal fun frostOver(pane: Backdrop?, face: Float): Frost =
    Frost(pane, face, if (LocalEmufiiDarkTheme.current) NightFrosting else DayFrosting)

/**
 * What the pane goes through: its colours deepened, so they are still there under the ink, and held toward the plate's
 * own side, so small grey type reads over a white cover, then the blur.
 */
internal fun BackdropEffectScope.frosting(night: Boolean, radius: Dp = FROST_BLUR) {
    colorControls(if (night) -FROST_HOLD else FROST_HOLD, 1f - 2f * FROST_HOLD, FROST_DEPTH)
    blur(radius.toPx())
}

private val NightFrosting: BackdropEffectScope.() -> Unit = { frosting(night = true) }
private val DayFrosting: BackdropEffectScope.() -> Unit = { frosting(night = false) }

/** The light a frosted edge catches, strongest along its top as the rail's; OLED's black plates wear their hairline. */
@Composable
internal fun rimBrush(strength: Float = 1f): Brush {
    val ink = MaterialTheme.colorScheme.onSurface
    val oled = oledInk()
    return remember(ink, oled, strength) {
        if (oled) SolidColor(Oled.hairline.copy(alpha = (Oled.hairline.alpha * strength).coerceAtMost(1f)))
        else Brush.verticalGradient(listOf(ink.copy(alpha = RIM_TOP * strength), ink.copy(alpha = RIM_FOOT * strength)))
    }
}

/** [rimBrush] for a plate that paints its own edge; null where a theme's picture is the plate. */
@Composable
internal fun rimBrush(frost: Frost?): Brush? = if (frost != null || oledInk()) rimBrush() else null

/** The rim inside a plate already cut to [shape]: the outer half of its stroke falls outside the cut. */
@Composable
internal fun Modifier.frostRim(shape: Shape): Modifier {
    val rim = rimBrush()
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val stroke = Stroke(2.dp.toPx())
        onDrawWithContent {
            drawContent()
            drawOutline(outline, rim, style = stroke)
        }
    }
}

/** The background of every panel, card, menu and prompt: [LocalGlassPane] frosted under [ink], cut to [shape]. */
@Composable
fun Modifier.glass(
    shape: Shape,
    ink: Color = plateInk(),
    lift: Dp = Lift.floating,
    surface: String = SurfaceNames.CARD,
): Modifier {
    val frost = frost(surface)
    if (frost != null) return frosted(frost, shape, ink, lift)
    val oled = oledInk()
    return this
        .liftShadow(shape, lift, LocalEmufiiDarkTheme.current, oled)
        .background(ink, shape)
        .themeSurface(surface, shape)
        .then(if (oled) Modifier.border(1.dp, Oled.hairline, shape) else Modifier)
        .clip(shape)
}

/** The face under the shadow of its [lift]. */
@Composable
fun Modifier.frosted(frost: Frost, shape: Shape, ink: Color, lift: Dp = 0.dp): Modifier =
    liftShadow(shape, lift, LocalEmufiiDarkTheme.current).frostFace(frost, shape, ink)

/**
 * The face under its [rim], for a plate that draws its own shadow. What follows it is cut to [shape]. The pane is taken
 * where the plate was last laid out: carried by a layer's translation instead, it reads [moved] to take it again.
 * With no pane an ink already see-through keeps its own strength.
 */
@Composable
fun Modifier.frostFace(frost: Frost, shape: Shape, ink: Color, moved: (() -> Float)? = null, rim: Boolean = true): Modifier {
    val face = ink.copy(alpha = if (frost.pane == null) minOf(ink.alpha, frost.face) else frost.face)
    val plate = if (frost.pane == null) clip(shape).background(face) else drawBackdrop(
        backdrop = frost.pane,
        shape = { shape },
        effects = frost.frosting,
        highlight = null,
        shadow = null,
        onDrawSurface = {
            moved?.invoke()
            drawRect(face)
        }
    )
    return if (rim) plate.frostRim(shape) else plate
}

/** The pane alone, for a plate that paints its own face and rim over it in a layer already cut to its outline. */
fun Modifier.frostPane(frost: Frost?, shape: () -> Shape = { RectangleShape }): Modifier {
    val pane = frost?.pane ?: return this
    return drawBackdrop(backdrop = pane, shape = shape, effects = frost.frosting, highlight = null, shadow = null)
}

@Composable
fun Modifier.glass(
    backdrop: Backdrop,
    shape: Shape,
    dark: Boolean,
    lift: Dp = 6.dp,
    exported: LayerBackdrop? = null
): Modifier {
    val oled = LocalEmufiiOledTheme.current && dark
    val face = plateColors(dark, oled).first().copy(alpha = FROST_FACE)
    return this
        .liftShadow(shape, lift, dark, oled)
        .drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            exportedBackdrop = exported,
            effects = if (dark) NightFrosting else DayFrosting,
            highlight = null,
            shadow = null,
            onDrawSurface = { drawRect(face) }
        )
        .frostRim(shape)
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
        val blur = with(LocalDensity.current) { FROST_BLUR.toPx() }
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

/** The rail's tint, a little stronger where it is lightest: a panel carries small type, the rail only its glyphs. */
const val FROST_FACE = 0.7f

/** Over a window's own blur, which holds none of the light behind it back. */
const val FROST_FACE_WINDOW = 0.8f

/** With nothing blurred behind it, what lies under a plate shows sharp through it: it wears more ink. */
const val FROST_FACE_BARE = 0.9f

private val FROST_BLUR = 14.dp
private const val FROST_DEPTH = 1.5f
private const val FROST_HOLD = 0.1f
private const val RIM_TOP = 0.22f
private const val RIM_FOOT = 0.07f
