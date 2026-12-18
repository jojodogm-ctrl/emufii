package eu.emufii.app.ui.components

import eu.emufii.app.ui.screens.library.drawSlidersGlyph
import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.system.Os
import android.system.OsConstants
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import eu.emufii.app.ui.notify.Notices
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.withResumed
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.doOnAttach
import eu.emufii.app.R
import eu.emufii.app.artwork.PhysicalMediaArtwork
import eu.emufii.app.library.Rom
import eu.emufii.app.library.EmulatorLaunchGuard
import eu.emufii.app.library.EmulatorPick
import eu.emufii.app.library.GameOverrides
import eu.emufii.app.library.Console
import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.handoff.LaunchMaskBridge
import eu.emufii.app.handoff.LaunchMaskTicket
import eu.emufii.app.ui.MotionHold
import eu.emufii.app.ui.OverAll
import eu.emufii.app.ui.dual.DualOverlay
import eu.emufii.app.ui.dual.PanelStage
import eu.emufii.app.ui.screens.awaitShelfIdle
import eu.emufii.app.ui.screens.library.CaseZoom
import eu.emufii.app.ui.screens.library.shelfModel
import eu.emufii.app.ui.dual.LocalScreenMode
import eu.emufii.app.ui.dual.ScreenMode
import eu.emufii.app.ui.nav.NavLayer
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream

private class PhysicalLaunchRequest(
    val rom: Rom,
    val reducedMotion: Boolean,
    val keepPanelShade: Boolean,
    val destination: PhysicalLaunchDestination,
    val launch: suspend () -> Boolean,
    alreadyInserted: Boolean,
) {
    val gate = PhysicalLaunchGate()
    val handoff = PhysicalLaunchHandoff(alreadyInserted)
    var launching by mutableStateOf(false)
    var mask: LaunchMaskTicket? = null
    var useMask = true
    var sound: PhysicalBootSound? = null
    var prepared: PreparedPhysicalLaunch? = null
    var onPrepared: ((PreparedPhysicalLaunch?) -> Unit)? = null
    var onBlackReady: (() -> Unit)? = null
    var onCancelled: (() -> Unit)? = null
    var valid = true
    val blackReady = CompletableDeferred<Unit>()
    val panelBlackReady = CompletableDeferred<Unit>()
}

internal class PhysicalGameLauncher(
    val keepsPanelShade: Boolean,
    private val start: (Rom, Boolean, Boolean, suspend () -> Boolean, ((PreparedPhysicalLaunch?) -> Unit)?) -> Unit,
) {
    operator fun invoke(rom: Rom, keepPanelShade: Boolean = false, launch: suspend () -> Boolean) =
        start(rom, false, keepPanelShade, launch, null)

    /** The carousel or the box viewer already played the insertion. */
    fun inserted(rom: Rom, launch: suspend () -> Boolean) = start(rom, true, false, launch, null)

    fun prepare(rom: Rom, launch: suspend () -> Boolean, onReady: (PreparedPhysicalLaunch?) -> Unit) =
        start(rom, true, false, launch, onReady)
}

/** [carousel]: launched from the library's row of cases, where one screen's launch opens the case in its slot. */
@Composable
internal fun rememberPhysicalGameLaunch(carousel: Boolean = false): PhysicalGameLauncher {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val destination = LocalPhysicalLaunchDestination.current
    var request by remember { mutableStateOf<PhysicalLaunchRequest?>(null) }
    var choice by remember { mutableStateOf<PhysicalLaunchRequest?>(null) }
    var reserved by remember { mutableStateOf<PhysicalLaunchRequest?>(null) }
    fun cancel(pending: PhysicalLaunchRequest) {
        pending.valid = false
        if (request === pending) request = null
        if (reserved === pending) reserved = null
        if (choice === pending) choice = null
        pending.mask?.close()
        pending.gate.cancel()
        pending.handoff.cancel()
        pending.sound?.release()
        val preparedCallback = pending.onPrepared
        pending.onPrepared = null
        preparedCallback?.invoke(null)
        val cancelledCallback = pending.onCancelled
        pending.onCancelled = null
        cancelledCallback?.invoke()
    }
    fun deliver(pending: PhysicalLaunchRequest) {
        val preparedCallback = pending.onPrepared
        pending.onPrepared = null
        if (preparedCallback == null) {
            request = pending
        } else {
            reserved = pending
            val sound = PhysicalBootSound(context.applicationContext, pending.rom.console).also { it.prepare() }
            pending.sound = sound
            val prepared = PreparedPhysicalLaunch(
                isCurrent = { pending.valid && pending.destination.isCurrent && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) },
                playSound = sound::play,
                transfer = { onBlackReady, onCancelled ->
                    if (reserved === pending && pending.valid && pending.destination.isCurrent) {
                        pending.onBlackReady = onBlackReady
                        pending.onCancelled = onCancelled
                        reserved = null
                        request = pending
                        true
                    } else false
                },
                release = { cancel(pending) },
            )
            pending.prepared = prepared
            preparedCallback(prepared)
        }
    }
    val accept: (PhysicalLaunchRequest, Boolean) -> Unit = { pending, useMask ->
        choice = null
        if (pending.destination.isCurrent && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            pending.useMask = useMask
            deliver(pending)
        } else cancel(pending)
    }
    Leaving(choice) { pending ->
        // Folding away, its buttons still take a press: only the choice still asked answers it.
        val asked = { choice === pending }
        PromptCard(
            rom = pending.rom,
            title = stringResource(R.string.physical_mask_permission_title),
            sub = pending.rom.displayName,
            body = stringResource(R.string.physical_mask_permission_body),
            choices = listOf(
                PromptChoice(stringResource(R.string.physical_mask_turn_on), { drawSlidersGlyph(it) }, {
                    if (asked()) {
                        cancel(pending)
                        eu.emufii.app.azahar.AzaharLauncher(context).openAccessibilitySettings()
                    }
                }, primary = true),
                PromptChoice(stringResource(R.string.physical_mask_normal), { drawPlayGlyph(it) }, { if (asked()) accept(pending, false) }),
            ),
            hints = listOf("A" to stringResource(R.string.panel_hint_choose), "B" to stringResource(R.string.common_cancel)),
            onDismiss = { cancel(pending) },
        )
    }
    request?.let { active ->
        key(active) {
            PhysicalGameLaunch(
                request = active,
                carousel = carousel,
                onFinish = {
                    if (request === active && !active.launching) {
                        if (active.gate.finish { active.destination.isCurrent } &&
                            active.handoff.begin(active.destination.isCurrent &&
                                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))) {
                            active.launching = true
                        } else {
                            cancel(active)
                        }
                    }
                },
                onCancel = { cancel(active) },
            )
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                reserved?.prepared?.cancel()
                choice?.let(::cancel)
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            reserved?.prepared?.cancel()
            choice?.let(::cancel)
        }
    }
    // The first WebView of a process loads Chromium into it: done once before A, not on it. It holds the main thread
    // for a quarter of a second, so it waits for the player to rest: done while browsing, the row stopped mid-move.
    LaunchedEffect(carousel) {
        if (warmed || !physicalMediaWebViewAvailable) return@LaunchedEffect
        // Chromium's own package, its dex and its library, loaded off the main thread: only its start is left to it.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { WebSettings.getDefaultUserAgent(context) } }
        // The library already warms the launch and inspection pages it will reuse.
        if (!carousel) {
            lifecycle.awaitShelfIdle(WARM_DELAY_MS)
            if (!warmed) runCatching { physicalMediaWebView(context)?.destroy() }
        }
    }
    LaunchedEffect(reserved) {
        val pending = reserved ?: return@LaunchedEffect
        snapshotFlow { pending.destination.isCurrent }.first { !it }
        pending.prepared?.cancel()
    }
    return PhysicalGameLauncher((request ?: choice)?.keepPanelShade == true) { rom, skipScene, keepPanelShade, launch, onReady ->
        if (request == null && choice == null && reserved == null && destination?.isCurrent == true) {
            val reduced = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
                !physicalMediaWebViewAvailable || !SettingsStore.get(context).boxOpening.value
            // A console with no box modelled has nothing to slide into the machine: straight to the black hand-off.
            val pending = PhysicalLaunchRequest(rom, reduced || skipScene || rom.console !in CASED_CONSOLES,
                keepPanelShade, destination, launch, alreadyInserted = skipScene)
            pending.onPrepared = onReady
            pending.useMask = EmulatorPick.leavesApp(context, rom)
            if (!pending.useMask || LaunchMaskBridge.controller != null) deliver(pending)
            else choice = pending
        } else onReady?.invoke(null)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PhysicalGameLaunch(request: PhysicalLaunchRequest, carousel: Boolean, onFinish: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val sound = remember(request) { request.sound ?: PhysicalBootSound(context.applicationContext, request.rom.console).also { request.sound = it } }
    val finish = remember(request) { onFinish }
    val cancel = remember(request) { { sound.release(); onCancel() } }
    val main = remember { Handler(Looper.getMainLooper()) }
    var payload by remember(request) { mutableStateOf<JSONObject?>(null) }
    var loaded by remember(request) { mutableStateOf(false) }
    var playing by remember(request) { mutableStateOf(false) }
    var web by remember(request) { mutableStateOf<WebView?>(null) }
    var upperPage by remember(request) { mutableStateOf<LaunchPage?>(null) }
    var prepared by remember(request) { mutableStateOf<LaunchPages.Prepared?>(null) }
    // Two screens: the case opens on the panel and its media rises onto the top screen to go in there.
    val dual = LocalScreenMode.current == ScreenMode.Dual
    val top = LocalView.current
    val stackedFrames = remember(request) {
        if (dual && request.rom.console in STACKED_CONSOLES) stackedLayout(top, PanelStage.view) else null
    }
    val stacked = stackedFrames != null
    var lower by remember(request) { mutableStateOf<WebView?>(null) }
    var lowerLoaded by remember(request) { mutableStateOf(false) }
    var upperReady by remember(request) { mutableStateOf(false) }
    var lowerReady by remember(request) { mutableStateOf(false) }
    val live = { request.destination.isCurrent && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
    val bridge = remember(request) {
        LaunchBridge(
            done = { main.post { if (!request.launching) finish() } },
            inserted = { main.post { if (live() && request.handoff.inserted()) sound.play() } },
            ready = { main.post {
                val renderer = web ?: return@post
                renderer.revealLaunchFrame({ web === renderer && request.valid && !request.launching }) { upperReady = true }
            } },
            cue = { name -> main.post {
                if (live() && !request.launching) sound.cue(name)
            } },
        )
    }
    // Both screens' sizes and the carousel slot, taken once from the same places the library stages the scene from:
    // the same layout gives the same key, and the staged scene starts as it is.
    val carouselScene = carousel && !request.reducedMotion && request.rom.console in STACKED_CONSOLES
    val slot = remember(request) {
        if (!carouselScene) null else if (stacked) stackedLayout(top, PanelStage.view, request.rom.libraryKey) else bayLayout(top, request.rom)
    }
    val layout = remember(request) {
        slot ?: stackedFrames ?: if (carouselScene) bayLayout(top) else null
    }
    val bay = !stacked && layout != null
    val overLibrary = stacked || bay
    val inCarousel = slot != null
    val stageKey = layout?.let { stackKey(request.rom, it) }
    var lowerPage by remember(request) { mutableStateOf<LaunchPage?>(null) }
    var lowerDropped by remember(request) { mutableStateOf(false) }
    val lowerBridge = remember(request) {
        LaunchBridge(done = {}, inserted = {}, ready = { main.post {
            val renderer = lower ?: return@post
            renderer.revealLaunchFrame({ lower === renderer && request.valid && !request.launching && !lowerDropped }) { lowerReady = true }
        } })
    }
    val skip = {
        if (!request.launching) {
            if (playing && web != null) web?.evaluateJavascript(
                "if(window.EmufiiLaunch){window.EmufiiLaunch.skip();}else{EmufiiLaunchBridge.complete();}", null,
            ) else finish()
        }
    }

    DisposableEffect(request, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> if (request.handoff.pause()) cancel()
                Lifecycle.Event.ON_RESUME -> if (request.handoff.resume()) cancel()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            request.valid = false
            request.gate.cancel()
            request.mask?.close()
            if (request.handoff.departed) sound.finishAnimation() else sound.release()
            request.handoff.cancel()
            request.onCancelled?.invoke()
            lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(request) {
        snapshotFlow { request.destination.isCurrent }.first { !it }
        cancel()
    }
    LaunchedEffect(request, request.launching) {
        if (!request.launching) return@LaunchedEffect
        if (withTimeoutOrNull(1_500) {
                request.blackReady.await()
                if (dual && PanelStage.view?.isAttachedToWindow == true) request.panelBlackReady.await()
                true
            } != true) {
            cancel()
            return@LaunchedEffect
        }
        request.onBlackReady?.let { callback ->
            request.onBlackReady = null
            callback()
        }
        if (request.useMask) {
        val target = EmulatorPick.targetFor(context, request.rom.console, request.rom)
        if (target == null) {
            Notices.error(context.getString(R.string.err_not_installed, request.rom.console.label))
            cancel()
            return@LaunchedEffect
        }
        request.mask = runCatching {
            LaunchMaskBridge.prepare(target, request.rom.console, runCatching { context.display?.displayId }.getOrNull() ?: 0,
                request.rom.uri.toString(), cancel)
        }.getOrNull()
        val mask = request.mask
        if (mask == null || !mask.awaitVisible()) {
            Notices.error(context.getString(R.string.physical_mask_unavailable))
            cancel()
            return@LaunchedEffect
        }
        }
        val mask = request.mask
        withFrameNanos { }
        withFrameNanos { }
        val allowed = {
            request.handoff.preparing && request.destination.isCurrent &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        if (!allowed()) { cancel(); return@LaunchedEffect }
        val accepted = try {
            val result = withTimeoutOrNull(30_000) {
                EmulatorLaunchGuard.during(allowed, request.handoff::starting,
                    target = { actual -> !request.useMask || actual != null && mask?.starting(actual) == true },
                    displayId = mask?.displayId, launched = { main.post { mask?.launched() } }) { request.launch() }
            }
            if (result == null) Notices.error(context.getString(R.string.err_launch))
            result == true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Notices.error(error.message ?: context.getString(R.string.err_launch))
            false
        }
        val launched = accepted && request.handoff.accepted {
            if (request.rom.console == Console.THREE_DS) sound.play()
        }
        if (!launched) {
            cancel()
            return@LaunchedEffect
        }
        sound.finishAnimation()
        delay(if (request.useMask) 8_000 else 4_000)
        if (request.handoff.expire()) {
            Notices.error(context.getString(R.string.err_launch))
            cancel()
        }
    }
    LaunchedEffect(request) {
        if (request.reducedMotion) {
            lifecycle.withResumed { finish() }
            return@LaunchedEffect
        }
        sound.prepare()
    }
    LaunchedEffect(request, upperReady) {
        if (request.reducedMotion) return@LaunchedEffect
        delay(if (upperReady || overLibrary) 11_000 else 7_000)
        if (!request.launching) finish()
    }
    LaunchedEffect(request) {
        if (request.reducedMotion) return@LaunchedEffect
        // A staged page already holds the art: built again, its JSON held the main thread over the scene's first frames.
        if (stageKey != null && LaunchPages.isStaged(stageKey, stacked) &&
            withTimeoutOrNull(STAGED_READY_MS) { snapshotFlow { upperReady && (!stacked || lowerReady) }.first { it } } != null) return@LaunchedEffect
        // Made while the player rested on the game, or still being made: awaited rather than made a second time.
        if (stageKey != null) LaunchPages.preparedFor(request.rom.uri.toString(), stageKey)?.let {
            prepared = it
            return@LaunchedEffect
        }
        val artwork = try {
            if (overLibrary) shelfArtwork(context, request.rom) else PhysicalMediaArtwork.load(context, request.rom)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        payload = artwork ?: JSONObject()
    }
    LaunchedEffect(loaded, payload, web, prepared) {
        if (!loaded || request.launching || (overLibrary && upperReady)) return@LaunchedEffect
        // Staged while the player browsed: the key alone starts it, no art to send or decode.
        val staged = stageKey != null && upperPage?.staged == stageKey
        val made = prepared
        val art = payload
        if (art == null && !staged && made == null) return@LaunchedEffect
        val data = when {
            made != null -> made.upper
            staged && art == null -> JSONObject().put("key", stageKey).toString()
            // Megabytes of base64: written off the main thread, where they held the library's frames.
            !overLibrary -> withContext(Dispatchers.Default) { payloadText(launchPayload(context, request.rom, art)) }
            else -> {
                val frames = layout ?: return@LaunchedEffect
                withContext(Dispatchers.Default) { payloadText(stackedPayload(launchPayload(context, request.rom, art), if (bay) "bay" else "upper", frames, stageKey!!)) }
            }
        }
        if (request.launching) return@LaunchedEffect
        playing = true
        web?.evaluateJavascript(
            "Promise.resolve().then(function(){return window.EmufiiLaunch.play($data);}).then(function(result){if(result!=='cancelled')EmufiiLaunchBridge.complete();},function(){EmufiiLaunchBridge.complete();});",
            null,
        )
    }
    LaunchedEffect(lowerLoaded, payload, lower, prepared) {
        val frames = layout ?: return@LaunchedEffect
        if (!stacked || !lowerLoaded || request.launching || lowerReady || lowerDropped) return@LaunchedEffect
        val made = prepared?.lower
        val below = if (made != null) made
        else if (payload == null && lowerPage?.staged == stageKey) JSONObject().put("key", stageKey).toString()
        else {
            val art = payload ?: return@LaunchedEffect
            withContext(Dispatchers.Default) { payloadText(stackedPayload(launchPayload(context, request.rom, art), "lower", frames, stageKey!!)) }
                .also { if (request.launching) return@LaunchedEffect }
        }
        lower?.evaluateJavascript("window.EmufiiLaunch.play($below);", null)
    }
    // Both scenes hold their first frame until the other has one: started apart, the media crossed the hinge late.
    LaunchedEffect(upperReady) {
        if (!overLibrary || !upperReady) return@LaunchedEffect
        val both = bay || withTimeoutOrNull(LOWER_WAIT_MS) { snapshotFlow { lowerReady }.first { it } } != null
        if (request.launching) return@LaunchedEffect
        // The carousel's own case steps aside only once the scene's stands over it, or its place would blink empty.
        if (both && inCarousel) {
            if (stacked) lower?.let { page ->
                page.animate().alpha(1f).setDuration(CASE_REVEAL_MS).start()
                delay(CASE_REVEAL_MS)
            }
            if (request.launching) return@LaunchedEffect
            CaseZoom.key = request.rom.libraryKey
            repeat(2) { withFrameNanos { } }
        }
        web?.evaluateJavascript("window.EmufiiLaunch.start();", null)
        // Late, the panel's scene is dropped and the carousel keeps its case: started once built, it opened a second
        // case over the one still standing there.
        if (stacked && both) {
            val dim = if (request.keepPanelShade) "0" else ""
            lower?.evaluateJavascript("window.EmufiiLaunch.start($dim);", null)
        }
        else if (stacked) lower?.let { page ->
            lowerDropped = true
            page.visibility = View.INVISIBLE
            page.evaluateJavascript("window.EmufiiLaunch.cancel();", null)
        }
    }
    DisposableEffect(request) {
        val restore = SessionCartridge.coverForLaunch(request.rom)
        // The library under the scene holds still and hides its cursor: every frame goes to the scene.
        if (overLibrary) {
            MotionHold.held = true
            eu.emufii.app.ui.nav.Nav.lifted = true
        }
        onDispose {
            restore?.invoke()
            if (inCarousel && CaseZoom.key == request.rom.libraryKey) CaseZoom.key = null
            if (overLibrary) {
                MotionHold.held = false
                eu.emufii.app.ui.nav.Nav.lifted = false
            }
        }
    }
    if (dual) DualOverlay {
        if (request.launching || (stacked && request.reducedMotion)) {
            LaunchBlackout { if (request.valid) request.panelBlackReady.complete(Unit) }
        } else if (stacked) {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { viewContext ->
                        // The page made while browsing, else one made now: the launch is only slower without it.
                        LaunchPages.takeLower(viewContext)?.let { page ->
                            lowerPage = page
                            page.hand(lowerBridge, stageKey)
                            lower = page.web?.apply { if (inCarousel) alpha = HIDDEN }
                            if (page.loaded) lowerLoaded = true else page.onLoaded = { lowerLoaded = true }
                            page.container
                        } ?: launchView(viewContext, lowerBridge, onLoaded = { lowerLoaded = true }, onFailed = { },
                            onCreated = { lower = it.apply { if (inCarousel) alpha = HIDDEN } }, see = true)
                    },
                    onRelease = { view ->
                        lower?.apply { animate().cancel(); alpha = 1f }
                        lower = null
                        lowerPage?.takeIf { it.container === view }?.putBack() ?: releaseLaunchView(view)
                    },
                )
            }
        }
    }
    val upper: @Composable () -> Unit = {
        NavLayer(onBack = { cancel() }, modifier = Modifier.fillMaxSize()) {
        if (request.launching || request.reducedMotion) {
            LaunchBlackout { if (request.valid) request.blackReady.complete(Unit) }
        } else {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                val page = if (overLibrary) LaunchPages.takeUpper(context) else null
                upperPage = page
                val made = page?.let {
                    it.hand(bridge, stageKey)
                    web = it.web
                    if (it.loaded) loaded = true else it.onLoaded = { loaded = true }
                    it.onFailed = { main.post { finish() } }
                    it.container
                } ?: launchView(viewContext, bridge, onLoaded = { loaded = true }, onFailed = { main.post { finish() } }, onCreated = { web = it }, see = overLibrary)
                made.also { view ->
                    (view.getChildAt(0) as? WebView)?.setOnKeyListener { _, code, event ->
                        when (code) {
                            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK -> {
                                if (event.action == KeyEvent.ACTION_UP) cancel()
                                true
                            }
                            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_ENTER -> {
                                if (event.action == KeyEvent.ACTION_UP) skip()
                                true
                            }
                            else -> false
                        }
                    }
                }
            },
            onRelease = { view ->
                web = null
                upperPage?.takeIf { it.container === view }?.putBack() ?: releaseLaunchView(view)
            },
        )
        }
        }
    }
    // Over the library itself, in the app's window, which stays there under the scene, darkened.
    if (overLibrary) OverAll(upper) else eu.emufii.app.ui.sky.CanvasDialog(
        onDismissRequest = { cancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        eu.emufii.app.ui.QuietSemantics()
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            dialogWindow?.setWindowAnimations(0)
            dialogWindow?.setBackgroundDrawableResource(android.R.color.black)
            onDispose { }
        }
        upper()
    }
}

@Composable
private fun LaunchBlackout(onCommitted: () -> Unit) {
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
        View(context).apply {
            setBackgroundColor(Color.BLACK)
            doOnAttach { view -> view.viewTreeObserver.registerFrameCommitCallback(onCommitted) }
        }
    })
}

/** What the launch page is given: the game, its art, and the labels of the single-screen scene. */
internal fun launchPayload(context: android.content.Context, rom: Rom, artwork: JSONObject?): JSONObject = JSONObject().apply {
    put("console", rom.console.wireName)
    put("title", rom.displayName)
    put("productCode", rom.productCode)
    put("artwork", artwork ?: JSONObject())
    put("holdBlack", true)
    put("paced", true)
    put("labels", JSONObject().apply {
        put("skip", context.getString(R.string.physical_launch_skip))
        put("opening", context.getString(R.string.physical_launch_opening))
        put("inserting", context.getString(R.string.physical_launch_inserting))
        put("launching", context.getString(R.string.physical_launch_launching))
    })
}

/** One screen's share of a two-screen launch, held at its first frame until both are ready. */
internal fun stackedPayload(base: JSONObject, view: String, layout: String, key: String): JSONObject = base.apply {
    put("view", view)
    put("holdStart", true)
    put("dim", PHYSICAL_LAUNCH_DIM.toDouble())
    put("layout", JSONObject(layout))
    put("key", key)
    val art = optJSONObject("artwork")
    if (view == "upper") {
        // The upper page only needs the label and the cover it can use if that label fails to load.
        if (art != null) put("artwork", JSONObject().apply {
            art.opt("media")?.let { put("media", it) }
            val face = if (art.has("front")) "front" else "full"
            art.opt(face)?.let { put(face, it) }
        })
    } else {
        put("hideControls", true)
        // The whole sleeve is only cut up for the faces that have no scan of their own.
        if (art != null && listOf("front", "back", "spine").all(art::has)) {
            put("artwork", JSONObject(art, art.keys().asSequence().filter { it != "full" }.toList().toTypedArray()))
        }
    }
}

/**
 * [payload] as JSON, its art written as it stands: run through org.json, megabytes of base64 were escaped character
 * by character, a third of a second on the Thor. A string that needs escaping still goes through it.
 */
internal fun payloadText(payload: JSONObject): String {
    val art = payload.optJSONObject("artwork") ?: return payload.toString()
    val rest = JSONObject(payload, payload.keys().asSequence().filter { it != "artwork" }.toList().toTypedArray()).toString()
    val out = StringBuilder(rest.length + art.length() * 96 + 256)
    out.append(rest, 0, rest.length - 1)
    if (rest.length > 2) out.append(',')
    out.append("\"artwork\":{")
    art.keys().asSequence().forEachIndexed { i, name ->
        if (i > 0) out.append(',')
        out.append(JSONObject.quote(name)).append(':')
        when (val raw = art.opt(name)) {
            is String -> {
                val value = LaunchArt.address(raw)
                if (value.all { it in ' '..'~' && it != '"' && it != '\\' }) out.append('"').append(value).append('"') else out.append(JSONObject.quote(value))
            }
            else -> out.append(raw.toString())
        }
    }
    return out.append("}}").toString()
}

internal fun stackKey(rom: Rom, layout: String): String = "${rom.uri}|${layout.hashCode()}"

/**
 * One screen laid out as a two-screen launch's panel: the app's own view, the carousel slot of its selected case and
 * the row's camera, which follows the selection off the middle. Without a game, the bay centres its own case.
 */
internal fun bayLayout(top: View, rom: Rom? = null): String? {
    val lower = launchScreen(top) ?: return null
    if (rom != null && !lower.withCarousel(top, rom.libraryKey)) return null
    return JSONObject().put("lower", lower).toString()
}

internal fun stackedLayout(top: View, panel: View?, carouselKey: String? = null): String? {
    val above = launchScreen(top) ?: return null
    val below = launchScreen(panel ?: return null) ?: return null
    if (carouselKey != null && !below.withCarousel(panel, carouselKey)) return null
    return JSONObject().put("lower", below).put("upper", above).toString()
}

private fun launchScreen(view: View): JSONObject? {
    if (view.width <= 0 || view.height <= 0) return null
    val density = view.resources.displayMetrics.density
    return JSONObject().put("w", view.width / density).put("h", view.height / density)
}

private fun JSONObject.withCarousel(view: View, key: String): Boolean {
    if (CaseZoom.rowsShown <= 0 || CaseZoom.anchorKey != key) return false
    val slot = CaseZoom.anchor?.takeIf { it.height > 0f } ?: return false
    val row = CaseZoom.shelf?.takeIf { it.height > 0f } ?: return false
    if (!row.contains(slot.center)) return false
    val origin = IntArray(2).also(view::getLocationInWindow)
    val density = view.resources.displayMetrics.density
    val eyeX = CaseZoom.rowEye.takeIf { it.isFinite() }?.let { row.left + it } ?: row.center.x
    put("slot", JSONObject()
        .put("cx", (slot.center.x - origin[0]) / density)
        .put("bottom", (slot.bottom - origin[1]) / density)
        .put("size", slot.height / density))
    put("eye", JSONObject()
        .put("x", (eyeX - origin[0]) / density)
        .put("y", (row.center.y - origin[1]) / density)
        .put("h", row.height * CaseZoom.rowDepth / density))
    return true
}

internal class LaunchBridge(
    private val done: () -> Unit,
    private val inserted: () -> Unit,
    private val ready: () -> Unit = {},
    private val cue: (String) -> Unit = {},
    private val handover: (String) -> Unit = {},
) {
    @JavascriptInterface fun complete() { done() }
    @JavascriptInterface fun inserted() { inserted.invoke() }
    @JavascriptInterface fun ready() { ready.invoke() }
    @JavascriptInterface fun cue(name: String) { cue.invoke(name) }
    @JavascriptInterface fun handover(data: String) { handover.invoke(data) }
}

/** The local-only WebView the scene plays in: no network, no files, only the packaged renderer. */
@SuppressLint("SetJavaScriptEnabled")
internal fun launchView(
    viewContext: Context,
    bridge: Any,
    onLoaded: () -> Unit,
    onFailed: () -> Unit,
    onCreated: (WebView) -> Unit,
    see: Boolean = false,
): FrameLayout = FrameLayout(viewContext).apply {
    setBackgroundColor(if (see) Color.TRANSPARENT else Color.BLACK)
    val renderer = physicalMediaWebView(viewContext)
    if (renderer == null) post { onFailed() }
    else {
        onCreated(renderer)
        renderer.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
        }
        renderer.setBackgroundColor(Color.TRANSPARENT)
        // Over the library, nothing of the page may show before its scene has drawn a frame.
        if (see) renderer.visibility = View.INVISIBLE
        renderer.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                android.util.Log.d("PhysicalLaunch", "${message.messageLevel()} ${message.message()} @${message.lineNumber()}")
                return true
            }
        }
        renderer.addJavascriptInterface(bridge, "EmufiiLaunchBridge")
        renderer.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val address = request.url.toString()
                // WebView also intercepts data: images; let native-prepared artwork
                // decode normally. Embedded GLB blob: images do not invoke this callback.
                if (isPhysicalMediaImageData(address)) return null
                LaunchArt.served(address)?.let { (mime, data) -> return WebResourceResponse(mime, null, java.io.ByteArrayInputStream(data)) }
                val path = physicalAssetPath(address)
                if (path == null) return blockedResponse()
                return try {
                    val mime = when (path.substringAfterLast('.')) {
                        "html" -> "text/html"
                        "js" -> "application/javascript"
                        "css" -> "text/css"
                        "json", "gltf" -> "application/json"
                        "glb" -> "model/gltf-binary"
                        "png" -> "image/png"
                        "webp" -> "image/webp"
                        "jpg", "jpeg" -> "image/jpeg"
                        else -> "application/octet-stream"
                    }
                    WebResourceResponse(mime, "UTF-8", viewContext.assets.open(path))
                } catch (_: Exception) { blockedResponse() }
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (url.substringBefore('#') == LAUNCH_URL) onLoaded()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) onFailed()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                onFailed()
                return true
            }
        }
        addView(renderer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        renderer.loadUrl(if (see) "$LAUNCH_URL#stacked" else LAUNCH_URL)
        renderer.requestFocus()
    }
}

internal fun releaseLaunchView(container: FrameLayout) {
    (container.getChildAt(0) as? WebView)?.let {
        it.removeJavascriptInterface("EmufiiLaunchBridge")
        it.stopLoading()
        container.removeView(it)
        it.destroy()
    }
}

/** Both the library's case and the launch scene need the same model for a seamless handoff. */
internal val STACKED_CONSOLES = Console.entries.filterNot { shelfModel(it).startsWith("retail-") }.toSet()
internal val CASED_CONSOLES = STACKED_CONSOLES
private const val LOWER_WAIT_MS = 1_500L
private const val CASE_REVEAL_MS = 64L
/** How long a staged page has to answer before the launch builds its scene anew: it answers within a frame or two. */
private const val STAGED_READY_MS = 1_000L
internal const val PHYSICAL_LAUNCH_DIM = 0.6f
private const val WARM_DELAY_MS = 4_000L
private var warmed = false

// This WebView build aborts the host process on 16 KiB pages, even with a minimal local page.
internal fun supportsPhysicalMediaWebView(provider: String?, version: String?, pageSize: Long): Boolean =
    provider != null && !(provider == "com.google.android.webview" && version == "124.0.6367.219" && pageSize == 16_384L)

internal val physicalMediaWebViewAvailable: Boolean by lazy {
    try {
        val provider = WebView.getCurrentWebViewPackage()
        supportsPhysicalMediaWebView(provider?.packageName, provider?.versionName, Os.sysconf(OsConstants._SC_PAGESIZE))
    } catch (_: Exception) {
        false
    }
}

internal fun physicalMediaWebView(context: Context): WebView? {
    if (!physicalMediaWebViewAvailable) return null
    return try {
        WebView(context).also { warmed = true }
    } catch (_: Exception) {
        null
    }
}

private const val LAUNCH_URL = "https://emufii-launch.local/physical-media/index.html"

private fun blockedResponse() = WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
