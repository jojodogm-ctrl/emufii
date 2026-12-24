package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.theme.themeColor

import androidx.compose.foundation.background
import android.content.Context
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.key
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import eu.emufii.app.ui.sky.LocalSky
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import coil3.BitmapImage
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.request.crossfade
import eu.emufii.app.artwork.GameArt
import coil3.request.transformations
import coil3.size.Size
import coil3.size.pxOrElse
import coil3.transform.Transformation
import eu.emufii.app.artwork.rememberHeroArt
import eu.emufii.app.artwork.rememberLogoArt
import eu.emufii.app.artwork.rememberTileArt
import eu.emufii.app.library.Rom
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.settings.LogoMotion
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.theme.Day
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The selected game's artwork filling the stage, crossfading on a new game and drifting slowly (Ken Burns).
 * [floorFrom] is where, as a share of the height, the art is gone and the sky holds the carousel.
 * No hero art yet: the cover itself, blown up and blurred, so the stage is never empty. An [app] has its icon for one.
 */
@Composable
/** [softDp]: the hero itself softened by a blur of that radius, baked like the wash, for text read over it. */
internal fun HeroBackdrop(rom: Rom?, modifier: Modifier = Modifier, floorFrom: Float = 0.55f, softDp: Float = 0f, melt: Boolean = false, meltHeight: Dp = Dp.Unspecified, trimBorders: Boolean = false, adding: Boolean = false, app: LauncherApp? = null, still: Boolean = false, onShown: () -> Unit = {}, onHero: () -> Unit = {}) {
    val hero by rememberHeroArt(rom)
    val placement = eu.emufii.app.artwork.rememberLogoPlacement(rom)
    if (rom == null && app == null && !adding) {
        Box(modifier)
        return
    }
    val cover = rom?.let { rememberTileArt(it).value.model } ?: app?.pixels
    // The hero falls back to the cover itself: a square box art cropped to a wide stage is blurred into a wash.
    val shown: Pair<Any?, Boolean> = (hero ?: cover) to (hero == null || hero == cover)
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val atmosphere = Atmosphere.get(LocalContext.current)
    val shade by atmosphere.shade.collectAsStateWithLifecycle()
    val vignette by atmosphere.vignette.collectAsStateWithLifecycle()
    val k = shade.strength
    val floor = when {
        oled -> Color.Black
        dark -> Night.floorLow
        else -> Day.floor
    }
    // The shade follows the logo from one game's place to the next over the art's own fade: moved at once, its light
    // veil left a third of the stage and fell on another in a single frame, a jolt at the start of every fade.
    val shadeMove = if (rememberAnimationsEnabled()) tween<Float>(CROSSFADE_MS, easing = FastOutSlowInEasing) else androidx.compose.animation.core.snap()
    val shadeX = androidx.compose.animation.core.animateFloatAsState(SHADE_X[placement.column], shadeMove, label = "hero-shade-x")
    val shadeY = androidx.compose.animation.core.animateFloatAsState(SHADE_Y[placement.row], shadeMove, label = "hero-shade-y")
    Box(modifier) {
        // The art holds the stage above [floorFrom] and melts into the floor at its foot, where the carousel sits.
        val stage = floorFrom.coerceIn(0.2f, 1f)
        // [melt]: the art turns see-through towards its foot instead of darkening into a floor colour, so the room
        // drawn under it shows through with no line where the art stops. [meltHeight]: drawn for a stage that tall,
        // standing on this one's foot: a taller window's extra height stays opaque art.
        val melted = if (melt) Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(
                        0.55f to Color.Black, 0.74f to Color.Black.copy(alpha = 0.82f), 0.88f to Color.Black.copy(alpha = 0.42f),
                        0.96f to Color.Black.copy(alpha = 0.12f), 1f to Color.Transparent,
                        startY = if (meltHeight.isSpecified) size.height - meltHeight.toPx() else 0f, endY = size.height,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            } else Modifier
        Box(Modifier.fillMaxWidth().fillMaxHeight(stage).clipToBounds().then(melted)) {
        HeroLayers(shown, cover, rom?.libraryKey ?: app?.key ?: ADD_KEY, softDp, ownLayer = !melt, fullStage = floorFrom >= 1f,
            trimBorders = trimBorders, still = still, onShown = onShown, onHero = onHero)
        if (!melt && stage < 1f) Box(
            Modifier.fillMaxSize().drawWithCache {
                val foot = Brush.verticalGradient(
                    0.45f to Color.Transparent,
                    0.75f to floor.copy(alpha = (0.85f * k).coerceIn(0.3f, 1f)),
                    0.92f to floor,
                    startY = 0f,
                    endY = size.height,
                )
                onDrawBehind { drawRect(foot) }
            }
        )
        }
        val fullStage = !melt && stage == 1f
        Box(
            Modifier
                .fillMaxSize()
                .then(if (fullStage) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen } else Modifier)
                .drawWithCache {
                    val foot = if (fullStage) Brush.verticalGradient(
                        0.7f to Color.Transparent,
                        1f to floor.copy(alpha = (0.6f * k).coerceAtMost(1f)),
                        startY = 0f,
                        endY = size.height,
                    ) else null
                    val header = Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.45f), 0.2f to Color.Transparent, startY = 0f, endY = size.height,
                    )
                    val logo = Brush.radialGradient(
                        listOf(floor.copy(alpha = (0.32f * k).coerceAtMost(1f)), Color.Transparent),
                        center = Offset(size.width * shadeX.value, size.height * floorFrom.coerceAtMost(1f) * shadeY.value),
                        radius = size.minDimension * 0.6f,
                    )
                    val edge = if (vignette.alpha > 0f) Brush.radialGradient(
                        0.55f to Color.Transparent,
                        1f to Color.Black.copy(alpha = vignette.alpha),
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = size.maxDimension * 0.62f,
                    ) else null
                    onDrawBehind {
                        foot?.let { drawRect(it) }
                        drawRect(header)
                        drawRect(logo)
                        edge?.let { drawRect(it) }
                    }
                }
        )
    }
}

private class HeroLayer(val model: Any?, val blurred: Boolean, from: Float, val game: Any?, framing: ContentScale? = null) {
    fun matches(next: Any?, wash: Boolean, nextGame: Any?) =
        model == next && blurred == wash && (game == ADD_KEY) == (nextGame == ADD_KEY)

    /** Its share of the stage when the running mix began; the newest layer's share is the mix itself. */
    var from by androidx.compose.runtime.mutableFloatStateOf(from)

    /** Kept for the layer's life: a wash asked again at a resized stage's size went blank while it was decoded. */
    var request: ImageRequest? = null
    var framing by mutableStateOf(framing)
    var drawn by mutableStateOf(false)
    var coverage by mutableStateOf<Float?>(null)
}

/**
 * The art as layers summed by shares adding up to one, each frame of a change the old picture blended into the new:
 * laid over the old art, the see-through washed cover showed it through, then let it go a beat later. A picture
 * joins once decoded, so no change starts on an empty layer that fills in halfway.
 */
@Composable
private fun HeroLayers(target: Pair<Any?, Boolean>, cover: Any?, game: Any?, softDp: Float, ownLayer: Boolean,
    fullStage: Boolean, trimBorders: Boolean, still: Boolean, onShown: () -> Unit, onHero: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val moving = rememberAnimationsEnabled()
    val layers = remember { androidx.compose.runtime.mutableStateListOf(HeroLayer(target.first, target.second, 1f, game)) }
    var mix by remember { mutableStateOf(Animatable(1f)) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val sized = area != IntSize.Zero
    fun show(model: Any?, blurred: Boolean, framing: ContentScale? = null) {
        val top = layers.last()
        if (top.matches(model, blurred, game)) {
            top.framing = framing
            return
        }
        val m = mix.value
        layers.forEachIndexed { i, layer -> layer.from = if (i == layers.lastIndex) m else layer.from * (1f - m) }
        layers.removeAll { it.from < 0.002f }
        val shown = HeroLayer(model, blurred, 0f, game, framing)
        if (model != null && sized) shown.request = heroArtRequest(context, model, blurred, softDp, density, area)
        layers += shown
        mix = Animatable(if (moving) 0f else 1f)
    }
    val clock = mix
    LaunchedEffect(clock, moving) {
        if (clock.value < 1f) {
            if (moving) clock.animateTo(1f, tween(CROSSFADE_MS, easing = FastOutSlowInEasing)) else clock.snapTo(1f)
        }
        if (mix === clock && layers.size > 1) {
            val top = layers.last()
            layers.removeAll { it !== top }
        }
    }
    LaunchedEffect(target, game == ADD_KEY, sized, trimBorders) {
        val top = layers.last()
        val (model, blurred) = target
        val trim = trimBorders && !blurred
        val waitingForFraming = trim && top.framing == null && sized && model != null
        if (top.matches(model, blurred, game) && !waitingForFraming) return@LaunchedEffect
        if (model == null || !sized) return@LaunchedEffect show(model, blurred)
        val loader = coil3.SingletonImageLoader.get(context)
        val request = heroArtRequest(context, model, blurred, softDp, density, area)
        suspend fun showTarget(result: ImageResult) {
            val framing = if (trim) BannerFraming.read(loader, result) else ContentScale.Crop
            show(model, blurred, framing)
        }
        var result = loader.execute(request)
        if (result is SuccessResult || blurred || cover == null) {
            showTarget(result)
            return@LaunchedEffect
        }
        // A hero that cannot be read leaves the washed cover, never an empty stage; a new hero of the game already
        // shown (the index changed it) leaves the old one up while it comes.
        if (top.game != game || top.model == null || top.blurred) {
            loader.execute(heroArtRequest(context, cover, true, softDp, density, area))
            show(cover, true)
        }
        // Out of reach for now (the network comes back a few seconds after the device wakes): asked again until it comes.
        var wait = HERO_RETRY_MS
        while (passing(result)) {
            kotlinx.coroutines.delay(wait)
            wait = (wait * 2).coerceAtMost(HERO_RETRY_MAX_MS)
            result = loader.execute(request)
        }
        if (result is SuccessResult) showTarget(result)
    }
    val sky = LocalSky.current
    val covered = fullStage && layers.all { it.game == ADD_KEY || (it.drawn && !it.blurred) }
    DisposableEffect(sky, covered) {
        sky?.covered = covered
        onDispose { sky?.covered = false }
    }
    val blended = layers.size > 1
    // With uniform coverage each layer can leave exactly the old picture's share visible underneath it.
    val coverageAbove = if (blended && (1..layers.lastIndex).all { layers[it].coverage != null }) {
        FloatArray(layers.size).also { above ->
            for (i in layers.lastIndex - 1 downTo 1) {
                above[i - 1] = above[i] + layers[i].from * checkNotNull(layers[i].coverage)
            }
        }
    } else null
    val additive = blended && coverageAbove == null
    val incomingCoverage = layers.last().coverage ?: 0f
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { area = it; HeroArea.size = it }
            // Summed into a layer of their own, then laid on what is under the stage; the melt is already one.
            .graphicsLayer { compositingStrategy = if (additive && ownLayer) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    ) {
        layers.forEachIndexed { i, layer ->
            key(layer) {
                val last = i == layers.lastIndex
                val from = layer.from
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val m = clock.value
                            alpha = when {
                                last -> m
                                coverageAbove == null -> from * (1f - m)
                                else -> heroLayerAlpha(from, coverageAbove[i], incomingCoverage, m)
                            }
                            blendMode = if (additive) BlendMode.Plus else BlendMode.SrcOver
                            compositingStrategy = if (!additive && layer.game != ADD_KEY) CompositingStrategy.ModulateAlpha else CompositingStrategy.Auto
                        }
                ) {
                    val model = layer.model
                    val framing = if (trimBorders && !layer.blurred) layer.framing else ContentScale.Crop
                    if (layer.game == ADD_KEY) AddStageBackdrop()
                    else if (model != null && sized && framing != null) KenBurns(
                        layer.request ?: heroArtRequest(context, model, layer.blurred, softDp, density, area).also { layer.request = it },
                        model, layer.blurred, framing, still, onDrawn = { coverage ->
                            layer.coverage = coverage
                            layer.drawn = true
                            onShown()
                            if (!layer.blurred) onHero()
                        },
                    )
                }
            }
        }
    }
}

internal fun heroLayerAlpha(from: Float, coverageAbove: Float, incomingCoverage: Float, mix: Float): Float {
    val remaining = (1f - mix) * (1f - coverageAbove) + mix * (1f - incomingCoverage)
    return if (remaining > 0f) (from * (1f - mix) / remaining).coerceIn(0f, 1f) else 0f
}

private const val DRIFT_IDLE_MS = 350L

/** The stage's size, for decoding a washed cover ahead at the size the stage asks for. */
internal object HeroArea {
    @Volatile
    var size = IntSize.Zero
}

/** The request the stage draws [model] with: decoded ahead with this same one, the stage finds the bitmap in memory. */
private fun heroArtRequest(context: Context, model: Any, blurred: Boolean, softDp: Float, density: Float, area: IntSize): ImageRequest =
    if (blurred) {
        val wash = Wash(BLUR_RADIUS_DP * density, area)
        ImageRequest.Builder(context).data(model)
            .size(wash.decodeSize(area.width), wash.decodeSize(area.height))
            .scale(coil3.size.Scale.FILL)
            .precision(coil3.size.Precision.INEXACT)
            .memoryCacheKey("wash|$model|${area.width}x${area.height}|${BLUR_RADIUS_DP * density}")
            .transformations(wash).crossfade(false).build()
    }
    // Its own key: the plain hero's would hand the washed bitmap to the unwashed stage.
    else GameArt.heroRequest(context, model).newBuilder().apply {
        if (softDp > 0f) memoryCacheKey(null as String?).transformations(Wash(softDp * density))
    }.crossfade(false).build()

/**
 * What the stage shows: [entry] once its hero, its logo and the sky's wash are decoded, so the art, the logo, the
 * room's light and the sky all turn on the same frame, with nothing left to load halfway through. Held at most
 * [STAGE_READY_MS]: past that the game shows as it comes.
 */
@Composable
internal fun rememberStaged(entry: ShelfEntry?, ready: Boolean, dual: Boolean): ShelfEntry? {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    var staged by remember { mutableStateOf(entry) }
    LaunchedEffect(entry, ready, dual) {
        if (!ready || staged == entry) return@LaunchedEffect
        withTimeoutOrNull(STAGE_READY_MS) {
            entry?.rom?.let { prepareStage(context, it, density, trimBorders = dual) }
            entry?.app?.let { app ->
                withContext(Dispatchers.IO) {
                    if (HeroArea.size != IntSize.Zero) coil3.SingletonImageLoader.get(context).execute(heroArtRequest(context, app.pixels, true, 0f, density, HeroArea.size))
                }
            }
            // Decode during the glide, but leave the GPU to the panel until the row settles.
            if (dual) androidx.compose.runtime.snapshotFlow { CaseZoom.row?.scrolling?.invoke() != true }.first { it }
        }
        staged = entry
    }
    return staged
}

private suspend fun prepareStage(context: Context, rom: Rom, density: Float, trimBorders: Boolean) = withContext(Dispatchers.IO) {
    val loader = coil3.SingletonImageLoader.get(context)
    val cover = eu.emufii.app.artwork.knownTileArt(rom.uri)?.model ?: rom.iconFile
    val hero = GameArt.knownArt(context, rom, hero = true)
    val area = HeroArea.size
    launch {
        val blurred = hero == null || hero == cover
        val model = hero ?: cover ?: return@launch
        if (blurred && area == IntSize.Zero) return@launch
        val result = loader.execute(heroArtRequest(context, model, blurred, 0f, density, area))
        if (trimBorders && !blurred) BannerFraming.read(loader, result)
    }
    launch { GameArt.knownArt(context, rom, hero = false)?.let { loader.execute(GameArt.logoRequest(context, it)) } }
    launch { cover?.let { eu.emufii.app.ui.sky.SkyArt.load(context, it) } }
}

@Composable
private fun KenBurns(request: ImageRequest, model: Any, blurred: Boolean, framing: ContentScale, still: Boolean, onDrawn: (Float?) -> Unit) {
    val moving = rememberAnimationsEnabled()
    val drift = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val held = still || eu.emufii.app.ui.MotionHold.held || CaseZoom.up || ShelfFinger.down
    val clock = eu.emufii.app.ui.rememberSlowClock()
    LaunchedEffect(model, moving, held) {
        if (!moving || held) return@LaunchedEffect
        // The art moves under 5 px a second, under half a pixel a step on the slow clock the cursor's glow and the
        // lamps already redraw the screen on: on frames of its own, 30 a second, it alone kept the top screen at 30 fps.
        var phase = drift.floatValue
        var rising = true
        var last = Double.NaN
        androidx.compose.runtime.snapshotFlow { clock.value }.collect { now ->
            val browsing = android.os.SystemClock.uptimeMillis() - eu.emufii.app.ui.nav.Nav.lastInputAt < DRIFT_IDLE_MS
            if (!last.isNaN() && !browsing && CaseZoom.row?.scrolling?.invoke() != true) {
                // The clock stops while the screen sleeps and wakes with the whole gap: taken as one step, it threw
                // the phase far past its bounds and the art woke blown up, shrinking back for seconds.
                val step = ((now - last).coerceAtMost(KEN_BURNS_GAP_MS) / KEN_BURNS_MS).toFloat()
                phase += if (rising) step else -step
                if (phase >= 1f) { phase = 2f - phase; rising = false }
                if (phase <= 0f) { phase = -phase; rising = true }
                drift.floatValue = phase
            }
            last = now
        }
    }
    val opacity = if (blurred) 0.55f else 1f
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = framing,
        filterQuality = FilterQuality.High,
        alpha = opacity,
        placeholder = ColorPainter(Color.Transparent),
        error = ColorPainter(Color.Transparent),
        onSuccess = { state ->
            onDrawn(opacity.takeIf { (state.result.image as? BitmapImage)?.bitmap?.hasAlpha() == false })
        },
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val d = drift.floatValue
                val s = (if (blurred) 1.25f else 1.04f) + 0.06f * d
                scaleX = s
                scaleY = s
                translationX = (d - 0.5f) * size.width * 0.02f
                translationY = (0.5f - d) * size.height * 0.015f
            }
    )
}

/**
 * The blur baked once, small, for the GPU to stretch back. As a RenderEffect under the drift's moving layer it was
 * redone over the whole screen on every frame, with two full-screen texture uploads each time on the Thor.
 */
private class Wash(radiusPx: Float, private val stage: IntSize? = null) : Transformation() {
    // What RenderEffect.createBlurEffect turns a radius into.
    private val sigma = 0.57735f * radiusPx + 0.5f

    override val cacheKey = "hero-wash-$sigma-$stage"

    fun decodeSize(px: Int): Int = ceil(px * (WASH_SIGMA_PX / sigma).coerceAtMost(1f)).toInt().coerceAtLeast(1)

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        // Cropped to fill: one source pixel spans this many laid-out ones.
        val width = stage?.width ?: size.width.pxOrElse { input.width }
        val height = stage?.height ?: size.height.pxOrElse { input.height }
        val fill = max(width.toFloat() / input.width, height.toFloat() / input.height)
        val sourceSigma = sigma / fill
        val down = (sourceSigma / WASH_SIGMA_PX).coerceAtLeast(1f)
        var small = input
        while (small.width / 2f >= input.width / down && small.height > 2) {
            small = Bitmap.createScaledBitmap(small, small.width / 2, small.height / 2, true)
        }
        val w = max(1, (input.width / down).roundToInt())
        val h = max(1, (input.height / down).roundToInt())
        if (small.width != w || small.height != h) small = Bitmap.createScaledBitmap(small, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        blur(pixels, w, h, sourceSigma * w / input.width)
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).apply { setHasAlpha(input.hasAlpha()) }
    }
}

/** Separable gaussian, edges clamped as Compose's BlurEffect clamps them. */
private fun blur(pixels: IntArray, w: Int, h: Int, sigma: Float) {
    if (sigma < 0.3f) return
    val r = ceil(sigma * 3f).toInt()
    val kernel = FloatArray(2 * r + 1) { exp(-((it - r) * (it - r)) / (2f * sigma * sigma)) }
    val total = kernel.sum()
    for (i in kernel.indices) kernel[i] /= total
    val pass = IntArray(pixels.size)
    fun run(from: IntArray, to: IntArray, length: Int, lines: Int, stride: Int, lineStride: Int) {
        for (line in 0 until lines) for (i in 0 until length) {
            var a = 0f; var red = 0f; var green = 0f; var blue = 0f
            for (k in -r..r) {
                val c = from[line * lineStride + (i + k).coerceIn(0, length - 1) * stride]
                val f = kernel[k + r]
                a += (c ushr 24) * f
                red += (c shr 16 and 0xFF) * f
                green += (c shr 8 and 0xFF) * f
                blue += (c and 0xFF) * f
            }
            to[line * lineStride + i * stride] = (a.roundToInt() shl 24) or (red.roundToInt() shl 16) or (green.roundToInt() shl 8) or blue.roundToInt()
        }
    }
    run(pixels, pass, w, h, 1, w)
    run(pass, pixels, h, w, w, 1)
}

/**
 * The title as the game's own logo, centred on the art; until one exists (or if none does), and for an [app], the title
 * set in Figtree Black, large, with a soft shadow so it reads on any art.
 */
@Composable
internal fun HeroLogo(
    rom: Rom?,
    maxWidth: Dp,
    maxHeight: Dp,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    placement: eu.emufii.app.artwork.LogoPlacement = eu.emufii.app.artwork.LogoPlacement.CENTRE,
    place: ((eu.emufii.app.artwork.LogoPlacement) -> Modifier)? = null,
    adding: Boolean = false,
    app: LauncherApp? = null,
    onShown: () -> Unit = {},
) {
    if (rom == null && app == null && !adding) return
    val logo by rememberLogoArt(rom)
    val context = LocalContext.current
    val atmosphere = Atmosphere.get(context)
    val size by atmosphere.logoSize.collectAsStateWithLifecycle()
    val preference by atmosphere.logoMotion.collectAsStateWithLifecycle()
    val motion = if (rememberAnimationsEnabled()) preference else LogoMotion.NONE
    val boxWidth = maxWidth
    val boxHeight = maxHeight
    val letters = fontSize
    var failed by remember(logo) { mutableStateOf(false) }
    val wanted = (rom?.libraryKey ?: app?.key ?: ADD_KEY) to (logo?.takeIf { !failed })
    // The next logo is decoded before it replaces this one: switched at once, its fade ran over an empty image.
    var key by remember { mutableStateOf(wanted) }
    LaunchedEffect(wanted) {
        val model = wanted.second
        if (model != null && key != wanted &&
            coil3.SingletonImageLoader.get(context).execute(eu.emufii.app.artwork.GameArt.logoRequest(context, model)) is coil3.request.ErrorResult
        ) {
            failed = true
            return@LaunchedEffect
        }
        key = wanted
    }
    AnimatedContent(
        targetState = key,
        transitionSpec = {
            val arrive = tween<Float>(LOGO_IN_MS, delayMillis = LOGO_WAIT_MS, easing = androidx.compose.animation.core.LinearOutSlowInEasing)
            when (motion) {
                LogoMotion.FADE -> fadeIn(arrive)
                LogoMotion.RISE -> fadeIn(arrive) + slideInVertically(tween(LOGO_IN_MS, delayMillis = LOGO_WAIT_MS)) { it / 6 }
                LogoMotion.ZOOM -> fadeIn(arrive) + scaleIn(tween(LOGO_IN_MS, delayMillis = LOGO_WAIT_MS), initialScale = 0.86f)
                LogoMotion.NONE -> fadeIn(tween(0))
            } togetherWith fadeOut(tween(if (motion == LogoMotion.NONE) 0 else LOGO_OUT_MS)) using (if (place != null) null else SizeTransform())
        },
        contentAlignment = placement.alignment(),
        label = "hero-logo",
        modifier = modifier
    ) { (uri, model) ->
        // Each logo keeps the place it was shown at: given the next game's, the one fading out leapt there first.
        val held = remember { arrayOf(placement) }
        if (uri == wanted.first) held[0] = placement
        val source = remember { arrayOf(rom) }
        if (uri == rom?.libraryKey) source[0] = rom
        val game = source[0]
        val name = remember { arrayOf(app?.label) }
        if (uri == app?.key) name[0] = app?.label
        val placement = held[0]
        val alignment = placement.alignment()
        val maxWidth = boxWidth * size.scale * placement.scale
        val maxHeight = boxHeight * size.scale * placement.scale
        val fontSize = letters * size.scale * placement.scale
        BoxWithConstraints(
            (if (place != null) place(placement) else Modifier).sizeIn(maxWidth = maxWidth, maxHeight = maxHeight),
            contentAlignment = alignment
        ) {
            if (uri == ADD_KEY) AddStageTitle(maxHeight)
            else if (model != null) {
                AsyncImage(
                    model = eu.emufii.app.artwork.GameArt.logoRequest(context, model),
                    contentDescription = game?.displayName,
                    contentScale = ContentScale.Fit,
                    alignment = alignment,
                    filterQuality = FilterQuality.High,
                    onError = { if (uri == wanted.first && model == wanted.second) failed = true },
                    onSuccess = { onShown() },
                    modifier = Modifier.size(maxWidth, maxHeight)
                )
            }
            // Letters only for a game known to have no logo, or whose logo failed: never while one is on its way.
            val title = name[0] ?: game?.takeIf { model == null && (failed || GameArt.hasNoLogo(context, it)) }?.artworkTitle
            if (uri != ADD_KEY && title != null) {
                val style = androidx.compose.material3.LocalTextStyle.current.merge(
                    fontSize = fontSize,
                    lineHeight = 1.02.em,
                    letterSpacing = (-0.03).em,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 4f), 24f),
                    textAlign = when (placement.column) {
                        0 -> TextAlign.Start
                        2 -> TextAlign.End
                        else -> TextAlign.Center
                    },
                )
                Text(
                    title,
                    style = style.copy(fontSize = fontSize * wordFit(title, style, this.maxWidth - 16.dp)),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
    }
}

/** How much smaller [title] is set for its longest word to hold on a line: broken, it left its last letter alone on the next. */
@Composable
private fun wordFit(title: String, style: TextStyle, room: Dp): Float {
    val measurer = rememberTextMeasurer()
    val px = with(LocalDensity.current) { room.toPx() }
    return remember(title, style, px) {
        val longest = title.split(' ').maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
        // A size does not scale to the pixel: right at the edge the word still broke.
        if (longest <= px) 1f else 0.98f * px / longest
    }
}

internal fun eu.emufii.app.artwork.LogoPlacement.alignment(): Alignment = androidx.compose.ui.BiasAlignment(x, y)

private val SHADE_X = floatArrayOf(0.26f, 0.5f, 0.74f)
private val SHADE_Y = floatArrayOf(0.26f, 0.48f, 0.7f)
private const val CROSSFADE_MS = 560
private const val STAGE_READY_MS = 600L
/** A failure worth asking again: no network, or a server that answered for the moment only. */
private fun passing(result: coil3.request.ImageResult): Boolean = when (val e = (result as? coil3.request.ErrorResult)?.throwable) {
    is java.io.IOException -> true
    is coil3.network.HttpException -> e.response.code.let { it >= 500 || it == 408 || it == 429 }
    else -> false
}

private const val HERO_RETRY_MS = 2_000L
private const val HERO_RETRY_MAX_MS = 30_000L
private const val BLUR_RADIUS_DP = 28f
/** The blur's sigma once shrunk: wide enough that the stretch back shows no pixel. */
private const val WASH_SIGMA_PX = 3f
private const val KEN_BURNS_MS = 22_000
private const val KEN_BURNS_GAP_MS = 100.0
private const val LOGO_IN_MS = 320

/** The old logo is half gone before the next one starts: both at full strength read as one smeared title. */
private const val LOGO_WAIT_MS = 60
private const val LOGO_OUT_MS = 180


/**
 * The art behind the whole window: the page sits right of the rail, so the stage is laid out at the window's size
 * and moved back to its origin; the rail and the status bar float over it.
 */
@Composable
internal fun WindowBleed(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val origin = remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    // Read in the layout, where a resize lays it out again: the view's own size was still the last window's while the
    // page was measured, and the art kept it, short of the new window's edges.
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { origin.value = it.positionInRoot() }
    ) {
        Box(
            Modifier.layout { measurable, constraints ->
                val w = window.containerSize.width.takeIf { it > 0 } ?: constraints.maxWidth
                val h = window.containerSize.height.takeIf { it > 0 } ?: constraints.maxHeight
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val at = origin.value
                    placeable.place(-at.x.roundToIntSafe(), -at.y.roundToIntSafe())
                }
            }
        ) { content() }
    }
}

private fun Float.roundToIntSafe(): Int = if (isNaN()) 0 else kotlin.math.round(this).toInt()

/**
 * A stage over the top screen's art, for what the panel is doing: its veil covers the whole window, under the rail
 * too, where a veil laid out in the page stopped a gap short of the rail. What stands on it is set light whatever the
 * theme: it always stands on the dark veil, and the day's ink read as dark grey on it. [inner] pads the content
 * inside the page's own room.
 */
@Composable
internal fun StageVeil(
    alpha: Float,
    inner: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    onVeil: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        WindowBleed { Box(Modifier.fillMaxSize().background(PopupTokens.veilInk.copy(alpha = alpha))) }
        // On a plate of its own, the content keeps the theme's ink: it reads on the plate, not on the veil.
        if (!onVeil) Box(
            Modifier.fillMaxSize().padding(eu.emufii.app.ui.sky.LocalShellPadding.current).then(inner),
            contentAlignment = contentAlignment,
            content = content,
        ) else androidx.compose.runtime.CompositionLocalProvider(LocalEmufiiDarkTheme provides true) {
            androidx.compose.material3.MaterialTheme(
                colorScheme = androidx.compose.material3.MaterialTheme.colorScheme.copy(
                    onSurface = eu.emufii.app.ui.theme.InkDarkText,
                    onBackground = eu.emufii.app.ui.theme.InkDarkText,
                    onSurfaceVariant = STAGE_MUTED,
                )
            ) {
                Box(
                    Modifier.fillMaxSize().padding(eu.emufii.app.ui.sky.LocalShellPadding.current).then(inner),
                    contentAlignment = contentAlignment,
                    content = content,
                )
            }
        }
    }
}

/** The night's muted ink, lifted: over a veil on bright art it sank into the picture. */
private val STAGE_MUTED: Color get() = themeColor("library.hero.muted", 0xFFC4BDD3)
