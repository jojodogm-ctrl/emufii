package eu.emufii.app.ui.sky

import androidx.compose.ui.util.lerp
import eu.emufii.app.ui.theme.themeColor

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.theme.Coral
import eu.emufii.app.ui.theme.Day
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.SkyInk
import eu.emufii.app.ui.theme.SurfaceNames
import eu.emufii.app.ui.theme.SurfacePage
import eu.emufii.app.ui.theme.themeSurfacePaint
import eu.emufii.app.ui.theme.Teal
import eu.emufii.app.ui.theme.Violet
import kotlin.math.roundToInt

/** True under the shell's sky: a page's own backdrop then stays transparent instead of painting a second one. */
val LocalSkyBehind = staticCompositionLocalOf { false }

/**
 * The desktop's `SkyBackdrop.ts` and `sky.css` without its stars: nebula, the cover drawn into 72 by 44 pixels and
 * stretched, the horizon under the library.
 */
@Composable
fun SkyBackdrop(
    modifier: Modifier = Modifier,
    tint: SkyTint? = LocalSky.current?.tint,
    artAlpha: Float = LocalSky.current?.artAlpha ?: 1f,
    horizon: Float? = LocalSky.current?.horizon,
    dark: Boolean = LocalEmufiiDarkTheme.current,
    oled: Boolean = LocalEmufiiOledTheme.current,
    animated: Boolean = true,
    /** False on the rear panel: its sky keeps the planet and the tint, never the cover's wash. */
    cover: Boolean = true,
    tintMs: Int = TINT_MS,
) {
    val night = dark || oled
    val moving = animated && rememberAnimationsEnabled()
    val memory = if (cover) TintMemory.top else TintMemory.panel
    val nebula = rememberNebula(tint?.primary, tint?.secondary, memory, tintMs)
    // The horizon's own colours are turned, not the cover's: mixed with the violet afterwards, a turn crossed grey.
    val rimGlow = rememberFade(tint?.primary?.let { horizonGlow(it, night) }, memory, 2)
    val rimTop = rememberFade(tint?.primary?.let { horizonTop(it) }, memory, 3)
    val masks = remember { HorizonMasks() }
    val wash by animateFloatAsState(artAlpha, tween(ART_MS), label = "sky-art")
    val wide = animateFloatAsState(if (LocalSky.current?.artWide == true) 1f else 0f, tween(ART_MS), label = "sky-art-wide")
    val shownState = animateFloatAsState(if (horizon != null) 1f else 0f, tween(HORIZON_FADE_MS), label = "horizon-in")
    val shown by shownState
    // Read in composition only as on or off: the fade's own frames stay in the layer.
    val horizonOn by remember { derivedStateOf { shownState.value > 0f } }
    val lift by animateFloatAsState(if (horizon != null) 0f else 1f, tween(HORIZON_RISE_MS, easing = Rail), label = "horizon-rise")
    val lastHorizon = remember { floatArrayOf(Float.NaN) }
    if (horizon != null) lastHorizon[0] = horizon
    val top by animateFloatAsState(horizon ?: lastHorizon[0].takeIf { !it.isNaN() } ?: 0f, tween(HORIZON_MOVE_MS, easing = Rail), label = "horizon-top")
    val paints = remember { SkyPaints() }
    val picture = themeSurfacePaint(if (cover) SurfacePage.current else SurfaceNames.PANEL, night)

    if (cover && LocalSky.current?.covered == true) {
        // A page that asked for the flat floor still wears its picture; under the library's art, which hides it whole, it is not drawn.
        val worn = picture?.takeIf { SurfacePage.current != SurfaceNames.PAGE_LIBRARY }
        Box(
            modifier.background(if (oled) Color.Black else if (night) Night.floorLow else Day.floor)
                .then(if (worn != null) Modifier.drawBehind { worn.draw(this) } else Modifier)
        )
        return
    }
    Box(modifier.clipToBounds()) {
        // Each layer is kept as a texture: the window is redrawn on every frame the cursor flows, and these
        // full-screen gradients redrawn with it cost the two screens their frame budget.
        if (nebula.fading) Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            val (a, b) = nebula.from
            drawNebula(paints, night, oled, a, b)
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = nebula.t.value; compositingStrategy = CompositingStrategy.Offscreen }) {
            val (a, b) = nebula.to
            drawNebula(paints, night, oled, a, b)
        }
        if (cover && picture == null) SkyArtFade(tint, alpha = { wash * if (night) ART_NIGHT else ART_DAY }, wide = { wide.value }, moving = moving)
        if (horizonOn) {
            Canvas(Modifier.fillMaxSize().graphicsLayer {
                alpha = shown
                translationY = lift * size.height * HORIZON_DROP
                compositingStrategy = CompositingStrategy.Offscreen
            }) {
                drawHorizon(top.dp(this), rimGlow, rimTop, night, masks)
            }
        }
        if (picture != null) {
            // Over the planet, whose floor is opaque: under it, the lower half of the library's picture was the floor's colour.
            Spacer(Modifier.fillMaxSize().drawBehind { picture.draw(this) })
            if (cover) SkyArtFade(tint, alpha = { wash * if (night) ART_NIGHT else ART_DAY }, wide = { wide.value }, moving = moving)
        }
    }
}

private fun Float.dp(scope: DrawScope): Float = this * scope.density

/** The colour each sky last showed: rebuilt (the panel's, under every menu) it carries on from there, never from black. */
private object TintMemory {
    val top = arrayOfNulls<Color>(4)
    val panel = arrayOfNulls<Color>(4)
}

/** The cover's wash behind the settings' glass; none on OLED's black, nor over the picture a theme hangs there. */
@Composable
internal fun settingsWash(): Float {
    val oled = LocalEmufiiOledTheme.current
    return if (oled || themeSurfacePaint(SurfaceNames.PAGE_SETTINGS, LocalEmufiiDarkTheme.current) != null) 0f else SETTINGS_WASH
}

/** The shared sky already belongs to the library while the settings panels fade out. */
@Composable
internal fun SettingsExitBackdrop(modifier: Modifier = Modifier) {
    val oled = LocalEmufiiOledTheme.current
    val night = LocalEmufiiDarkTheme.current || oled
    val picture = themeSurfacePaint(SurfaceNames.PAGE_SETTINGS, night)
    val paints = remember { SkyPaints() }
    val tint = remember { TintMemory.top.copyOf() }
    val art = LocalSky.current?.tint
    val wash = settingsWash()
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawNebula(paints, night, oled, tint[0] ?: Color.Transparent, tint[1] ?: Color.Transparent)
            picture?.draw(this)
        }
        if (wash > 0f) SkyArtFade(art, alpha = { wash * if (night) ART_NIGHT else ART_DAY }, wide = { 1f }, moving = false)
    }
}

/**
 * The nebula's two colours, the old pair and the new: each pair is drawn once into a layer and the change is the new
 * layer's opacity. Redrawn in the changing colours, the full-screen gradients took both screens' budget at every step.
 */
private class Nebula(start: Pair<Color, Color>) {
    var from by mutableStateOf(start)
    var to by mutableStateOf(start)
    val t = Animatable(1f)
    val fading by derivedStateOf { t.value < 1f }
}

/** A cover whose colour is not known yet keeps the last one rather than dipping to black on the way. */
@Composable
private fun rememberNebula(a: Color?, b: Color?, memory: Array<Color?>, ms: Int): Nebula {
    val goal = (a ?: memory[0] ?: Color.Transparent) to (b ?: memory[1] ?: Color.Transparent)
    val nebula = remember { Nebula((memory[0] ?: goal.first) to (memory[1] ?: goal.second)) }
    LaunchedEffect(goal) {
        val shown = nebula.t.value
        nebula.from = dissolve(nebula.from.first, nebula.to.first, shown) to dissolve(nebula.from.second, nebula.to.second, shown)
        nebula.to = goal
        nebula.t.snapTo(0f)
        nebula.t.animateTo(1f, tween(ms, easing = TintEase)) {
            memory[0] = dissolve(nebula.from.first, goal.first, value)
            memory[1] = dissolve(nebula.from.second, goal.second, value)
        }
    }
    return nebula
}

/** Two colours and how far the second has come, read when drawn: the horizon dissolves, it never sweeps hues. */
private class Fade(start: Color) {
    var from by mutableStateOf(start)
    var to by mutableStateOf(start)
    val t = Animatable(1f)
    fun now() = dissolve(from, to, t.value)
}

@Composable
private fun rememberFade(target: Color?, memory: Array<Color?>, slot: Int): Fade {
    val goal = target ?: memory[slot] ?: Color.Transparent
    val fade = remember { Fade(memory[slot] ?: goal) }
    LaunchedEffect(goal) {
        memory[slot] = goal
        if (goal == fade.to) return@LaunchedEffect
        // Retargeted halfway, it leaves from the colour on screen.
        fade.from = fade.now()
        fade.to = goal
        fade.t.snapTo(0f)
        fade.t.animateTo(1f, tween(HORIZON_FADE_IN_MS, easing = TintEase))
    }
    return fade
}

private fun horizonGlow(tint: Color, night: Boolean): Color =
    if (night) mix(tint, 0.40f, HorizonViolet.copy(alpha = 0.45f)) else HorizonViolet.copy(alpha = 0.30f)

private fun horizonTop(tint: Color): Color = mix(tint, 0.22f, HorizonViolet.copy(alpha = 0.2f))

private val HorizonViolet: Color get() = themeColor("sky.backdrop.horizon-violet", 0xFF6B72E0)

/** Paints with dithering on: Compose's own leaves 8-bit bands across a dark gradient this wide. */
private class SkyPaints {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
}

/** `.sky` and `.sky-nebula`: the first gradient listed in CSS is the one on top, so they are drawn in reverse. */
private fun DrawScope.drawNebula(paints: SkyPaints, night: Boolean, oled: Boolean, a: Color, b: Color) {
    drawIntoCanvas { canvas ->
        val c = canvas.nativeCanvas
        val w = size.width
        val h = size.height
        val p = paints.fill
        p.shader = null
        if (!night) {
            p.color = Day.floor.toArgb()
            c.drawRect(0f, 0f, w, h, p)
            for (g in eu.emufii.app.ui.theme.ThemeRegistry.active.backdrop.day) glow(c, p, w, h, g.x, g.y, g.rx, g.ry, glowColor(g, a, b, null))
            return
        }
        p.color = (if (oled) Color.Black else Night.floorLow).toArgb()
        c.drawRect(0f, 0f, w, h, p)
        val k = if (oled) OLED_NEBULA else 1f
        p.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(SkyInk.nightTop.copy(alpha = k).toArgb(), Night.floorLow.copy(alpha = k).toArgb(), Night.floorLow.copy(alpha = k).toArgb()),
            floatArrayOf(0f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
        for (g in eu.emufii.app.ui.theme.ThemeRegistry.active.backdrop.night) glow(c, p, w, h, g.x, g.y, g.rx, g.ry, glowColor(g, a, b, k))
    }
}

/** A glow's colour: its source at its alpha, a cover's own alpha kept, and the OLED dimming [k] at night. */
private fun glowColor(g: eu.emufii.app.ui.theme.Glow, a: Color, b: Color, k: Float?): Color {
    val base = when (g.source) {
        eu.emufii.app.ui.theme.GlowSource.CoverA -> a
        eu.emufii.app.ui.theme.GlowSource.CoverB -> b
        eu.emufii.app.ui.theme.GlowSource.Play -> Teal.bright
        eu.emufii.app.ui.theme.GlowSource.Social -> Coral.bright
        eu.emufii.app.ui.theme.GlowSource.Depth -> themeColor("sky.backdrop.depth", 0xFF6B72E0)
    }
    val cover = g.source == eu.emufii.app.ui.theme.GlowSource.CoverA || g.source == eu.emufii.app.ui.theme.GlowSource.CoverB
    val alpha = when {
        cover && k != null -> base.alpha * g.alpha * k
        cover -> base.alpha * g.alpha
        k != null -> g.alpha * k
        else -> g.alpha
    }
    return base.copy(alpha = alpha)
}

/** `radial-gradient(rx% ry% at x% y%, color, transparent 70%)`: an ellipse sized on the box, fading out at 70 %. */
private fun glow(c: android.graphics.Canvas, p: Paint, w: Float, h: Float, x: Float, y: Float, rx: Float, ry: Float, color: Color) {
    if (color.alpha <= 0.002f) return
    val cx = w * x
    val cy = h * y
    val radius = w * rx
    p.shader = RadialGradient(
        0f, 0f, radius,
        intArrayOf(color.toArgb(), color.copy(alpha = 0f).toArgb()),
        floatArrayOf(0f, 0.7f),
        Shader.TileMode.CLAMP
    ).apply {
        setLocalMatrix(Matrix().apply {
            setScale(1f, (h * ry) / radius)
            postTranslate(cx, cy)
        })
    }
    c.drawRect(0f, 0f, w, h, p)
    p.shader = null
}

private class SkyArtLayer(val tint: SkyTint, initial: Float) {
    val opacity = Animatable(initial)
}

@Composable
private fun SkyArtFade(tint: SkyTint?, alpha: () -> Float, wide: () -> Float, moving: Boolean) {
    val layers = remember { mutableStateListOf<SkyArtLayer>().apply { tint?.let { add(SkyArtLayer(it, 1f)) } } }
    LaunchedEffect(tint) {
        if (tint != null && layers.none { it.tint == tint }) layers.add(SkyArtLayer(tint, 0f))
    }
    for (layer in layers) key(layer) {
        val selected = layer.tint == tint
        LaunchedEffect(selected) {
            layer.opacity.animateTo(if (selected) 1f else 0f, tween(ART_MS))
            // Each full-screen texture expires on its own, even while the next games keep arriving.
            if (!selected) layers.remove(layer)
        }
        ArtSlot(layer.tint, alpha = { alpha() * layer.opacity.value }, wide = wide, moving = moving)
    }
}

/** `.sky-art`: 82 % wide, 92 % tall, overhanging the top right; the cover's colour beneath, masked to an oval. */
@Composable
private fun ArtSlot(tint: SkyTint, alpha: () -> Float, wide: () -> Float, moving: Boolean) {
    val grow = remember { Animatable(if (moving) ART_START_SCALE else 1f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(ART_SETTLE_MS, easing = Glide)) }
    Canvas(
        Modifier.fillMaxSize().graphicsLayer {
            this.alpha = alpha()
            val s = grow.value
            scaleX = s
            scaleY = s
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.63f, 0.40f)
            compositingStrategy = CompositingStrategy.Offscreen
        }
    ) {
        val spread = wide()
        val left = size.width * lerp(0.22f, -0.16f, spread)
        val top = size.height * lerp(-0.06f, -0.2f, spread)
        val w = size.width * lerp(0.82f, 1.32f, spread)
        val h = size.height * lerp(0.92f, 1.4f, spread)
        val cx = left + w * 0.72f
        val cy = top + h * 0.32f
        val r = w * 0.6f
        withTransform({ scale(1f, (h / 44f) / (w / 72f), pivot = Offset(cx, cy)) }) {
            drawCircle(
                Brush.radialGradient(listOf(tint.primary, tint.primary.copy(alpha = 0f)), center = Offset(cx, cy), radius = r),
                radius = r,
                center = Offset(cx, cy)
            )
        }
        tint.art?.let { art ->
            drawImage(
                art,
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                alpha = ART_IMAGE_ALPHA,
                filterQuality = FilterQuality.Low
            )
        }
        if (spread >= 1f) return@Canvas
        val mx = left + w * 0.62f
        val my = top + h * 0.40f
        val mr = w * 0.60f
        withTransform({ scale(1f, (h * 0.62f) / mr, pivot = Offset(mx, my)) }) {
            drawRect(
                Brush.radialGradient(
                    0f to Color.Black,
                    0.30f to Color.Black,
                    0.78f to Color.Black.copy(alpha = spread),
                    center = Offset(mx, my),
                    radius = mr
                ),
                topLeft = Offset(-size.width, -size.height * 4f),
                size = Size(size.width * 3f, size.height * 9f),
                blendMode = BlendMode.DstIn
            )
        }
    }
}

/**
 * The glow's shape in white, built once per size: as sixty filled ovals a frame it dropped the panel's frames
 * all through a change of colour. Tinted at draw time, so a change costs two bitmap draws.
 */
private class HorizonMasks {
    private var key: List<Any>? = null
    var glow: ImageBitmap? = null
        private set
    var crown: ImageBitmap? = null
        private set

    fun at(w: Int, h: Int, top: Float, night: Boolean, density: Float) {
        val k = listOf(w, h, top.roundToInt(), night, density)
        if (k == key || w <= 0 || h <= 0) return
        key = k
        val oval = RectF(-0.3f * w, top, 1.3f * w, top + 2.6f * w)
        val planet = android.graphics.Path().apply { addOval(oval, android.graphics.Path.Direction.CW) }
        val reach = (if (night) 60f else 50f) * density
        val lift = (if (night) 16f else 14f) * density
        val spread = (if (night) 12f else 14f) * density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

        val outer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(outer).apply {
            clipOutPath(planet)
            // A blurred box-shadow as nested ovals one dp apart: fewer, and they read as contour lines.
            val steps = (reach / density).toInt().coerceAtLeast(8)
            paint.color = android.graphics.Color.WHITE
            paint.alpha = (255 * (1.6f / steps)).roundToInt().coerceIn(1, 255)
            for (i in steps downTo 1) {
                val d = lift - spread + reach * i / steps
                drawOval(RectF(oval.left - d, oval.top - d, oval.right + d, oval.bottom + d), paint)
            }
        }
        glow = outer.sealed()

        val inner = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(inner).apply {
            clipPath(planet)
            val rx = oval.width() * 0.40f
            val ry = oval.height() * 0.024f
            paint.alpha = 255
            paint.shader = RadialGradient(0f, 0f, rx, intArrayOf(android.graphics.Color.WHITE, 0), null, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(1f, ry / rx)
                    postTranslate(w / 2f, top)
                })
            }
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            paint.shader = null
        }
        crown = inner.sealed()
    }
}

/**
 * Moved into graphics memory once, where nothing has to send it again. HWUI uploads a mutable bitmap each time a
 * layer drawing it is re-recorded, 5 MB a frame for the horizon; and with the GPU cache filled by the sky's layers,
 * an immutable one was evicted and sent again as well, the panel's two masks on every frame of a change of colour.
 */
internal fun Bitmap.sealed(): ImageBitmap =
    (copy(Bitmap.Config.HARDWARE, false) ?: copy(Bitmap.Config.ARGB_8888, false)).also { recycle() }.asImageBitmap()

/** One draw in the mixed colour: the new one laid over the old left a fifth of the old showing until the last frame. */
private fun DrawScope.fadeIn(mask: ImageBitmap, fade: Fade) {
    drawImage(mask, colorFilter = ColorFilter.tint(fade.now(), BlendMode.SrcIn))
}

/** What a crossfade of two layers of one shape shows: the premultiplied mix, no detour round the hue wheel. */
internal fun dissolve(a: Color, b: Color, t: Float): Color {
    if (t <= 0f) return a
    if (t >= 1f) return b
    val alpha = a.alpha + (b.alpha - a.alpha) * t
    if (alpha <= 0f) return Color.Transparent
    fun ch(x: Float, y: Float) = ((x * a.alpha * (1f - t) + y * b.alpha * t) / alpha).coerceIn(0f, 1f)
    return Color(ch(a.red, b.red), ch(a.green, b.green), ch(a.blue, b.blue), alpha)
}

/**
 * `.sky-horizon`: the edge of a planet 160 % of the window wide, its top at [top] px. A 1 px rim lit violet,
 * a glow rising off it in the cover's colour, a faint band under the rim fading to the floor.
 */
private fun DrawScope.drawHorizon(top: Float, glow: Fade, crown: Fade, night: Boolean, masks: HorizonMasks) {
    val w = size.width
    val oval = Rect(-0.3f * w, top, 1.3f * w, top + 2.6f * w)
    val shape = Path().apply { addOval(oval) }
    val violet = HorizonViolet
    val rim = if (night) themeColor("sky.backdrop.floor-rim-night", 0x808C92F0) else violet.copy(alpha = 0.35f)
    // Built once with the edge at a fixed height and slid to [top]: rebuilt at each top, a page rising into place
    // remade two full-screen bitmaps every frame, 40 ms each on the Thor.
    val anchor = MASK_ANCHOR * density
    masks.at(size.width.roundToInt(), size.height.roundToInt(), anchor, night, density)

    translate(top = top - anchor) { masks.glow?.let { fadeIn(it, glow) } }
    clipPath(shape, ClipOp.Difference) {
        drawOval(rim, topLeft = Offset(oval.left, oval.top - density), size = oval.size, style = Stroke(density * 1.5f))
    }
    clipPath(shape) {
        val band = oval.height * 0.03f
        drawRect(
            Brush.verticalGradient(
                0f to (if (night) themeColor("sky.backdrop.floor-edge-night", 0xFF120E21) else themeColor("sky.backdrop.floor-edge-day", 0xFFE8E4EF)),
                1f to (if (night) Night.floorLow else Day.floorLow),
                startY = top,
                endY = top + band
            ),
            topLeft = Offset(0f, top),
            size = Size(w, oval.height)
        )
    }
    if (night) translate(top = top - anchor) { masks.crown?.let { fadeIn(it, crown) } }
}

/** `color-mix(in srgb, a share%, b)`, premultiplied as the browser mixes. */
private fun mix(a: Color, share: Float, b: Color): Color {
    val alpha = a.alpha * share + b.alpha * (1f - share)
    if (alpha <= 0f) return Color.Transparent
    fun ch(x: Float, y: Float) = ((x * a.alpha * share + y * b.alpha * (1f - share)) / alpha).coerceIn(0f, 1f)
    return Color(ch(a.red, b.red), ch(a.green, b.green), ch(a.blue, b.blue), alpha)
}

/** `--ease-glide` and `--rail-ease`. */
private val Glide = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
private val Rail = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** Symmetric: the default curve did most of a colour change in its first fifth, which read as a cut. */
private val TintEase = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

// OLED is black: the nebula and its glows at half strength kept a violet sky that read as the dark theme.
private const val OLED_NEBULA = 0f
private const val SETTINGS_WASH = 1.6f
private const val ART_NIGHT = 0.5f
private const val ART_DAY = 0.22f
private const val ART_IMAGE_ALPHA = 0.95f
private const val ART_START_SCALE = 1.06f
private const val ART_SETTLE_MS = 1600
private const val TINT_MS = 1200
/** The rear panel's halo: the bottom screen has nothing else moving to carry the change. */
const val PANEL_TINT_MS = 1800
private const val ART_MS = 1100
private const val HORIZON_FADE_MS = 700
private const val HORIZON_FADE_IN_MS = 900
private const val HORIZON_RISE_MS = 900
private const val HORIZON_MOVE_MS = 600
private const val HORIZON_DROP = 0.18f
/** In dp: where the masks are drawn the edge, high enough that the glow above it fits in the bitmap. */
private const val MASK_ANCHOR = 96f
