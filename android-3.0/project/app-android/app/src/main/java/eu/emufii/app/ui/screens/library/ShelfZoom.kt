package eu.emufii.app.ui.screens.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.emufii.app.R
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.components.InspectLabels
import eu.emufii.app.ui.components.InspectSession
import eu.emufii.app.ui.components.InspectState
import eu.emufii.app.ui.components.InspectView
import eu.emufii.app.ui.components.ManualBackHandler
import eu.emufii.app.ui.components.PhysicalBootSound
import eu.emufii.app.ui.components.drawBookGlyph
import eu.emufii.app.ui.components.drawBoxGlyph
import eu.emufii.app.ui.components.drawCardGlyph
import eu.emufii.app.ui.components.drawDiscGlyph
import eu.emufii.app.ui.components.drawPlayGlyph
import eu.emufii.app.ui.components.physicalInspectUsesCard
import eu.emufii.app.ui.components.rememberInspectSession
import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavGeometry
import eu.emufii.app.ui.nav.NavLanding
import eu.emufii.app.ui.nav.NavOwner
import eu.emufii.app.ui.nav.RightStick
import eu.emufii.app.ui.nav.navItem
import eu.emufii.app.ui.nav.navTarget
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.PillShape
import eu.emufii.app.ui.theme.accentUi
import eu.emufii.app.ui.theme.onAccentUi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.nav.Nav
import eu.emufii.app.ui.nav.NavKey
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.nav.NavShortcut
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.tap

/** The case lifted out of the carousel, on its own while it is looked at closely. */
internal object CaseZoom {
    @Volatile var key: String? = null
        set(value) {
            field = value
            row?.wake()
        }

    /** The row's 3D view, in window pixels: the zoom starts and ends looking at its case from where that view does. */
    @Volatile var shelf: Rect? = null

    /** The selected case's slot in its row, in window pixels: a game's launch opens its case right there. */
    @Volatile var anchor: Rect? = null

    /** The game whose case [anchor] holds. */
    @Volatile var anchorKey: String? = null
    var anchorEpoch = 0L

    /** Rows of cases composed now: [anchor] and [shelf] outlive their row, and a launch from a grid read them stale. */
    @Volatile var rowsShown: Int = 0

    /** The selected case's turn, so it carries over between the row and the zoom. */
    @Volatile var hand: CaseHand? = null

    /** Where the row's camera stands across its view, in its pixels, when it follows the selection; NaN for the middle. */
    @Volatile var rowEye: Float = Float.NaN

    /** How far back the row's camera stands, over the usual distance for its height. */
    @Volatile var rowDepth: Float = 1f

    /** The row's own stage: a case handed back waits until the row shows it again. */
    @Volatile var row: ShelfStage? = null

    /** Observable: a zoom is up, and the art behind it holds its drift. */
    var up by mutableStateOf(false)
}

internal class CaseHand(val key: String, val yaw: Float, val pitch: Float)

/** One screen: the zoom over the whole window, rail included, in a window of its own that takes the pad. */
@Composable
internal fun ShelfZoomWindow(rom: Rom, from: Rect?, open: Boolean, onClose: () -> Unit, onClosed: () -> Unit, onPlay: (() -> Unit)? = null) {
    val host = LocalView.current
    eu.emufii.app.ui.sky.CanvasDialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        // Set while the dialog is first composed, ahead of its first layout: the window shows already this way.
        remember(window) {
            window?.run {
                setWindowAnimations(0)
                setDimAmount(0f)
                clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                host.context.activity()?.window?.attributes?.let { attributes = attributes.apply { layoutInDisplayCutoutMode = it.layoutInDisplayCutoutMode } }
                // The focused window rules the bars: this one's, left at its default, shows Android's status bar over
                // the art for as long as the zoom is up.
                androidx.core.view.WindowCompat.getInsetsController(this, decorView).run {
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
                }
            }
            window
        }
        eu.emufii.app.ui.QuietSemantics()
        NavLayer(onBack = onClose, modifier = Modifier.fillMaxSize()) {
            NavShortcut(NavKey.R3) { onClose() }
            ShelfZoom(rom, from, open, onClose, onClosed, onPlay, host = host)
        }
    }
}

/** How the box viewer's page lines its case up with the zoom's: a scale and a shift about the page's middle. */
private data class Fit(val scale: Float, val dx: Float, val dy: Float, val cssWidth: Float = 1f) {
    fun near(other: Fit) = kotlin.math.abs(scale - other.scale) < 0.002f && kotlin.math.abs(dx - other.dx) < 0.5f && kotlin.math.abs(dy - other.dy) < 0.5f
}

/**
 * The selected case held up in the middle of its screen, turned by the right stick like on the shelf. It flies out
 * of [from], its place in the row, and back into it once [open] drops; the shelf leaves that place empty meanwhile.
 * Opening the box hands the case to the box viewer's page, lined up on it, and takes it back once the box is shut.
 */
@Composable
internal fun ShelfZoom(
    rom: Rom,
    from: Rect?,
    open: Boolean,
    onTap: () -> Unit,
    onClosed: () -> Unit,
    onPlay: (() -> Unit)? = null,
    hold: ((NavDir) -> Boolean)? = null,
    host: android.view.View? = null,
) {
    val view = LocalView.current
    val moving = rememberAnimationsEnabled()
    val stage = rememberShelfStage(moving).also { it.lifting = true }
    ShelfCoverFeed(rom, stage)
    val lift = remember { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val key = rom.libraryKey
    val closed by rememberUpdatedState(onClosed)
    val scope = rememberCoroutineScope()

    // With buttons under it, the case is held a little higher, clear of them.
    val caseMiddle = 0.5f - BAR_ROOM
    val labels = InspectLabels(
        inserting = stringResource(R.string.physical_launch_inserting),
        launching = stringResource(R.string.physical_launch_launching),
    )
    var playing by remember { mutableStateOf(false) }
    var broken by remember { mutableStateOf(false) }
    val play by rememberUpdatedState(onPlay)
    var insertSound by remember(key) { mutableStateOf<PhysicalBootSound?>(null) }
    DisposableEffect(key) { onDispose { insertSound?.finishAnimation() } }
    // The box viewer's page is put in once the case has landed: a WebView built mid-flight held the main thread and
    // the flight stuttered. Its scans are made from the start, off the main thread.
    var landed by remember { mutableStateOf(false) }
    // While one case hands over to the other, the stick turns neither: turned alone, the one on top showed two.
    var handing by remember { mutableStateOf(false) }
    val session = rememberInspectSession(
        rom, labels, host = "shelf",
        artwork = { eu.emufii.app.ui.components.shelfArtwork(it, rom) },
    ) { name, _ ->
        when (name) {
            "unavailable" -> broken = true
            "inserted" -> if (playing) {
                insertSound?.play()
                play?.invoke()
            }
        }
    }
    // The page shows over the zoom's own case before that one is taken away under it, and the other way back:
    // two identical cases laid one on the other never show a seam, where a crossfade showed both.
    var nativeHidden by remember { mutableStateOf(false) }
    var fit by remember { mutableStateOf(Fit(1f, 0f, 0f)) }
    var onPage by remember { mutableStateOf(false) }
    var flow by remember { mutableStateOf<Job?>(null) }
    val boxOpen = session.state.open
    ManualBackHandler(session)

    suspend fun facedFront() {
        stage.faceFront(key)
        val since = withFrameMillis { it }
        while (!stage.facesFront(key) && withFrameMillis { it } - since < FACE_MAX_MS) { }
    }

    // The page's case, square and unframed, in CSS pixels: measured once, ahead of any press.
    var pageRect by remember { mutableStateOf<org.json.JSONObject?>(null) }

    suspend fun ask(s: InspectSession, script: String): String? = kotlinx.coroutines.suspendCancellableCoroutine { done ->
        s.evaluate(script) { done.resumeWith(Result.success(it)) }
    }

    suspend fun measurePage(s: InspectSession): org.json.JSONObject? =
        ask(s, "(EmufiiInspect.view(1, 0, 0), EmufiiInspect.set({ front: true }), EmufiiInspect.settle(), EmufiiInspect.caseRect())")
            ?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }

    // Lined up on the zoom's case as it actually shows on screen, not on the size it was placed at.
    fun fitTo(rect: org.json.JSONObject): Fit? {
        val w = size.width.toFloat()
        val h = size.height.toFloat()
        val native = stage.screenRect(key) ?: return null
        if (w == 0f || h == 0f || native.isEmpty) return null
        val cssWidth = rect.optDouble("width").toFloat()
        val css = w / cssWidth
        val top = rect.optDouble("top").toFloat() * css
        val bottom = rect.optDouble("bottom").toFloat() * css
        val left = rect.optDouble("left").toFloat() * css
        val right = rect.optDouble("right").toFloat() * css
        if (bottom <= top || right <= left) return null
        val scale = native.height() / (bottom - top)
        val dx = native.centerX() - w / 2f - ((left + right) / 2f - w / 2f) * scale
        val dy = native.centerY() - h / 2f - ((top + bottom) / 2f - h / 2f) * scale
        return Fit(scale, dx, dy, cssWidth).takeIf {
            scale.isFinite() && scale > 0f && dx.isFinite() && dy.isFinite() && cssWidth.isFinite() && cssWidth > 0f
        }
    }

    // 1: the page lined up on the zoom's case; 0: its own framing. One call per move, played by the page itself.
    fun frame(s: InspectSession, align: Float, ms: Int = 0, ease: String = "out") {
        val f = fit
        val css = (size.width / f.cssWidth).coerceAtLeast(0.01f)
        val zoom = 1f + (f.scale - 1f) * align
        s.command("view($zoom, ${f.dx * align / css}, ${f.dy * align / css}, ${if (moving) ms else 0}, '$ease')")
    }

    // How much of the page shows over the zoom's case, which stays whole under it the while: two renderers never
    // agree to the last shade, and that last shade, eased in over a third of a second, does not read.
    suspend fun reveal(s: InspectSession, shown: Boolean, ms: Int) {
        s.command("reveal($shown, ${if (moving) ms else 0})")
        if (moving) delay(ms.toLong())
        repeat(OVERLAP_FRAMES) { withFrameMillis { } }
    }

    suspend fun pageSettled(s: InspectSession) {
        val since = withFrameMillis { it }
        while (ask(s, "EmufiiInspect.settled") != "true" && withFrameMillis { it } - since < SETTLE_MAX_MS) delay(SETTLE_POLL_MS)
    }

    // To the page: drawn lined up on the zoom's case ahead of time, it only has to show; then it frames its own way.
    suspend fun toPage(s: InspectSession): Boolean {
        if (onPage) return true
        handing = true
        if (!s.ready) snapshotFlow { s.ready || broken }.first { it }
        if (broken) return false
        if (!stage.facesFront(key)) facedFront()
        val rect = pageRect ?: measurePage(s)?.also { pageRect = it }
        val lined = rect?.let(::fitTo) ?: Fit(1f, 0f, 0f)
        // Already drawn at this framing ahead of time: drawing it again would cost the press a frame.
        if (!lined.near(fit)) {
            fit = lined
            frame(s, 1f)
        }
        reveal(s, true, REVEAL_MS)
        nativeHidden = true
        onPage = true
        handing = false
        s.set("front" to false)
        // Stepped back only as far as the open box needs to fit, not to the page's own far framing.
        val settled = ((OPEN_ZOOM - 1f) / (fit.scale - 1f)).takeIf { fit.scale > 1f }?.coerceIn(0f, 1f) ?: 0f
        frame(s, settled, FRAME_MS)
        return true
    }

    // Back from the page: put away, square and still, lined up again; only then the zoom's own case shows under it.
    suspend fun toZoom(s: InspectSession) {
        if (!onPage) return
        handing = true
        // The opening played backwards, in one move: the lid shuts while the case turns square and comes forward.
        s.set("manual" to false, "extracted" to false, "open" to false, "front" to true)
        frame(s, 1f, FRAME_MS, "inOut")
        if (moving) {
            delay(FRAME_MS.toLong())
            pageSettled(s)
        }
        repeat(OVERLAP_FRAMES) { withFrameMillis { } }
        nativeHidden = false
        repeat(OVERLAP_FRAMES) { withFrameMillis { } }
        // Back over the zoom's own case the page only has to go: quicker than it came, so a turn right after finds one case.
        reveal(s, false, HIDE_MS)
        onPage = false
        handing = false
    }

    fun run(block: suspend () -> Unit) {
        flow?.cancel()
        flow = scope.launch {
            try { block() } finally { handing = false }
        }
    }

    LaunchedEffect(broken) {
        if (broken) {
            flow?.cancel()
            onPage = false
            nativeHidden = false
        }
    }

    // The art under the zoom holds its drift: it redrew the whole window 30 times a second under the scrim, and the
    // box viewer, sharing that window's thread and GPU, dropped frames behind it.
    DisposableEffect(key) {
        CaseZoom.up = true
        onDispose {
            if (CaseZoom.key == key) CaseZoom.key = null
            Nav.lifted = false
            CaseZoom.up = false
            CaseZoom.row?.wake()
        }
    }
    // Each way, both views hold the case until the one taking it shows it on screen, and the case only flies once the
    // other has let go. Counted in frames, one screen's zoom could let go before its dialog window was even shown,
    // leaving the row's slot empty, and a case flying while the row still drew its own showed two.
    suspend fun handOff(lifted: Boolean) {
        CaseZoom.key = if (lifted) key else null
        Nav.lifted = lifted
        CaseZoom.row?.onScreen() ?: repeat(HANDOFF_FRAMES) { withFrameMillis { } }
    }

    var held by remember { mutableStateOf(false) }
    LaunchedEffect(stage, key) {
        withTimeoutOrNull(SETTLE_MAX_MS) { snapshotFlow { stage.hasPresented(key) }.first { it } }
            ?: return@LaunchedEffect closed()
        repeat(SHOWN_FRAMES) { withFrameMillis { } }
        handOff(true)
        held = true
    }
    LaunchedEffect(held, open) {
        if (!held) return@LaunchedEffect
        if (open && CaseZoom.key == null) handOff(true)
        if (!open) {
            // Gone from the bar on the frame the case starts down; it grows in once on the row, where the case lands.
            Nav.lifted = true
            flow?.cancel()
            try { toZoom(session) } finally { handing = false }
        }
        val target = if (open) 1f else 0f
        if (moving) lift.animateTo(target, spring(if (open) OPEN_DAMPING else Spring.DampingRatioNoBouncy, LIFT_STIFFNESS))
        else lift.snapTo(target)
        if (open) landed = true
        if (!open) {
            stage.handBack(key)
            handOff(false)
            closed()
        }
    }
    // The box shut from the page's side (its own buttons, or a game put back and the lid closed): the zoom takes it back.
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(boxOpen, onPage) {
        if (onPage && boxOpen) wasOpen = true
        if (onPage && wasOpen && !boxOpen && !playing && open) {
            delay(SHUT_MS / 2)
            if (session.state.open || playing) return@LaunchedEffect
            wasOpen = false
            run { toZoom(session) }
        }
    }
    // On the page, the right stick turns whatever is in hand there.
    LaunchedEffect(onPage, session.state.manual) {
        if (!onPage || session.state.manual) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = (now - last) / 1e9f
            last = now
            val x = RightStick.x
            val y = RightStick.y
            if (!handing && (x != 0f || y != 0f)) session.command("spin(${x * STICK_SPEED * dt}, ${y * STICK_SPEED * dt})")
        }
    }

    stage.items = {
        val w = size.width.toFloat()
        val h = size.height.toFloat()
        if (w == 0f) emptyList() else {
            val t = lift.value
            stage.backdrop = SCRIM * t.coerceIn(0f, 1f)
            val start = from?.translate(-origin)
            val row = CaseZoom.shelf?.translate(-origin)
            if (row != null && start != null) {
                val s = t.coerceIn(0f, 1f)
                val eyeX = CaseZoom.rowEye.takeIf { !it.isNaN() }?.let { row.left + it } ?: row.center.x
                stage.lookFrom(
                    eyeX + (w / 2f - eyeX) * s,
                    row.center.y + (h / 2f - row.center.y) * s,
                    row.height * CaseZoom.rowDepth + (h - row.height * CaseZoom.rowDepth) * s,
                )
            }
            // A size is a case's longer side: upright, the screen's width holds a wide case before its height does.
            val bigSize = minOf(h * ZOOM_HEIGHT, w * ZOOM_WIDTH) / GROW
            // Stood on its foot, a case shorter than its size sat low: its own height is what is centred.
            val bigBottom = h * caseMiddle + bigSize * GROW * (stage.heightShare(key) ?: 1f) / 2f
            val smallSize = start?.height ?: (bigSize * FROM_NOWHERE)
            val smallBottom = start?.bottom ?: (bigBottom - (bigSize - smallSize) * GROW / 2f)
            val smallX = start?.center?.x ?: (w / 2f)
            listOf(
                ShelfItem(
                    key = key,
                    rom = rom,
                    centerX = smallX + (w / 2f - smallX) * t,
                    bottom = smallBottom + (bigBottom - smallBottom) * t,
                    size = smallSize + (bigSize - smallSize) * t,
                    selected = true,
                    lift = t.coerceIn(0f, 1f),
                    hidden = nativeHidden,
                )
            )
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                // The row's rectangles are in [host]'s window: a dialog's window may not stand where the page's does.
                origin = it.positionInWindow() + windowShift(view, host)
                size = it.size
            }
    ) {
        // Hidden under the page, the zoom's case must not turn with the stick: it has to lie under the page's again.
        stage.steered = open && !handing && !onPage
        ShelfView(stage, Modifier.fillMaxSize().graphicsLayer { alpha = if (nativeHidden) 0f else 1f })
        // The zoom's scrim lives in its 3D view: taken away with it, this one keeps the room as dark, the same frame.
        // Its alpha in the colour, not in a layer: a layer's alpha cost a full-screen offscreen pass on every page frame.
        Box(Modifier.fillMaxSize().drawBehind { if (nativeHidden) drawRect(Color.Black, alpha = SCRIM) })
        if (!broken && landed) {
            InspectView(session, android.graphics.Color.TRANSPARENT, onFailure = { broken = true }, Modifier.fillMaxSize())
            // The WebView draws its 3D in an overlay that ignores any view or layer transform: the page frames itself.
            // Ready and held up, it is measured and drawn lined up while still unseen, so the press only has to show it.
            LaunchedEffect(session.ready, open, lift.isRunning) {
                if (!session.ready || !open || lift.isRunning || handing || onPage || pageRect != null) return@LaunchedEffect
                val rect = measurePage(session) ?: return@LaunchedEffect
                if (handing || onPage) return@LaunchedEffect
                pageRect = rect
                fitTo(rect)?.let { fit = it }
                frame(session, 1f)
            }
        }
        // Above the case's view, which would otherwise take the touch; on the page, the finger turns the case there.
        if (!onPage) Box(Modifier.fillMaxSize().tap(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap))
        if (!broken && landed) {
            val s = session
            val barUp = open && lift.value > 0.6f && !playing
            // The cursor hides while a case is held up; once the bar is there, it is what the cursor is on.
            LaunchedEffect(barUp) { if (barUp) Nav.lifted = false }
            ZoomBar(
                visible = barUp,
                busy = handing,
                loading = handing && !s.ready,
                state = s.state,
                isCard = physicalInspectUsesCard(rom.console),
                canPlay = onPlay != null,
                hold = hold,
                // The press already clicked, the pad's in Nav and the finger's in `tap`: a click here played it twice.
                onBox = {
                    if (s.state.open) run { toZoom(s) }
                    else run { if (toPage(s)) s.set("open" to true) }
                },
                onMedia = { s.set("extracted" to !s.state.extracted, "manual" to false) },
                onManual = { s.set("manual" to !s.state.manual) },
                onPlay = {
                    Sfx.confirm()
                    run {
                        if (toPage(s)) {
                            insertSound?.release()
                            insertSound = PhysicalBootSound(view.context.applicationContext, rom.console).also { it.prepare() }
                            playing = true
                            s.command("insert()")
                            delay(INSERT_TIMEOUT_MS)
                            playing = false
                        }
                    }
                },
                // Over a taskbar, never under it; a gesture bar is not tappable and moves nothing.
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp + androidx.compose.foundation.layout.WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding())
            )
        }
    }
}

internal fun zoomBarStep(selected: Int, count: Int, dir: NavDir, bounds: (Int) -> Rect?): Int {
    if (dir == NavDir.Left) return selected - 1
    if (dir == NavDir.Right) return selected + 1
    val items = List(count) { bounds(it) ?: return selected }
    return NavGeometry.best(items[selected], items, dir, tolerance = 0f).takeIf { it >= 0 } ?: selected
}

private class BarOwner : NavOwner() {
    var count = 0
    var selected by mutableIntStateOf(0)
    var hold: ((NavDir) -> Boolean)? = null
    var onActivate: (Int) -> Unit = {}

    override fun move(dir: NavDir): Boolean {
        val next = zoomBarStep(selected, count, dir, ::itemRect)
        if (next !in 0 until count) return hold?.invoke(dir) ?: true
        selected = next
        return true
    }

    override fun origin(): Rect? = itemRect(selected) ?: containerBounds()
    override val cursorKey: Any get() = selected
    override fun activate(): Boolean {
        onActivate(selected)
        return true
    }
}

private class BarButton(val key: String, val label: String, val primary: Boolean, val glyph: DrawScope.(Color) -> Unit, val onClick: () -> Unit)

@Composable
private fun ZoomBar(
    visible: Boolean,
    busy: Boolean,
    loading: Boolean,
    state: InspectState,
    isCard: Boolean,
    canPlay: Boolean,
    hold: ((NavDir) -> Boolean)?,
    onBox: () -> Unit,
    onMedia: () -> Unit,
    onManual: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttons = buildList {
        val boxLabel = when {
            loading -> R.string.shell_loading
            state.open -> R.string.physical_inspect_close
            else -> R.string.physical_inspect_open
        }
        add(BarButton("box", stringResource(boxLabel), false, { drawBoxGlyph(it) }, onBox))
        if (state.open) {
            add(BarButton(
                "media",
                stringResource(when {
                    state.extracted -> R.string.physical_inspect_put_back
                    isCard -> R.string.physical_inspect_take_card
                    else -> R.string.physical_inspect_take_disc
                }),
                false,
                { if (isCard) drawCardGlyph(it) else drawDiscGlyph(it) },
                onMedia
            ))
            add(BarButton("manual", stringResource(if (state.manual) R.string.physical_inspect_manual_close else R.string.physical_inspect_manual), false, { drawBookGlyph(it) }, onManual))
        }
        if (canPlay) add(BarButton("play", stringResource(R.string.physical_inspect_play), true, { drawPlayGlyph(it) }, onPlay))
    }
    val owner = remember { BarOwner() }
    owner.count = buttons.size
    owner.hold = hold
    owner.onActivate = { i -> if (!busy) buttons.getOrNull(i)?.onClick?.invoke() }
    // The button the cursor was on keeps it when the bar grows or shrinks around it, and only then.
    val keys = buttons.map { it.key }
    val memo = remember { arrayOfNulls<Any>(2) }
    if (memo[0] != keys) {
        val kept = keys.indexOf(memo[1])
        if (kept >= 0) owner.selected = kept
        memo[0] = keys
    }
    owner.selected = owner.selected.coerceIn(0, (buttons.size - 1).coerceAtLeast(0))
    memo[1] = keys.getOrNull(owner.selected)
    if (state.manual) return
    if (visible) NavLanding(true)

    // Put in once the case has landed, already wanted: given as a plain boolean it skipped its entrance, and the
    // plate stood there blank in one frame before its buttons grew in.
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    shown.targetState = visible
    androidx.compose.animation.AnimatedVisibility(
        visibleState = shown,
        enter = androidx.compose.animation.fadeIn(tween(BAR_IN_MS)) + androidx.compose.animation.slideInVertically(tween(BAR_IN_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))) { it / 2 },
        exit = androidx.compose.animation.fadeOut(tween(BAR_OUT_MS)) + androidx.compose.animation.slideOutVertically(tween(BAR_OUT_MS)) { it / 2 },
        modifier = modifier
    ) {
        val dark = LocalEmufiiDarkTheme.current
        val shape = RoundedCornerShape(24.dp)
        FlowRow(
            Modifier
                .padding(horizontal = 12.dp)
                .shadow(14.dp, shape, clip = false, ambientColor = eu.emufii.app.ui.theme.ShadowTone.ambient, spotColor = eu.emufii.app.ui.theme.ShadowTone.spot)
                .background(if (dark) Night.label else Color.White, shape)
                .navTarget(owner = owner, preferred = true, enabled = visible, shape = shape, ringWidth = 4.dp, ringMax = 7.dp, renew = visible)
                .animateContentSize(tween(MORPH_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            maxItemsInEachRow = if (LocalSkyLayout.current.isCompact) 2 else Int.MAX_VALUE,
        ) {
            buttons.forEachIndexed { i, b ->
                key(b.key) {
                    BarPill(
                        b,
                        enabled = !busy,
                        on = owner.focused && owner.selected == i,
                        modifier = Modifier.navItem(owner, i)
                    ) { owner.selected = i; b.onClick() }
                }
            }
        }
    }
}

@Composable
private fun BarPill(button: BarButton, enabled: Boolean, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = accentUi()
    val ink = if (button.primary) onAccentUi() else MaterialTheme.colorScheme.onSurface
    val fill = when {
        button.primary -> accent
        on -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
    }
    // An arriving button unfolds in place while the bar widens around it.
    var grown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { grown = true }
    val share by animateFloatAsState(if (grown) 1f else 0f, tween(MORPH_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)), label = "bar-pill")
    Row(
        modifier
            .graphicsLayer {
                alpha = share
                scaleX = 0.85f + 0.15f * share
                scaleY = 0.85f + 0.15f * share
            }
            .clip(PillShape)
            .background(fill)
            .alpha(if (enabled) 1f else 0.45f)
            .focusProperties { canFocus = false }
            .tap(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(16.dp)) { button.glyph(this, ink) }
        AnimatedContent(
            targetState = button.label,
            transitionSpec = {
                (fadeIn(tween(MORPH_MS)) + slideInVertically(tween(MORPH_MS)) { it / 3 }) togetherWith
                    (fadeOut(tween(MORPH_MS / 2)) + slideOutVertically(tween(MORPH_MS / 2)) { -it / 3 }) using
                    SizeTransform(clip = false) { _, _ -> tween(MORPH_MS, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)) }
            },
            label = "bar-label"
        ) { label ->
            Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
        }
    }
}

private fun windowShift(view: android.view.View, host: android.view.View?): Offset {
    if (host == null || host.rootView === view.rootView) return Offset.Zero
    val here = IntArray(2).also { view.rootView.getLocationOnScreen(it) }
    val there = IntArray(2).also { host.rootView.getLocationOnScreen(it) }
    return Offset((here[0] - there[0]).toFloat(), (here[1] - there[1]).toFloat())
}

private tailrec fun android.content.Context.activity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.activity()
    else -> null
}

/** Until a frame drawn from now on is latched into this stage's window, and that window's frame has reached the screen. */
internal suspend fun ShelfStage.onScreen() {
    withTimeoutOrNull(ON_SCREEN_MAX_MS) {
        val from = drawn
        val at = latched
        while (drawn == from || latched == at) withFrameMillis { }
    }
    repeat(SHOWN_FRAMES) { withFrameMillis { } }
}

private const val ON_SCREEN_MAX_MS = 500L
private const val SHOWN_FRAMES = 2
private const val ZOOM_HEIGHT = 0.74f
private const val ZOOM_WIDTH = 0.86f
private const val BAR_ROOM = 0.06f
private const val SETTLE_MAX_MS = 1_800L
private const val SETTLE_POLL_MS = 40L
private const val GROW = 1.15f
private const val FROM_NOWHERE = 0.3f
private const val SCRIM = 0.72f
private const val OPEN_DAMPING = 0.8f
private const val LIFT_STIFFNESS = 120f
private const val HANDOFF_FRAMES = 4
private const val FACE_MAX_MS = 700L
private const val OVERLAP_FRAMES = 6
private const val REVEAL_MS = 320
private const val HIDE_MS = 140
private const val FRAME_MS = 520
private const val OPEN_ZOOM = 1.3f
private const val SHUT_MS = 520L
private const val INSERT_TIMEOUT_MS = 7_000L
private const val STICK_SPEED = 2.6f
private const val BAR_IN_MS = 220
private const val BAR_OUT_MS = 140
private const val MORPH_MS = 220
