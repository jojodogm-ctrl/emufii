package eu.emufii.app.ui.components

import eu.emufii.app.ui.theme.themeColor

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import eu.emufii.app.R
import eu.emufii.app.artwork.PhysicalManual
import eu.emufii.app.artwork.PhysicalManualStore
import eu.emufii.app.artwork.InvalidManualPdf
import eu.emufii.app.artwork.ManualTooLarge
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.Motion
import eu.emufii.app.ui.Sfx
import eu.emufii.app.ui.nav.NavBack
import eu.emufii.app.ui.nav.NavBumpers
import eu.emufii.app.ui.nav.NavLayer
import eu.emufii.app.ui.rememberAnimationsEnabled
import eu.emufii.app.ui.sky.LocalSkyLayout
import eu.emufii.app.ui.sky.SkyGhostButton
import eu.emufii.app.ui.sky.SkyPlate
import eu.emufii.app.ui.sky.SkyPrimaryButton
import eu.emufii.app.ui.theme.Lift
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme
import eu.emufii.app.ui.theme.LocalEmufiiOledTheme
import eu.emufii.app.ui.theme.Night
import eu.emufii.app.ui.theme.Oled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// The box viewer: the game's case in 3D under the app's own buttons. Open it, take the game out,
// read the booklet, turn it, then play: the game slides under the bottom edge of the screen and the
// launch goes on. Same renderer bundle and local-only WebView as the launch animation.

internal fun physicalInspectUsesCard(console: Console): Boolean = when (console) {
    Console.NES, Console.SNES, Console.N64, Console.DS, Console.THREE_DS, Console.SWITCH, Console.GB, Console.GBA,
    Console.GBC, Console.NGP, Console.NGPC, Console.GAME_GEAR, Console.FDS, Console.MASTER_SYSTEM, Console.MEGA_DRIVE,
    Console.SEGA_32X, Console.NEO_GEO, Console.PS_VITA -> true
    else -> false
}

private class PhysicalInspectRequest(
    val rom: Rom,
    val onPlay: (() -> Unit)?,
    val prepare: (((PreparedPhysicalLaunch?) -> Unit) -> Unit)?,
    val destination: PhysicalLaunchDestination?,
)

internal class PhysicalGameInspector(
    private val open: (Rom, (() -> Unit)?, (((PreparedPhysicalLaunch?) -> Unit) -> Unit)?) -> Unit,
) {
    operator fun invoke(rom: Rom, onPlay: (() -> Unit)?) = open(rom, onPlay, null)

    fun launch(rom: Rom, launcher: PhysicalGameLauncher, launch: suspend () -> Boolean) =
        open(rom, null) { ready -> launcher.prepare(rom, launch, ready) }
}

@Composable
internal fun rememberPhysicalGameInspect(): PhysicalGameInspector {
    val destination = LocalPhysicalLaunchDestination.current
    var request by remember { mutableStateOf<PhysicalInspectRequest?>(null) }
    request?.let { active ->
        key(active) {
            PhysicalGameInspect(request = active, onClose = { if (request === active) request = null })
        }
    }
    return PhysicalGameInspector { rom, onPlay, prepare ->
        if (request == null) request = PhysicalInspectRequest(rom, onPlay, prepare, destination)
    }
}

internal class InspectState(
    val open: Boolean = false,
    val extracted: Boolean = false,
    val manual: Boolean = false,
    val autoRotate: Boolean = false,
)

/**
 * One box viewer page and everything it asks the app for: the scene's state, its sounds, the booklets. The
 * dialog and the shelf's zoom each dress it in their own buttons; [onEvent] gets what only they can answer.
 */
internal class InspectSession(private val main: Handler) {
    var web: WebView? by mutableStateOf(null)
    var loaded by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var state by mutableStateOf(InspectState())
    var importing by mutableStateOf(false)
    internal var finished = false
    internal var shutdown: () -> Unit = {}
    internal var bridge: InspectBridge? = null
    internal var manualStore: PhysicalManualStore? = null

    fun command(script: String) { web?.evaluateJavascript("window.EmufiiInspect && window.EmufiiInspect.$script;", null) }
    fun set(vararg pairs: Pair<String, Boolean>) = command("set(${JSONObject(pairs.toMap())})")

    /** Runs [script] in the page and hands its JSON result back on the main thread. */
    fun evaluate(script: String, onResult: (String?) -> Unit) {
        val view = web ?: return onResult(null)
        view.evaluateJavascript("(function(){ try { return JSON.stringify(window.EmufiiInspect && ($script)); } catch (e) { return null; } })()") { raw ->
            main.post { onResult(raw?.takeUnless { it == "null" }?.let { runCatching { JSONArray("[$it]").getString(0) }.getOrNull() }) }
        }
    }

    fun close() = shutdown()
}

@Composable
internal fun ManualBackHandler(session: InspectSession) {
    val close = { session.set("manual" to false) }
    // The rear panel's window has no back dispatcher, and a BackHandler composed there throws: B reaches it by the pad's route.
    if (androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current != null) BackHandler(enabled = session.state.manual, onBack = close)
    NavBack(enabled = session.state.manual, onBack = close)
}

@Composable
internal fun rememberInspectSession(
    rom: Rom,
    labels: InspectLabels,
    host: String? = null,
    artwork: (suspend (android.content.Context) -> JSONObject)? = null,
    appearancePreview: Boolean = false,
    onEvent: (String, JSONObject) -> Unit,
): InspectSession {
    val context = LocalContext.current
    val main = remember { Handler(Looper.getMainLooper()) }
    val moving = rememberAnimationsEnabled()
    val scope = rememberCoroutineScope()
    val session = remember(rom) { InspectSession(main) }
    val manualStore = remember(rom) { PhysicalManualStore(context) }
    val events by androidx.compose.runtime.rememberUpdatedState(onEvent)

    var manuals by remember(rom) { mutableStateOf<List<PhysicalManual>>(emptyList()) }
    var manualJob by remember(rom) { mutableStateOf<Job?>(null) }
    var manualGeneration by remember(rom) { mutableStateOf(0) }
    var activeManualRequest by remember(rom) { mutableStateOf<Any?>(null) }
    var importGeneration by remember(rom) { mutableStateOf(0) }
    var importRequestId by remember(rom) { mutableStateOf<Any?>(null) }
    var payload by remember(rom) { mutableStateOf<String?>(null) }

    fun cancelManual() { manualGeneration++; manualJob?.cancel(); manualJob = null }
    fun manualReply(data: JSONObject, requestId: Any?) {
        if (session.finished) return
        requestId?.let { data.put("requestId", it) }
        session.web?.evaluateJavascript("window.EmufiiInspect && window.EmufiiInspect.manual($data);", null)
    }
    fun manualError(error: Exception, requestId: Any?) = manualReply(JSONObject().put("error", context.getString(when (error) {
        is ManualTooLarge -> R.string.physical_manual_too_large
        is InvalidManualPdf -> R.string.physical_manual_invalid
        else -> R.string.physical_manual_download_error
    })), requestId)

    session.shutdown = {
        if (!session.finished) {
            session.finished = true
            cancelManual()
            manualStore.close()
            session.web?.evaluateJavascript("window.EmufiiInspect && window.EmufiiInspect.close();", null)
        }
    }

    val manualPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        session.importing = false
        val generation = importGeneration
        val requestId = importRequestId
        if (session.finished || generation != manualGeneration) return@rememberLauncherForActivityResult
        if (uri == null) {
            manualReply(JSONObject().put("error", context.getString(R.string.physical_manual_import_cancelled)), requestId)
        } else {
            // The local copy works immediately; persisted SAF access can refill it after LRU eviction.
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            manualJob = scope.launch {
                try {
                    val (manual, data) = manualStore.importPdf(rom, uri)
                    if (!session.finished && generation == manualGeneration) {
                        manuals = manuals.filterNot { it.id == manual.id } + manual
                        manualReply(data, requestId)
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { if (generation == manualGeneration) manualError(error, requestId) }
            }
        }
    }
    val bridge = remember(session) {
        InspectBridge { json ->
            main.post {
                if (session.finished) return@post
                val event = runCatching { JSONObject(json) }.getOrNull() ?: return@post
                val name = event.optString("event")
                when (name) {
                    "ready" -> session.ready = true
                    "manual-request" -> {
                        cancelManual()
                        val generation = manualGeneration
                        val requestId = event.opt("requestId")?.takeUnless { it == JSONObject.NULL }
                        activeManualRequest = requestId
                        val manual = manuals.firstOrNull { it.id == event.optString("id") }
                        if (manual == null) manualReply(JSONObject().put("error", context.getString(R.string.physical_manual_missing)), requestId)
                        else manualJob = scope.launch {
                            try {
                                val data = manualStore.prepare(manual, rom)
                                if (!session.finished && generation == manualGeneration) manualReply(data, requestId)
                            } catch (timeout: TimeoutCancellationException) { if (generation == manualGeneration) manualError(timeout, requestId) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (error: Exception) { if (generation == manualGeneration) manualError(error, requestId) }
                        }
                    }
                    "manual-cancel" -> if (event.opt("requestId") == activeManualRequest) cancelManual()
                    "manual-import" -> if (!session.importing) {
                        cancelManual()
                        activeManualRequest = event.opt("requestId")?.takeUnless { it == JSONObject.NULL }
                        importRequestId = activeManualRequest
                        importGeneration = manualGeneration
                        session.importing = true
                        try { manualPicker.launch(arrayOf("application/pdf")) }
                        catch (error: Exception) { session.importing = false; manualError(error, importRequestId) }
                    }
                    "state" -> event.optJSONObject("state")?.let {
                        session.state = InspectState(it.optBoolean("open"), it.optBoolean("extracted"), it.optBoolean("manual"), it.optBoolean("autoRotate"))
                    }
                    "cue" -> when (event.optString("name")) {
                        "card-touch" -> Sfx.cardTouch()
                        "card-seat" -> Sfx.cardSeat()
                        "disc-draw" -> Sfx.discDraw()
                    }
                    else -> events(name, event)
                }
            }
        }
    }
    session.bridge = bridge
    session.manualStore = manualStore

    LaunchedEffect(rom) {
        val art = try {
            artwork?.invoke(context) ?: boxArtwork(context, rom)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val found = if (appearancePreview) emptyList() else manualStore.available(rom)
        manuals = found
        // Megabytes of scans as text: written on the main thread, it held a frame of the case's flight.
        payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val data = JSONObject().apply {
                put("console", rom.console.wireName)
                put("title", rom.displayName)
                put("productCode", rom.productCode)
                put("artwork", art ?: JSONObject())
                put("shellColors", eu.emufii.app.artwork.ArtworkStore(context).shellColors(rom).json())
                put("reducedMotion", !moving)
                if (appearancePreview) put("appearancePreview", true)
                host?.let { put("host", it) }
                put("paced", true)
                put("labels", JSONObject().apply {
                    put("inserting", labels.inserting)
                    put("launching", labels.launching)
                })
                put("manuals", JSONArray(found.map { it.json(includeUrl = false) }))
            }
            // A kept page may come from a zoom, which left it unseen and marked as its host's.
            "document.documentElement.style.transition='none';document.documentElement.style.opacity='';" +
                "delete document.body.dataset.host;window.EmufiiInspect.open($data);"
        }
    }
    LaunchedEffect(session.loaded, payload, session.web) {
        val script = payload ?: return@LaunchedEffect
        if (!session.loaded) return@LaunchedEffect
        session.web?.evaluateJavascript(script, null)
    }
    DisposableEffect(session) { onDispose { session.shutdown() } }
    return session
}

/** The page itself, local-only and transparent over [background]; [onFailure] when it cannot run at all. */
@Composable
internal fun InspectView(session: InspectSession, background: Int, onFailure: () -> Unit, modifier: Modifier = Modifier) {
    val failed by androidx.compose.runtime.rememberUpdatedState(onFailure)
    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            FrameLayout(viewContext).apply {
                setBackgroundColor(background)
                val page = InspectPages.take(viewContext)
                val renderer = page.web
                if (renderer == null) {
                    InspectPages.putBack(page)
                    post { failed() }
                } else {
                    page.session = session
                    page.onFailed = { failed() }
                    tag = page
                    session.web = renderer
                    addView(page.container, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    if (page.loaded) session.loaded = true
                }
            }
        },
        onRelease = { container ->
            (container.tag as? InspectPage)?.let { page ->
                if (session.web === page.web) session.web = null
                container.removeView(page.container)
                InspectPages.putBack(page)
            }
        },
    )
}

/**
 * A box viewer page kept between uses, Chromium started and the bundle parsed: made on demand, the zoom waited on
 * the WebView's start and its 20 MB script before the case could open.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class InspectPage(val context: android.content.Context) {
    @Volatile var session: InspectSession? = null
    var onFailed: () -> Unit = {}
    var loaded = false
        private set
    var failed = false
        private set
    var inUse = false
    var web: WebView? = null
        private set
    val container: FrameLayout = FrameLayout(context)

    init {
        // The page is loaded once, so its bridge is injected once: it relays to whichever session holds the page.
        val relay = InspectBridge { json -> session?.bridge?.event(json) }
        val renderer = physicalMediaWebView(context)
        if (renderer == null) failed = true
        else {
            web = renderer
            renderer.settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setSupportMultipleWindows(false)
            }
            renderer.setBackgroundColor(AndroidColor.TRANSPARENT)
            // Touch turns the model; the pad stays on the Compose buttons, never in the page.
            renderer.isFocusable = false
            renderer.isFocusableInTouchMode = false
            renderer.addJavascriptInterface(relay, "EmufiiInspectBridge")
            renderer.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val address = request.url.toString()
                    if (request.method != "GET") return forbiddenResponse()
                    if (isPhysicalMediaImageData(address)) return null
                    session?.manualStore?.response(address)?.let { return it }
                    val path = physicalInspectAssetPath(address) ?: return forbiddenResponse()
                    return try {
                        WebResourceResponse(physicalAssetMime(path), "UTF-8", context.assets.open(path))
                    } catch (_: Exception) { forbiddenResponse() }
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (url != INSPECT_URL || failed) return
                    loaded = true
                    session?.loaded = true
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) fail()
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    fail()
                    return true
                }
            }
            container.addView(renderer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            renderer.loadUrl(INSPECT_URL)
        }
    }

    private fun fail() {
        failed = true
        container.post { onFailed() }
    }

    /** Back from a use: its scene dropped and the last game's name wiped, for the next one to start blank. */
    fun reset() {
        session = null
        onFailed = {}
        inUse = false
        web?.evaluateJavascript(
            "window.EmufiiInspect&&window.EmufiiInspect.close();" +
                "document.getElementById('title').textContent='';document.getElementById('console').textContent='';", null,
        )
    }

    fun destroy() {
        session = null
        onFailed = {}
        (container.parent as? ViewGroup)?.removeView(container)
        web?.let {
            it.removeJavascriptInterface("EmufiiInspectBridge")
            it.stopLoading()
            container.removeView(it)
            it.destroy()
        }
        web = null
    }
}

/** One spare box viewer page per window context: the top screen's activity and the panel's own. */
internal object InspectPages {
    private val pages = ArrayList<InspectPage>()
    private var windows: List<android.content.Context> = emptyList()

    private fun InspectPage.serves(context: android.content.Context) =
        generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.any { it === this.context }

    /** A page made ahead for each of [contexts]' windows; pages of windows gone are dropped. */
    fun warm(contexts: List<android.content.Context>) {
        windows = contexts
        prune()
        for (context in contexts) if (pages.none { it.context === context }) pages += InspectPage(context)
    }

    private fun prune() {
        pages.filter { page -> !page.inUse && (page.failed || windows.none { it === page.context }) }.forEach {
            it.destroy()
            pages.remove(it)
        }
    }

    fun take(context: android.content.Context): InspectPage {
        prune()
        val page = pages.firstOrNull { !it.inUse && !it.failed && it.serves(context) }
            ?: InspectPage(context).also { pages += it }
        page.inUse = true
        return page
    }

    fun putBack(page: InspectPage) {
        prune()
        val kept = !page.failed && windows.any { it === page.context } &&
            pages.none { it !== page && it.context === page.context && !it.inUse }
        if (kept) page.reset()
        else {
            page.destroy()
            pages.remove(page)
        }
    }

    fun clear() {
        windows = emptyList()
        pages.filter { !it.inUse }.forEach { it.destroy() }
        pages.removeAll { !it.inUse }
    }
}

@Composable
private fun PhysicalGameInspect(request: PhysicalInspectRequest, onClose: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val dark = LocalEmufiiDarkTheme.current
    val oled = LocalEmufiiOledTheme.current
    val close = remember(request) { onClose }
    val rom = request.rom
    val isCard = physicalInspectUsesCard(rom.console)
    val moving = rememberAnimationsEnabled()

    var inserting by remember { mutableStateOf(false) }
    var launching by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var prepared by remember { mutableStateOf<PreparedPhysicalLaunch?>(null) }
    var handedOff by remember { mutableStateOf(false) }
    val fade = remember { Animatable(0f) }

    val labels = InspectLabels(
        inserting = stringResource(R.string.physical_launch_inserting),
        launching = stringResource(R.string.physical_launch_launching),
    )
    lateinit var session: InspectSession
    fun finish(play: Boolean, transferred: Boolean = false) {
        if (finished) return
        finished = true
        session.close()
        if (!transferred) prepared?.cancel()
        close()
        if (play && request.destination?.isCurrent != false && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) request.onPlay?.invoke()
    }
    session = rememberInspectSession(rom, labels) { name, _ ->
        when (name) {
            "unavailable" -> finish(play = false)
            "inserted" -> if (inserting && !launching) {
                if (request.prepare == null || prepared?.inserted() == true) launching = true
                else finish(play = false)
            }
        }
    }
    val ready = session.ready
    val state = session.state
    fun command(script: String) = session.command(script)
    fun set(vararg pairs: Pair<String, Boolean>) = session.set(*pairs)

    LaunchedEffect(launching) {
        if (launching) {
            if (request.prepare != null) {
                fade.animateTo(1f, tween(if (moving) 240 else 0))
                if (!finished) {
                    val accepted = prepared?.start(
                        onBlackReady = { handedOff = true; finish(play = false, transferred = true) },
                        onCancelled = { finish(play = false) },
                    ) == true
                    if (!accepted) finish(play = false)
                }
            } else {
                delay(LAUNCH_PAUSE_MS)
                finish(play = true)
            }
        }
    }
    LaunchedEffect(inserting) {
        if (inserting) {
            delay(7_000)
            if (!launching) finish(play = false)
        }
    }
    LaunchedEffect(request) {
        snapshotFlow { request.destination?.isCurrent != false }.first { !it }
        finish(play = false)
    }
    DisposableEffect(request, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE && !session.importing) finish(play = false) }
        lifecycle.addObserver(observer)
        onDispose {
            finished = true
            session.close()
            if (!handedOff) prepared?.cancel()
            lifecycle.removeObserver(observer)
        }
    }

    eu.emufii.app.ui.sky.CanvasDialog(
        onDismissRequest = { finish(play = false) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            dialogWindow?.setWindowAnimations(0)
            dialogWindow?.setBackgroundDrawableResource(android.R.color.black)
            onDispose { }
        }
        NavLayer(onBack = { finish(play = false) }, modifier = Modifier.fillMaxSize()) {
            ManualBackHandler(session)
            // LB / RB turn whatever is in hand, a quarter turn at a time.
            NavBumpers(enabled = ready && !inserting && !state.manual) { step -> Sfx.tick(); command("spin(${step * 0.35f}, 0)") }
            Box(Modifier.fillMaxSize()) {
                InspectView(session, AndroidColor.rgb(238, 244, 250), onFailure = { finish(play = false) }, Modifier.fillMaxSize())
                if (!state.manual) Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    AnimatedVisibility(
                        visible = !inserting,
                        enter = fadeIn(Motion.morph()),
                        exit = fadeOut(Motion.exit()),
                        modifier = Modifier.align(Alignment.TopStart).padding(start = 20.dp, top = 16.dp)
                    ) {
                        SkyGhostButton(
                            label = stringResource(R.string.physical_inspect_back),
                            onClick = { finish(play = false) },
                            icon = { tint -> Canvas(Modifier.size(16.dp)) { drawChevronGlyph(tint) } },
                        )
                    }
                    AnimatedVisibility(
                        visible = !inserting,
                        enter = fadeIn(Motion.morph()) + slideInVertically(Motion.morph()) { it / 2 },
                        exit = fadeOut(Motion.exit()) + slideOutVertically(Motion.exit()) { it / 2 },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp)
                    ) {
                        SkyPlate(
                            shape = RoundedCornerShape(30.dp),
                            lift = Lift.floating,
                            fill = when {
                                eu.emufii.app.ui.frost() != null -> null
                                oled && dark -> Oled.plate
                                dark -> Night.panel
                                else -> Color.White
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                                maxItemsInEachRow = if (LocalSkyLayout.current.isCompact) 2 else Int.MAX_VALUE,
                            ) {
                                SkyGhostButton(
                                    label = stringResource(if (state.open) R.string.physical_inspect_close else R.string.physical_inspect_open),
                                    onClick = { set("open" to !state.open) },
                                    enabled = ready,
                                    icon = { tint -> Canvas(Modifier.size(18.dp)) { drawBoxGlyph(tint) } },
                                )
                                SkyGhostButton(
                                    label = stringResource(
                                        when {
                                            state.extracted -> R.string.physical_inspect_put_back
                                            isCard -> R.string.physical_inspect_take_card
                                            else -> R.string.physical_inspect_take_disc
                                        }
                                    ),
                                    onClick = { set("extracted" to !state.extracted, "manual" to false) },
                                    enabled = ready && state.open,
                                    icon = { tint -> Canvas(Modifier.size(18.dp)) { if (isCard) drawCardGlyph(tint) else drawDiscGlyph(tint) } },
                                )
                                SkyGhostButton(
                                    label = stringResource(if (state.manual) R.string.physical_inspect_manual_close else R.string.physical_inspect_manual),
                                    onClick = { set("manual" to !state.manual) },
                                    enabled = ready && state.open,
                                    icon = { tint -> Canvas(Modifier.size(18.dp)) { drawBookGlyph(tint) } },
                                )
                                SkyGhostButton(
                                    label = stringResource(R.string.physical_inspect_rotate),
                                    onClick = { Sfx.toggle(); set("autoRotate" to !state.autoRotate) },
                                    enabled = ready,
                                    icon = { tint -> Canvas(Modifier.size(18.dp)) { drawRotateGlyph(tint, on = state.autoRotate) } },
                                )
                                if (request.onPlay != null || request.prepare != null) {
                                    SkyPrimaryButton(
                                        label = stringResource(R.string.physical_inspect_play),
                                        onClick = {
                                            val preflight = request.prepare
                                            if (preflight == null) {
                                                Sfx.confirm()
                                                inserting = true
                                                command("insert()")
                                            } else if (!preparing && !inserting) {
                                                preparing = true
                                                preflight { ticket ->
                                                    preparing = false
                                                    if (finished || request.destination?.isCurrent == false || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) ticket?.cancel()
                                                    else if (ticket != null) {
                                                        prepared = ticket
                                                        Sfx.confirm()
                                                        inserting = true
                                                        command("insert()")
                                                    }
                                                }
                                            }
                                        },
                                        enabled = ready && !preparing && !inserting,
                                        preferred = true,
                                        icon = { tint -> Canvas(Modifier.size(16.dp)) { drawPlayGlyph(tint) } },
                                    )
                                }
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = inserting,
                        enter = fadeIn(Motion.morph()),
                        exit = fadeOut(Motion.exit()),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp)
                    ) {
                        Text(
                            if (launching) labels.launching else labels.inserting,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = STATUS_INK,
                        )
                    }
                }
                if (request.prepare != null && launching) {
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.background(Color.Black))
                }
            }
        }
    }
}

internal class InspectLabels(
    val inserting: String,
    val launching: String,
)

internal class InspectBridge(private val onEvent: (String) -> Unit) {
    @JavascriptInterface fun event(json: String) { onEvent(json) }
}

internal fun physicalAssetMime(path: String): String = when (path.substringAfterLast('.')) {
    "html" -> "text/html"
    "js", "mjs" -> "application/javascript"
    "css" -> "text/css"
    "json", "gltf" -> "application/json"
    "glb" -> "model/gltf-binary"
    "wasm" -> "application/wasm"
    "png" -> "image/png"
    "webp" -> "image/webp"
    "jpg", "jpeg" -> "image/jpeg"
    else -> "application/octet-stream"
}

private fun forbiddenResponse() = WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))

/** One trusted app origin for scene, PDF.js worker and explicitly granted manual responses. */
internal fun physicalInspectAssetPath(address: String): String? {
    val url = runCatching { java.net.URI(address) }.getOrNull() ?: return null
    if (url.scheme != "https" || url.rawAuthority != "appassets.androidplatform.net" || url.rawQuery != null || url.rawFragment != null) return null
    val path = url.rawPath?.removePrefix("/") ?: return null
    if (!path.startsWith("physical-media/") || path.startsWith("physical-media/manual/") ||
        path.split('/').any { it.isBlank() || it == "." || it == ".." } || '%' in path || '\\' in path) return null
    return path
}

private const val INSPECT_URL = "https://appassets.androidplatform.net/physical-media/inspect.html"
private const val LAUNCH_PAUSE_MS = 350L

/** The scene's page is always light, so its caption ink is too. */
private val STATUS_INK: Color get() = themeColor("physical-game.status-ink", 0xFF6B8197)

private fun DrawScope.glyphStroke() = Stroke(width = size.minDimension * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)

internal fun DrawScope.drawBoxGlyph(color: Color) {
    val s = size.minDimension
    val stroke = glyphStroke()
    val outline = Path().apply {
        moveTo(s * 0.12f, s * 0.35f); lineTo(s * 0.5f, s * 0.16f); lineTo(s * 0.88f, s * 0.35f)
        lineTo(s * 0.88f, s * 0.68f); lineTo(s * 0.5f, s * 0.87f); lineTo(s * 0.12f, s * 0.68f); close()
    }
    drawPath(outline, color, style = stroke)
    drawLine(color, Offset(s * 0.12f, s * 0.35f), Offset(s * 0.5f, s * 0.54f), stroke.width, StrokeCap.Round)
    drawLine(color, Offset(s * 0.88f, s * 0.35f), Offset(s * 0.5f, s * 0.54f), stroke.width, StrokeCap.Round)
    drawLine(color, Offset(s * 0.5f, s * 0.54f), Offset(s * 0.5f, s * 0.87f), stroke.width, StrokeCap.Round)
}

internal fun DrawScope.drawCardGlyph(color: Color) {
    val s = size.minDimension
    val stroke = glyphStroke()
    drawRoundRect(
        color,
        topLeft = Offset(s * 0.25f, s * 0.12f),
        size = androidx.compose.ui.geometry.Size(s * 0.5f, s * 0.76f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(s * 0.1f),
        style = stroke
    )
    drawLine(color, Offset(s * 0.37f, s * 0.3f), Offset(s * 0.63f, s * 0.3f), stroke.width, StrokeCap.Round)
    drawLine(color, Offset(s * 0.37f, s * 0.72f), Offset(s * 0.63f, s * 0.72f), stroke.width, StrokeCap.Round)
}

internal fun DrawScope.drawDiscGlyph(color: Color) {
    val s = size.minDimension
    val stroke = glyphStroke()
    drawCircle(color, radius = s * 0.38f, center = Offset(s * 0.5f, s * 0.5f), style = stroke)
    drawCircle(color, radius = s * 0.1f, center = Offset(s * 0.5f, s * 0.5f), style = stroke)
}

internal fun DrawScope.drawBookGlyph(color: Color) {
    val s = size.minDimension
    val stroke = glyphStroke()
    val left = Path().apply {
        moveTo(s * 0.5f, s * 0.2f); lineTo(s * 0.22f, s * 0.14f); lineTo(s * 0.14f, s * 0.2f)
        lineTo(s * 0.14f, s * 0.84f); lineTo(s * 0.5f, s * 0.88f)
    }
    val right = Path().apply {
        moveTo(s * 0.5f, s * 0.2f); lineTo(s * 0.78f, s * 0.14f); lineTo(s * 0.86f, s * 0.2f)
        lineTo(s * 0.86f, s * 0.84f); lineTo(s * 0.5f, s * 0.88f)
    }
    drawPath(left, color, style = stroke)
    drawPath(right, color, style = stroke)
    drawLine(color, Offset(s * 0.5f, s * 0.2f), Offset(s * 0.5f, s * 0.88f), stroke.width, StrokeCap.Round)
}

internal fun DrawScope.drawRotateGlyph(color: Color, on: Boolean) {
    val s = size.minDimension
    val stroke = glyphStroke()
    drawArc(
        color,
        startAngle = -50f, sweepAngle = if (on) 300f else 250f, useCenter = false,
        topLeft = Offset(s * 0.14f, s * 0.14f),
        size = androidx.compose.ui.geometry.Size(s * 0.72f, s * 0.72f),
        style = stroke
    )
    val head = Path().apply {
        moveTo(s * 0.86f, s * 0.12f); lineTo(s * 0.86f, s * 0.38f); lineTo(s * 0.6f, s * 0.38f)
    }
    drawPath(head, color, style = stroke)
}

internal fun DrawScope.drawPlayGlyph(color: Color) {
    val s = size.minDimension
    val triangle = Path().apply {
        moveTo(s * 0.28f, s * 0.16f); lineTo(s * 0.84f, s * 0.5f); lineTo(s * 0.28f, s * 0.84f); close()
    }
    drawPath(triangle, color)
}

internal fun DrawScope.drawChevronGlyph(color: Color) {
    val s = size.minDimension
    val chevron = Path().apply {
        moveTo(s * 0.62f, s * 0.18f); lineTo(s * 0.3f, s * 0.5f); lineTo(s * 0.62f, s * 0.82f)
    }
    drawPath(chevron, color, style = glyphStroke())
}
