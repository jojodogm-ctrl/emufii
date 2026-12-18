package eu.emufii.app.ui.components

import eu.emufii.app.ui.theme.themeColor

import android.content.Context
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.tappableElementIgnoringVisibility
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import eu.emufii.app.artwork.PhysicalMediaArtwork
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.Ease
import eu.emufii.app.ui.MotionHold
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.dual.DualOverlay
import eu.emufii.app.ui.dual.LocalScreenMode
import eu.emufii.app.ui.dual.PanelStage
import eu.emufii.app.ui.screens.library.CaseZoom
import eu.emufii.app.ui.screens.library.isCardboardCase
import eu.emufii.app.ui.screens.library.onScreen
import eu.emufii.app.ui.dual.ScreenMode
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.liftShadow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The game's media stays at the foot of the session until it launches or returns to the carousel.
 */
object SessionCartridge {
    /** The foot of the top screen the session screen leaves free: this share of its height, centred, this share of its width. */
    const val BAND_HEIGHT = 0.30f
    const val BAND_WIDTH = 0.40f

    /** Observable: the planted media's visible height over the top screen's height; 0 while none stands planted. */
    var plantedHeightFraction by mutableFloatStateOf(0f)
        private set

    internal var ticket by mutableStateOf<CartridgeTicket?>(null)
        private set

    val connecting: Boolean get() = ticket?.link == Link.Pending

    /** [carousel]: the game is the one the library's carousel holds, whose case opens where it stands. */
    fun begin(rom: Rom, onCancel: () -> Unit, carousel: Boolean = false) {
        show(CartridgeTicket(rom, onCancel, carousel))
    }

    suspend fun playFromCarousel(rom: Rom): Boolean {
        val t = CartridgeTicket(rom, {}, carousel = true, openingOnly = true)
        show(t)
        return try {
            snapshotFlow { ticket !== t || t.landed || t.link == Link.Cancelled }.first { it }
            t.landed
        } finally {
            done(t)
        }
    }

    private fun show(t: CartridgeTicket) {
        plantedHeightFraction = 0f
        backdrop = false
        ticket = t
    }

    /**
     * Leaving: the session screen's foreground fades and the scrim comes down before the library is asked for, so
     * that it composes unseen. Returns at once when no media stands planted.
     */
    suspend fun departing() {
        val t = ticket ?: return
        if (t.pose != Pose.Planted || t.leaving) return
        t.departWanted = true
        withTimeoutOrNull(DEPART_WAIT_MS) { t.departed.await() }
    }

    internal var backdrop by mutableStateOf(false)
        private set

    /** The session screen's art has drawn: its blur is baked off the main thread and lands a moment after it composes. */
    fun backdropShown() {
        backdrop = true
    }

    /** Observable, read at draw time: how far the session screen's foreground has come in around the planted media. */
    val reveal: Float get() = ticket?.reveal?.value ?: 1f

    val active: Boolean get() = ticket?.let { it.link == Link.Pending && !it.leaving } == true

    /** The session is made: suspends until the media is planted, the moment the session screen may come in. */
    suspend fun landing() {
        val t = ticket ?: return
        if (t.link == Link.Pending) t.link = Link.Linked
        snapshotFlow { SessionCartridge.ticket !== t || t.landed || t.link != Link.Linked }.first { it }
    }

    fun failed() {
        ticket?.takeIf { it.link == Link.Pending }?.link = Link.Broken
    }

    fun cancelled() {
        ticket?.takeIf { it.link == Link.Pending }?.link = Link.Cancelled
    }

    fun route(inSession: Boolean) {
        val t = ticket ?: return
        if (inSession) {
            if (t.link == Link.Pending) t.link = Link.Linked
            if (!t.routed) t.anchorAtDeparture = CaseZoom.anchorEpoch
            t.routed = true
        } else if (t.routed) t.leaving = true
    }

    internal fun coverForLaunch(rom: Rom): (() -> Unit)? {
        val t = ticket?.takeIf { it.rom.libraryKey == rom.libraryKey && it.pose == Pose.Planted && !it.leaving }
            ?: return null
        t.coveredByLaunch = true
        return { t.coveredByLaunch = false }
    }

    internal fun planted(t: CartridgeTicket, fraction: Float) {
        if (ticket === t) plantedHeightFraction = fraction
    }

    internal fun done(t: CartridgeTicket) {
        if (ticket !== t) return
        ticket = null
        plantedHeightFraction = 0f
    }
}

internal enum class Link { Pending, Linked, Broken, Cancelled }

internal enum class Pose { Arriving, Planted, Leaving }

internal class CartArt(val image: ImageBitmap?, val cutout: Boolean, val aspect: Float, val displaySize: IntSize? = null)

internal class CartridgeTicket(val rom: Rom, val onCancel: () -> Unit, val carousel: Boolean, val openingOnly: Boolean = false) {
    var link by mutableStateOf(Link.Pending)
    var pose by mutableStateOf(Pose.Arriving)
    var routed by mutableStateOf(false)
    var leaving by mutableStateOf(false)
    var coveredByLaunch by mutableStateOf(false)
    var anchorAtDeparture = CaseZoom.anchorEpoch
    var holding by mutableStateOf(true)
    var veiled by mutableStateOf(true)
    var art by mutableStateOf<CartArt?>(null)
    var landed by mutableStateOf(false)
    var upperShown by mutableStateOf(false)
    var lowerShown by mutableStateOf(false)
    var handed by mutableStateOf<Handover?>(null)
    var pages by mutableStateOf<OpeningRun?>(null)
    var departWanted by mutableStateOf(false)
    val departed = kotlinx.coroutines.CompletableDeferred<Unit>()

    val disc = rom.console in DISC_CONSOLES
    val compactSlot = isCardboardCase(rom.console)
    /** The scale the media stands at in its slot: a cartridge is brought down on its way there, as the launch scene does. */
    var seat = 1f
    /** From the page's slot, sized for the scene's own cartridge, to one this cartridge's width. */
    val bayStretch = Animatable(0f)
    val x = Animatable(0.5f)
    val y = Animatable(BELOW)
    val scale = Animatable(RISE_SCALE)
    val scrim = Animatable(0f)
    val bay = Animatable(0f)
    val flare = Animatable(0f)
    val halo = Animatable(0f)
    val deep = Animatable(0f)
    val reveal = Animatable(1f)
}

/** Sizes in pixels; `y` counts the media's bottom edge above the screen's foot, in media heights. */
internal class CartGeometry(val w: Float, val h: Float, aspect: Float, displaySize: IntSize? = null) {
    private val exact = displaySize != null
    val cartH: Float
    val cartW: Float

    init {
        if (displaySize != null) {
            cartW = displaySize.width.toFloat()
            cartH = displaySize.height.toFloat()
        } else {
            val tall = h * HOVER_SHARE
            val wide = min(tall * aspect, w * SessionCartridge.BAND_WIDTH * 0.9f)
            cartW = wide
            cartH = wide / aspect
        }
    }

    val hoverScale = min(1f, min(h * HOVER_MAX / cartH, w * HOVER_WIDE / cartW))
    val bayWidth = min(cartW * 1.7f, w * SessionCartridge.BAND_WIDTH)

    fun cartCentreX(x: Float) = x * w

    fun slotScale(handed: Handover?): Float {
        if (exact && handed != null) return handed.slotScale
        val ds = CartGeometry(w, h, 33f / 35f)
        return min(1f, min(ds.cartH / cartH, w * SessionCartridge.BAND_WIDTH * 0.9f / cartW))
    }
}

/** Over the pages and the rail, under any launch's scene. */
@Composable
fun SessionCartridgeHost() {
    val t = SessionCartridge.ticket ?: return
    key(t) { CartridgeStage(t) }
}

@Composable
private fun CartridgeStage(t: CartridgeTicket) {
    val context = LocalContext.current
    val top = LocalView.current
    val motion = rememberAnimationsEnabled()
    val dual = LocalScreenMode.current == ScreenMode.Dual
    val dark = LocalEmufiiDarkTheme.current
    var box by remember { mutableStateOf(IntSize.Zero) }
    // A taskbar or a 3-button bar is drawn opaque at the foot: the media is planted on it, not under it.
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val foot by androidx.compose.runtime.rememberUpdatedState(
        WindowInsets.tappableElementIgnoringVisibility.getBottom(LocalDensity.current)
    )
    val art = t.art
    val geometry = remember(box, art, foot) {
        if (box.width == 0 || box.height <= foot) null
        else CartGeometry(box.width.toFloat(), (box.height - foot).toFloat(), art?.aspect ?: defaultAspect(t.rom.console), art?.displaySize)
    }
    val opening = remember(t) { physicalMediaWebViewAvailable && SettingsStore.get(context).boxOpening.value }
    val run = remember(t) {
        val kind = when {
            !t.carousel || !motion || !opening || t.rom.console !in STACKED_CONSOLES -> null
            dual && stackedLayout(top, PanelStage.view) != null -> OpeningKind.Stacked
            else -> OpeningKind.Single
        }
        kind?.let { OpeningRun(it, { t.giveUp() }, sound = PhysicalBootSound(context.applicationContext, t.rom.console)) }
            .also { t.pages = it }
    }
    LaunchedEffect(t) {
        try {
            snapshotFlow { box.width > 0 && box.height > 0 }.first { it }
            var shot: Handover? = null
            if (run != null) {
                MotionHold.held = true
                run.sound?.prepare()
                val stopped = { t.link == Link.Broken || t.link == Link.Cancelled }
                until(stopped) {
                    delay(OPTIONS_CLOSE_MS)
                    if (run.kind == OpeningKind.Single) eu.emufii.app.ui.nav.Nav.lifted = true
                    shot = run.play(context, top, t.rom, box, captureForReturn = !t.openingOnly) { upper, lower ->
                        t.upperShown = upper
                        t.lowerShown = lower
                    }
                }
                run.unzoom()
                if (run.kind == OpeningKind.Single) eu.emufii.app.ui.nav.Nav.lifted = false
                if (stopped()) return@LaunchedEffect
            }
            if (t.openingOnly) {
                t.landed = t.link == Link.Pending
                return@LaunchedEffect
            }
            // Built afresh on each call: the art handed over changes the media's size in the same frame, and the
            // remembered geometry still held the old one on that frame.
            val fresh = {
                val a = t.art
                CartGeometry(box.width.toFloat(), (box.height - foot).toFloat(), a?.aspect ?: defaultAspect(t.rom.console), a?.displaySize)
            }
            if (opening) t.direct(fresh, motion, context, run, top, shot) else t.plain(motion)
        } finally {
            if (t.openingOnly && t.landed) run?.sound?.finishAnimation() else run?.sound?.release()
            MotionHold.held = false
            if (run?.kind == OpeningKind.Single) eu.emufii.app.ui.nav.Nav.lifted = false
            run?.unzoom()
            t.pages?.unzoom()
            t.upperShown = false
            t.lowerShown = false
            SessionCartridge.done(t)
        }
    }
    val glow = remember { BayGlow() }
    Box(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        val g = geometry ?: return@Box
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = t.scrim.value * DIM }.background(Color.Black))
        if (opening && !t.openingOnly && !t.coveredByLaunch) {
            Canvas(Modifier.fillMaxSize()) {
                // A gradient of the halo's kind drawn all but transparent from the first frame: compiled on the hand-over's
                // frame, its shader held that frame 35 ms.
                if (t.handed == null) drawCircle(PRIMER, 2f, Offset(1f, 1f), alpha = 0.004f)
                drawHalo(t, g)
            }
            Cartridge(t, g, art, dark)
            Canvas(Modifier.fillMaxSize()) {
                drawBay(t, g, glow)
                drawFlare(t, g)
            }
        }
        t.pages?.let { pages -> if (t.upperShown) key(pages) { OpeningUpper(pages) } }
        if (t.holding) Guard(t)
    }
    if (dual && (t.veiled || t.lowerShown)) DualOverlay {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        // The panel's page darkens the library itself while it shows: the veil would darken it twice.
                        // Leaving, the page draws only the case: the veil stays under it and lifts before it goes.
                        alpha = if (t.lowerShown && t.pages?.lowerLive == true && t.pages?.back != true) 0f else
                            t.scrim.value * DIM + (1f - DIM) * PANEL_DEEP * t.deep.value
                    }
                    .background(Color.Black)
            )
            t.pages?.let { pages -> if (t.lowerShown) key(pages) { OpeningLower(pages) } }
        }
    }
}

private fun CartridgeTicket.giveUp() {
    if (link == Link.Pending) {
        link = Link.Cancelled
        onCancel()
    }
}

/** The pad and the fingers stop here while the media moves: B gives up while the session is still being made. */
@Composable
private fun Guard(t: CartridgeTicket) {
    val giveUp = { t.giveUp() }
    // The system's back gesture reaches the session screen's own handler, under this one, without it.
    BackHandler(onBack = giveUp)
    NavLayer(onBack = giveUp, modifier = Modifier.fillMaxSize()) {
        val focus = remember { FocusRequester() }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
                .focusRequester(focus)
                .focusable()
                // B is left to the navigator, which answers it with this layer's back.
                .onKeyEvent { it.nativeKeyEvent.keyCode !in PASSED_KEYS }
        )
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

@Composable
private fun Cartridge(t: CartridgeTicket, g: CartGeometry, art: CartArt?, dark: Boolean) {
    val density = LocalDensity.current
    val height = with(density) { g.cartH.toDp() }
    Box(
        Modifier
            .layout { measurable, _ ->
                val w = g.cartW.roundToInt()
                val h = g.cartH.roundToInt()
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) { placeable.place(0, 0) }
            }
            .graphicsLayer {
                translationX = g.cartCentreX(t.x.value) - g.cartW / 2f
                translationY = g.h - (t.y.value + 1f) * g.cartH
                scaleX = t.scale.value
                scaleY = t.scale.value
                transformOrigin = TransformOrigin(0.5f, 1f)
            }
    ) {
        val shot = t.handed
        // The launch scene's own drawing of the media: shaded and lit there already, nothing added to it.
        if (shot != null) Image(shot.image, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        else if (t.rom.console == Console.PSP) UmdFace(Modifier.fillMaxSize()) {
            if (art?.image != null) Image(art.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text(t.rom.displayName, color = themeColor("session-cartridge.cartridge-title", 0xFF221B26), fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = height * .08f))
        } else if (t.disc) Disc(art, t.rom.displayName, dark, Modifier.fillMaxSize()) else Card(art, t.rom, dark, height, Modifier.fillMaxSize())
    }
}

@Composable
private fun Card(art: CartArt?, rom: Rom, dark: Boolean, height: Dp, modifier: Modifier) {
    if (art?.image != null && art.cutout) {
        Image(art.image, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier)
        return
    }
    val shape = RoundedCornerShape(8)
    Box(
        modifier
            .liftShadow(shape, Lift.selected, dark)
            .background(cardBody(rom.console), shape)
            .drawWithContent {
                drawContent()
                val ridge = size.width * 0.012f
                for (i in 0 until 3) {
                    val yLine = size.height * (0.84f + i * 0.04f)
                    drawLine(Color.White.copy(alpha = 0.10f), Offset(size.width * 0.3f, yLine), Offset(size.width * 0.7f, yLine), ridge)
                }
            }
    ) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = height * 0.08f)
                .fillMaxWidth(0.84f)
                .height(height * 0.66f)
                .clip(RoundedCornerShape(6))
                .background(themeColor("session-cartridge.background", 0xFFECE9F1))
        ) {
            if (art?.image != null) {
                Image(art.image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    rom.displayName,
                    color = themeColor("session-cartridge.card-title", 0xFF221B26),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp)
                )
            }
        }
    }
}

@Composable
private fun Disc(art: CartArt?, title: String, dark: Boolean, modifier: Modifier) {
    if (art?.image != null && art.cutout) {
        Image(art.image, contentDescription = null, contentScale = ContentScale.Fit,
            modifier = modifier.liftShadow(CircleShape, Lift.selected, dark))
        return
    }
    Box(
        modifier
            .liftShadow(CircleShape, Lift.selected, dark)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(themeColor("session-cartridge.disc-shine-start", 0xFFE4E7EC), themeColor("session-cartridge.disc-shine-middle", 0xFFAEB4BE), themeColor("session-cartridge.disc-shine-end", 0xFFDDE1E7))))
            .drawWithContent {
                drawContent()
                val centre = Offset(size.width / 2f, size.height / 2f)
                drawCircle(themeColor("session-cartridge.disc-hub", 0xFFE2E5EA), radius = size.minDimension * 0.17f, center = centre)
                drawCircle(themeColor("session-cartridge.disc-hub-rim", 0xFFB9BEC7), radius = size.minDimension * 0.17f, center = centre, style = Stroke(size.minDimension * 0.008f))
                drawCircle(Color.Black, radius = size.minDimension * 0.075f, center = centre, blendMode = BlendMode.Clear)
            }
    ) {
        if (art?.image != null) {
            Image(art.image, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().padding(3.dp).clip(CircleShape))
        } else {
            Text(
                title,
                color = themeColor("session-cartridge.disc-title", 0xFF221B26),
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(0.6f).padding(top = 18.dp)
            )
        }
    }
}

/** The launch page's slot, drawn as its CSS draws it: a 5 px line along the foot, its glow blurred 30 px around it. */
internal class BayGlow {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    var blurFor = -1f
    val path = Path()
}

private fun DrawScope.drawBay(t: CartridgeTicket, g: CartGeometry, glow: BayGlow) {
    // Drawn from the first frame, all but transparent: its blur's first draw held the hand-over's frame.
    val lit = max(t.bay.value, BAY_PRIMED)
    val css = 1.dp.toPx()
    val seated = g.cartW * t.seat * 1.15f
    val width = t.handed?.bayWidth?.let { if (t.compactSlot) it + (seated - it) * t.bayStretch.value else it }
        ?: if (t.compactSlot) seated else g.bayWidth
    val left = g.w / 2f - width / 2f
    val top = g.h - 5f * css
    if (glow.blurFor != css) {
        glow.blurFor = css
        // Skia's blur radius: sigma = 0.57735 r + 0.5, and CSS draws a 30 px shadow at sigma 15.
        glow.paint.maskFilter = android.graphics.BlurMaskFilter(((15f * css - 0.5f) / 0.57735f).coerceAtLeast(1f), android.graphics.BlurMaskFilter.Blur.NORMAL)
        glow.paint.color = android.graphics.Color.rgb(0x15, 0xD7, 0xE9)
    }
    glow.paint.alpha = (0xAA * lit).roundToInt().coerceIn(1, 255)
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.clipOutRect(left, top, left + width, g.h)
        native.drawRect(left - 8f * css, top - 8f * css, left + width + 8f * css, g.h + 8f * css, glow.paint)
        native.restore()
    }
    val radius = 5f * css
    glow.path.reset()
    glow.path.addRoundRect(
        androidx.compose.ui.geometry.RoundRect(
            left, top, left + width, g.h,
            topLeftCornerRadius = CornerRadius(radius), topRightCornerRadius = CornerRadius(radius),
            bottomRightCornerRadius = CornerRadius.Zero, bottomLeftCornerRadius = CornerRadius.Zero,
        )
    )
    drawPath(
        glow.path,
        Brush.horizontalGradient(
            0f to themeColor("session-cartridge.slot-glow-clear", 0x0012B8D2), 0.3f to themeColor("session-cartridge.slot-glow", 0xFF5EF0FF), 0.5f to themeColor("session-cartridge.slot-glow-core", 0xFFE8FDFF), 0.7f to themeColor("session-cartridge.slot-glow", 0xFF5EF0FF), 1f to themeColor("session-cartridge.slot-glow-clear", 0x0012B8D2),
            startX = left, endX = left + width,
        ),
        alpha = lit.coerceAtMost(1f)
    )
}

/** The launch scene's cyan light behind the media it handed over, following it until it fades. */
private fun DrawScope.drawHalo(t: CartridgeTicket, g: CartGeometry) {
    val shot = t.handed ?: return
    val strength = t.halo.value * shot.haloOpacity
    if (strength <= 0.005f || shot.haloSize <= 0f) return
    val shown = t.scale.value * g.cartH
    val k = shown / shot.h
    val baseX = g.cartCentreX(t.x.value)
    val baseY = g.h - t.y.value * g.cartH
    val centre = Offset(baseX + (shot.haloX - (shot.x + shot.w / 2f)) * k, baseY + (shot.haloY - (shot.y + shot.h)) * k)
    val radius = shot.haloSize / 2f * k
    drawCircle(
        Brush.radialGradient(
            0f to Color(94, 240, 255).copy(alpha = 0.9f), 0.35f to Color(18, 184, 210).copy(alpha = 0.35f), 1f to Color(18, 184, 210).copy(alpha = 0f),
            center = centre, radius = radius
        ),
        radius, centre, alpha = strength.coerceAtMost(1f)
    )
}

private fun DrawScope.drawFlare(t: CartridgeTicket, g: CartGeometry) {
    val light = t.flare.value
    if (light <= 0.005f) return
    val centre = Offset(g.w / 2f, g.h)
    // The launch page's flare: an ellipse 55 % of a box 120 % of the screen wide, 90 % of it tall, at its foot.
    val radius = g.w * 0.66f
    withTransform({ scale(1f, g.h * 0.9f / radius, centre) }) {
        drawCircle(
            Brush.radialGradient(
                0f to themeColor("session-cartridge.flare-core", 0xCCE8FDFF), 0.3f to themeColor("session-cartridge.flare-middle", 0x665EF0FF), 0.72f to themeColor("session-cartridge.slot-glow-clear", 0x0012B8D2),
                center = centre, radius = radius
            ),
            radius, centre, alpha = light
        )
    }
}

private suspend fun CartridgeTicket.direct(
    geo: () -> CartGeometry,
    motion: Boolean,
    context: Context,
    run: OpeningRun?,
    top: android.view.View,
    handedOver: Handover?,
) = coroutineScope {
    suspend fun Animatable<Float, AnimationVector1D>.go(target: Float, ms: Int, easing: Easing = Ease.Glide) {
        if (motion) animateTo(target, tween(ms, easing = easing)) else snapTo(target)
    }
    MotionHold.held = true

    if (handedOver != null) {
        val size = IntSize(handedOver.w.roundToInt().coerceAtLeast(1), handedOver.h.roundToInt().coerceAtLeast(1))
        art = CartArt(handedOver.image, cutout = true, aspect = handedOver.w / handedOver.h, displaySize = size)
        handed = handedOver
    } else {
        art = withTimeoutOrNull(ART_WAIT_MS) { loadCartArt(context, rom) }
    }
    val g = geo()
    if (compactSlot) {
        seat = min(g.slotScale(handedOver), g.hoverScale)
        bayStretch.snapTo(1f)
    }
    scale.snapTo(seat)
    y.snapTo((if (compactSlot) SEATED else PLANTED) * seat)
    bay.snapTo(BAY_REST)
    scrim.snapTo(1f)
    deep.snapTo(1f)

    if (link == Link.Pending || handedOver == null) {
        upperShown = false
        lowerShown = false
    }
    if (link == Link.Pending) snapshotFlow { link }.first { it != Link.Pending }
    if (link != Link.Linked) {
        holding = false
        launch { scrim.go(0f, 350) }
        launch { deep.go(0f, 350) }
        launch { bay.go(0f, 240) }
        y.go(BELOW, 350, Ease.Out)
        veiled = false
        return@coroutineScope
    }
    pose = Pose.Planted
    SessionCartridge.planted(this@direct, (if (compactSlot) SEATED_SHOW else PLANTED_SHOW) * g.cartH * seat / g.h)
    reveal.snapTo(0f)
    landed = true
    withTimeoutOrNull(ROUTE_WAIT_MS) { snapshotFlow { routed }.first { it } }
    calm(SETTLE_MAX_MS)
    if (withTimeoutOrNull(BACKDROP_WAIT_MS) { snapshotFlow { SessionCartridge.backdrop }.first { it } } != null) calm(SETTLE_MAX_MS / 2)
    MotionHold.held = false
    coroutineScope {
        if (upperShown && run != null) launch {
            run.lowerLive = false
            Animatable(1f).animateTo(0f, tween(PAGE_FADE_MS, easing = Soft)) {
                run.upperView?.alpha = value
                run.lowerView?.alpha = value
            }
            upperShown = false
            lowerShown = false
        }
        launch { deep.go(0f, LIFT_MS, Soft) }
        launch { reveal.go(1f, LIFT_MS + REVEAL_TAIL_MS, Soft) }
        scrim.go(0f, LIFT_MS, Soft)
    }
    veiled = false
    holding = false
    val outward = run?.layout
    val returnStage = if (motion && run != null && handedOver != null && outward != null) launch {
        delay(RETURN_STAGE_DELAY_MS)
        stageReturn(context, top, rom, outward, run.kind, run.anchored)
    } else null

    snapshotFlow { leaving || departWanted }.first { it }
    returnStage?.cancel()
    if (departWanted && !leaving) {
        holding = true
        veiled = true
        MotionHold.held = true
        repeat(2) { withFrameNanos { } }
        coroutineScope {
            launch { reveal.go(0f, DEPART_MS, Soft) }
            launch { deep.go(1f, DEPART_MS, Soft) }
            scrim.go(1f, DEPART_MS, Soft)
        }
        departed.complete(Unit)
        snapshotFlow { leaving }.first { it }
    }

    pose = Pose.Leaving
    SessionCartridge.planted(this@direct, 0f)
    val held = handed
    val back = if (motion && run != null && held != null) OpeningRun(run.kind, {}, back = true).also {
        it.layout = run.layout
        it.anchored = run.anchored
    } else null
    if (back != null && held != null && returnHome(back, held, geo, context, top)) return@coroutineScope
    holding = false
    // Left from the session screen the dark is still down on both screens: it lifts as the media goes, over the library
    // composed under it. Dropped at once, the panel shows the session's empty room and the top cuts out of the dark.
    if (scrim.value > 0f) calm(SETTLE_MAX_MS)
    coroutineScope {
        launch { bay.go(0f, 320) }
        launch { deep.go(0f, LIFT_MS, Soft) }
        launch { scrim.go(0f, LIFT_MS, Soft) }
        if (compactSlot) {
            pullOut(motion)
            y.go(BELOW * seat, 520, Soft)
        } else {
            y.go(EJECTED * seat, 300, Ease.Rail)
            y.go(BELOW * seat, 380, Ease.Out)
        }
    }
    veiled = false
}

/** The box opening turned off: no case and no media; the screen darkens while the session is made, and the session screen rises in as it lifts. */
private suspend fun CartridgeTicket.plain(motion: Boolean) = coroutineScope {
    suspend fun Animatable<Float, AnimationVector1D>.go(target: Float, ms: Int) {
        if (motion) animateTo(target, tween(ms, easing = Soft)) else snapTo(target)
    }
    MotionHold.held = true
    launch { scrim.go(1f, PLAIN_DIM_MS) }
    snapshotFlow { link }.first { it != Link.Pending }
    if (link != Link.Linked) {
        holding = false
        scrim.go(0f, PLAIN_DIM_MS)
        veiled = false
        return@coroutineScope
    }
    reveal.snapTo(0f)
    landed = true
    withTimeoutOrNull(ROUTE_WAIT_MS) { snapshotFlow { routed }.first { it } }
    calm(SETTLE_MAX_MS)
    withTimeoutOrNull(BACKDROP_WAIT_MS) { snapshotFlow { SessionCartridge.backdrop }.first { it } }
    MotionHold.held = false
    coroutineScope {
        launch { reveal.go(1f, LIFT_MS + REVEAL_TAIL_MS) }
        scrim.go(0f, LIFT_MS)
    }
    veiled = false
    holding = false
}


/** Out of its slot: held by the connector, then free all at once, and slowed as it comes clear of the mouth. */
private suspend fun CartridgeTicket.pullOut(motion: Boolean) {
    if (!motion) {
        y.snapTo(MOUTH * seat)
        return
    }
    y.animateTo(MOUTH * seat, tween(CART_PULL_MS, easing = Pulled))
    Sfx.cardTouch()
}


/**
 * Leaving: the opening played backwards. The media comes out of its slot to where the scene had left it, the
 * scene takes it back on the same frame, and takes it down into its case on the panel, which closes in the carousel.
 */
private suspend fun CartridgeTicket.returnHome(back: OpeningRun, shot: Handover, geo: () -> CartGeometry, context: Context, top: android.view.View): Boolean = coroutineScope {
    holding = true
    veiled = true
    MotionHold.held = true
    pages = back
    val stacked = back.kind == OpeningKind.Stacked
    fun frames(): String? = if (stacked) stackedLayout(top, PanelStage.view, rom.libraryKey.takeIf { back.anchored })
        else bayLayout(top, rom.takeIf { back.anchored })
    back.layout = if (!back.anchored) frames() else withTimeoutOrNull(ANCHOR_WAIT_MS) {
        var previous: String? = null
        var stable = 0
        while (stable < ANCHOR_STILL_FRAMES) {
            withFrameNanos { }
            val next = if (CaseZoom.anchorEpoch > anchorAtDeparture) frames() else null
            stable = if (next != null && next == previous) stable + 1 else 0
            previous = next
        }
        previous
    }
    if (back.layout == null) return@coroutineScope false
    if (!stacked) eu.emufii.app.ui.nav.Nav.lifted = true
    val ready = async { back.playBack(context, rom) { upper, lower -> upperShown = upper; lowerShown = lower } }
    calm(SETTLE_MAX_MS / 2)
    launch { deep.animateTo(0f, tween(400, easing = Soft)) }
    val g = geo()
    val left = (shot.x + shot.w / 2f - g.cartW / 2f).roundToInt()
    val top = (shot.y + shot.h / 2f - g.cartH / 2f).roundToInt()
    launch { scrim.animateTo(1f, tween(420, easing = Ease.Glide)) }
    launch { bay.animateTo(shot.bayGlow, tween(500)) }
    launch { bayStretch.animateTo(0f, tween(500)) }
    launch { flare.animateTo(PAGE_FLARE, tween(500)) }
    val exact = art?.displaySize != null
    // A cartridge is pulled out of its slot first, against the connector, then carried back up as it came.
    if (compactSlot) pullOut(true) else {
        Sfx.pop()
        y.animateTo(EJECTED * seat, tween(300, easing = Ease.Rail))
    }
    val carry = if (compactSlot) CART_RETURN_MS else HANDED_MS
    launch { halo.animateTo(1f, tween(carry, easing = Depart)) }
    launch { scale.animateTo(if (exact) 1f else shot.h / g.cartH, tween(carry, easing = Depart)) }
    launch { x.animateTo(if (exact) (left + g.cartW / 2f) / g.w else (shot.x + shot.w / 2f) / g.w, tween(carry, easing = Depart)) }
    y.animateTo(if (exact) (g.h - (top + g.cartH)) / g.cartH else (g.h - (shot.y + shot.h)) / g.cartH, tween(carry, easing = Depart))
    val built = withTimeoutOrNull(RETURN_WAIT_MS) { ready.await() } == true
    if (!built) {
        upperShown = false
        lowerShown = false
        launch { halo.animateTo(0f, tween(300)) }
        eu.emufii.app.ui.nav.Nav.lifted = false
        return@coroutineScope false
    }
    val upper = back.upperView
    if (stacked) {
        // The panel's page shows the case as the veil shows the carousel's, then the carousel's steps aside under it.
        back.lowerView?.alpha = 1f
        back.lowerLive = lowerShown
        repeat(2) { withFrameNanos { } }
        if (lowerShown && back.anchored) {
            CaseZoom.key = rom.libraryKey
            back.zoomed = rom.libraryKey
        }
        // One frame: the page shows the media the cartridge held, at the same place, and the cartridge goes.
        upper?.alpha = 1f
        y.snapTo(BELOW)
        halo.snapTo(0f)
        bay.snapTo(0f)
        flare.snapTo(0f)
    } else {
        // One screen: the page shows the same media and, as dark as the carousel's, the same case; its own light
        // takes over from the cartridge's. Then the carousel's case steps aside and the cartridge goes.
        upper?.alpha = 1f
        halo.snapTo(0f)
        bay.snapTo(0f)
        flare.snapTo(0f)
        repeat(2) { withFrameNanos { } }
        if (back.anchored) {
            CaseZoom.key = rom.libraryKey
            back.zoomed = rom.libraryKey
        }
        y.snapTo(BELOW)
    }
    withFrameNanos { }
    back.upperWeb?.evaluateJavascript("window.EmufiiLaunch.start();", null)
    if (lowerShown) back.lowerWeb?.evaluateJavascript("window.EmufiiLaunch.start();", null)
    // The panel's scene is the one that ends on the carousel's case: the top's ending first left it mid-air.
    withTimeoutOrNull(RETURN_PLAY_MS) { if (lowerShown) back.lowerReturned.await() else back.returned.await() }
    // With no carousel to take the case back, the page fades off with it.
    if (!stacked && !back.anchored && upper != null) Animatable(1f).animateTo(0f, tween(PAGE_FADE_MS, easing = LinearEasing)) { upper.alpha = value }
    // The case home, the dark over the library lifts on both screens, the page's case still standing over it.
    scrim.animateTo(0f, tween(RETURN_LIFT_MS, easing = Soft))
    // The carousel's case comes back under the page's, the same box drawn alike by both, then the page goes.
    back.unzoom()
    if (back.anchored) CaseZoom.row?.onScreen()
    veiled = false
    upperShown = false
    lowerShown = false
    holding = false
    if (!stacked) eu.emufii.app.ui.nav.Nav.lifted = false
    // The guard's layer went with the session's stops under it: the cursor lands on the library's own.
    withFrameNanos { }
    eu.emufii.app.ui.nav.Nav.landOnPage()
    true
}

/**
 * Waits for ten frames in a row on time, at most [maxMs]: what composes, attaches or loads its images now has
 * passed by then. Four let the session's late images land during the reveal.
 */
private suspend fun calm(maxMs: Long) {
    var last = withFrameNanos { it }
    val end = last + maxMs * 1_000_000
    var onTime = 0
    while (onTime < CALM_FRAMES) {
        val now = withFrameNanos { it }
        if (now - last < CALM_FRAME_NS) onTime++ else onTime = 0
        last = now
        if (now > end) break
    }
}

/** Runs [block] unless [stop] turns true first; true when it ran to its end. */
private suspend fun until(stop: () -> Boolean, block: suspend () -> Unit): Boolean = coroutineScope {
    val work = async { block(); true }
    val watch = launch {
        snapshotFlow(stop).first { it }
        work.cancel()
    }
    val done = try {
        work.await()
    } catch (_: CancellationException) {
        false
    }
    watch.cancel()
    ensureActive()
    done
}

/** The release's media scan when it has one, cut to its label if it is a photo, else its cover printed on a blank. */
private suspend fun loadCartArt(context: Context, rom: Rom): CartArt? = withContext(Dispatchers.IO) {
    val app = context.applicationContext
    val faces = runCatching { PhysicalMediaArtwork.selection(app, rom) }.getOrNull() ?: return@withContext null
    val disc = rom.console in DISC_CONSOLES
    val media = faces["media"]
    val asset = media ?: faces["front"] ?: return@withContext null
    val result = SingletonImageLoader.get(app).execute(
        ImageRequest.Builder(app).data(asset.url).size(ART_PX).allowHardware(false).build()
    ) as? SuccessResult ?: return@withContext null
    val bitmap = result.image.toBitmap()
    val crop = asset.crop
    val label = if (media != null && crop != null) {
        val x = (bitmap.width * crop.x).roundToInt().coerceIn(0, bitmap.width - 1)
        val y = (bitmap.height * crop.y).roundToInt().coerceIn(0, bitmap.height - 1)
        val width = (bitmap.width * crop.width).roundToInt().coerceIn(1, bitmap.width - x)
        val height = (bitmap.height * crop.height).roundToInt().coerceIn(1, bitmap.height - y)
        Bitmap.createBitmap(bitmap, x, y, width, height)
    } else null
    // A scan cut out of its background is the media itself; one on a plain ground is only its print.
    val cutout = media != null && label == null && bitmap.hasAlpha()
    val shown = label ?: bitmap
    val aspect = when {
        disc -> 1f
        cutout -> (bitmap.width.toFloat() / bitmap.height).coerceIn(0.55f, if (rom.console == Console.GBA) 1.85f else 1.25f)
        else -> defaultAspect(rom.console)
    }
    CartArt(shown.asImageBitmap().also { it.prepareToDraw() }, cutout, aspect)
}

private fun defaultAspect(console: Console): Float = when (console) {
    Console.SWITCH -> 0.68f
    Console.DS, Console.THREE_DS -> 1.06f
    Console.GB -> 57f / 65.5f
    Console.GBA -> 60f / 35f
    else -> 1f
}

private fun cardBody(console: Console): Color = when (console) {
    Console.THREE_DS -> themeColor("session-cartridge.body-3ds", 0xFF5B5F66)
    Console.SWITCH -> themeColor("session-cartridge.body-switch", 0xFF2E3035)
    else -> themeColor("session-cartridge.body-other", 0xFF3A3D43)
}

private val DISC_CONSOLES = setOf(Console.PS2, Console.GAMECUBE, Console.WII, Console.WII_U, Console.PSP)
private val PASSED_KEYS = setOf(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE)

private const val DIM = 0.6f
private const val HOVER_SHARE = 0.36f
private const val RISE_SCALE = 0.86f
private const val BELOW = -1.1f
private const val PLANTED_SHOW = 0.55f
private const val PLANTED = PLANTED_SHOW - 1f
private const val EJECTED = 0.12f
private const val BAY_REST = 0.35f
private const val HANDED_MS = 620
private const val PAGE_FADE_MS = 380
private const val ROUTE_WAIT_MS = 1_200L
private const val PAGE_FLARE = 0.01f
private const val BAY_PRIMED = 0.004f
private val PRIMER = Brush.radialGradient(0f to Color(0xFF5EF0FF), 0.35f to Color(0x5912B8D2), 1f to Color(0x0012B8D2), center = Offset(1f, 1f), radius = 2f)
private val Depart = CubicBezierEasing(0.45f, 0f, 0.25f, 1f)
private val Soft = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
private const val LIFT_MS = 700
private const val PLAIN_DIM_MS = 420
private const val ANCHOR_WAIT_MS = 1_500L
private const val ANCHOR_STILL_FRAMES = 6
private const val RETURN_LIFT_MS = 340
private const val OPTIONS_CLOSE_MS = 260L
private const val DEPART_MS = 320
private const val DEPART_WAIT_MS = 1_000L
private const val REVEAL_TAIL_MS = 120
private const val SETTLE_MAX_MS = 1_200L
private const val BACKDROP_WAIT_MS = 900L
private const val CALM_FRAMES = 10
private const val CALM_FRAME_NS = 20_000_000L
private const val PANEL_DEEP = 0.75f
private const val RETURN_WAIT_MS = 4_000L
private const val RETURN_PLAY_MS = 6_000L
private const val RETURN_STAGE_DELAY_MS = 2_500L
private val Pulled = CubicBezierEasing(0.7f, 0f, 0.3f, 1f)
private const val CART_PULL_MS = 640
private const val CART_RETURN_MS = 900
private const val HOVER_MAX = 0.58f
private const val HOVER_WIDE = 0.44f
/** A SNES or N64 cartridge rests in the slot's mouth a seventh in, and stands home two-thirds out, as the scene has it. */
private const val MOUTH = -0.14f
private const val SEATED_SHOW = 0.64f
private const val SEATED = SEATED_SHOW - 1f
private const val ART_WAIT_MS = 700L
private const val ART_PX = 640
