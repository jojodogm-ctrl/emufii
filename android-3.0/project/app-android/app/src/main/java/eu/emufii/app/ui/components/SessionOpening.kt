package eu.emufii.app.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.KeyEvent
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.dual.PanelStage
import eu.emufii.app.ui.screens.library.CaseZoom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Two screens: the case opens on the panel as a solo launch does. One screen: where it stands in the carousel, else in mid-screen. */
internal enum class OpeningKind { Stacked, Single }

/** The media's hover pose in stage pixels, used when it returns to the case. */
internal class Handover(
    val image: ImageBitmap,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val haloX: Float,
    val haloY: Float,
    val haloSize: Float,
    val haloOpacity: Float,
    val bayGlow: Float,
    val bayWidth: Float?,
    val slotScale: Float = 1f,
)

internal class OpeningRun(
    val kind: OpeningKind,
    private val onBack: () -> Unit,
    val back: Boolean = false,
    val sound: PhysicalBootSound? = null,
) {
    private val main = Handler(Looper.getMainLooper())
    var upperWeb: WebView? = null
    var lowerWeb: WebView? = null
    var upperPage: LaunchPage? = null
    var lowerPage: LaunchPage? = null
    var upperView: FrameLayout? = null
    var lowerView: FrameLayout? = null
    var zoomed: String? = null
    val upperLoaded = CompletableDeferred<Unit>()
    val lowerLoaded = CompletableDeferred<Unit>()
    val upperReady = CompletableDeferred<Unit>()
    val lowerReady = CompletableDeferred<Unit>()
    val handed = CompletableDeferred<String>()
    val ended = CompletableDeferred<Unit>()
    val returned = CompletableDeferred<Unit>()
    val lowerReturned = CompletableDeferred<Unit>()
    var layout: String? = null
    var stageKey: String? = null
    /** One screen: the carousel shows the game's case, which the scene's takes over from and gives back to. */
    var anchored = false
    var playing = false

    /** Observable: the panel's page draws, and darkens the library itself. */
    var lowerLive by mutableStateOf(false)

    val upperBridge = LaunchBridge(
        done = { main.post { ended.complete(Unit) } },
        inserted = { main.post { if (playing) sound?.play() } },
        ready = { main.post {
            val renderer = upperWeb ?: return@post
            renderer.revealLaunchFrame({ upperWeb === renderer }) { upperReady.complete(Unit) }
        } },
        cue = { name -> main.post {
            if (name == "returned") returned.complete(Unit) else if (playing) sound?.cue(name)
        } },
        handover = { data -> main.post { handed.complete(data) } },
    )
    val lowerBridge = LaunchBridge(
        done = {},
        inserted = {},
        ready = { main.post {
            val renderer = lowerWeb ?: return@post
            renderer.revealLaunchFrame({ lowerWeb === renderer }) {
                if (!back) lowerLive = true
                lowerReady.complete(Unit)
            }
        } },
        cue = { name -> main.post { if (name == "returned") lowerReturned.complete(Unit) } },
    )

    // Whichever holds the focus, the WebView or the guard over it, B gives up and nothing reaches the page.
    val keys = View.OnKeyListener { _, code, event ->
        if (code in BACK_KEYS && event.action == KeyEvent.ACTION_UP) onBack()
        true
    }

    fun unzoom() {
        if (zoomed != null && CaseZoom.key == zoomed) CaseZoom.key = null
        zoomed = null
    }

    suspend fun awaitUpper(signal: CompletableDeferred<Unit>) = withTimeoutOrNull(PLAY_WAIT_MS) {
        select {
            signal.onAwait { true }
            ended.onAwait { false }
        }
    } == true
}

@Composable
internal fun OpeningUpper(run: OpeningRun) {
    val context = LocalContext.current
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { viewContext ->
            val page = LaunchPages.takeUpper(context)
            val made = page?.let {
                run.upperPage = it
                it.hand(run.upperBridge, run.stageKey)
                run.upperWeb = it.web
                if (it.loaded) run.upperLoaded.complete(Unit) else it.onLoaded = { run.upperLoaded.complete(Unit) }
                it.onFailed = { run.ended.complete(Unit) }
                it.container
            } ?: launchView(
                viewContext, run.upperBridge,
                onLoaded = { run.upperLoaded.complete(Unit) },
                onFailed = { run.ended.complete(Unit) },
                onCreated = { run.upperWeb = it },
                see = true,
            )
            run.upperWeb?.setOnKeyListener(run.keys)
            // Played back, the page draws from the start but only shows once the host's media stands where it holds
            // its own: hidden by its visibility, Chromium stopped drawing it and its first frame shown was stale.
            if (run.back) made.alpha = HIDDEN
            run.upperView = made
            made
        },
        onRelease = { view ->
            view.alpha = 1f
            view.visibility = View.VISIBLE
            run.upperWeb?.setOnKeyListener(null)
            run.upperWeb = null
            run.upperView = null
            run.upperPage?.takeIf { it.container === view }?.putBack() ?: releaseLaunchView(view)
            run.upperPage = null
        },
    )
}

@Composable
internal fun OpeningLower(run: OpeningRun) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { viewContext ->
            (LaunchPages.takeLower(viewContext)?.let { page ->
                run.lowerPage = page
                page.hand(run.lowerBridge, run.stageKey)
                run.lowerWeb = page.web
                if (page.loaded) run.lowerLoaded.complete(Unit) else page.onLoaded = { run.lowerLoaded.complete(Unit) }
                page.container
            } ?: launchView(
                viewContext, run.lowerBridge,
                onLoaded = { run.lowerLoaded.complete(Unit) },
                onFailed = {},
                onCreated = { run.lowerWeb = it },
                see = true,
            )).also { made ->
                if (run.back) made.alpha = HIDDEN
                run.lowerView = made
            }
        },
        onRelease = { view ->
            view.alpha = 1f
            view.visibility = View.VISIBLE
            run.lowerLive = false
            run.lowerWeb = null
            run.lowerView = null
            run.lowerPage?.takeIf { it.container === view }?.putBack() ?: releaseLaunchView(view)
            run.lowerPage = null
        },
    )
}

internal suspend fun OpeningRun.play(
    context: Context,
    top: View,
    rom: Rom,
    stage: IntSize,
    captureForReturn: Boolean,
    show: (upper: Boolean, lower: Boolean) -> Unit,
): Handover? = coroutineScope {
    val stacked = kind == OpeningKind.Stacked
    val slot = if (stacked) stackedLayout(top, PanelStage.view, rom.libraryKey) else bayLayout(top, rom)
    val layout = slot ?: (if (stacked) stackedLayout(top, PanelStage.view) else bayLayout(top)) ?: return@coroutineScope null
    this@play.layout = layout
    anchored = slot != null
    val key = stackKey(rom, layout)
    stageKey = key
    // Only fetched when the page was not staged: its megabytes of scans cost frames to pass to the page.
    val art = Lazily { artworkOf(context, rom) }
    show(true, stacked)
    if (!awaitUpper(upperLoaded)) return@coroutineScope null
    val upperData = if (upperPage?.staged == key) JSONObject().put("key", key).put("captureForReturn", captureForReturn).toString()
        else {
            val artwork = art.await()
            withContext(Dispatchers.Default) {
                payloadText(stackedPayload(launchPayload(context, rom, artwork), if (stacked) "upper" else "bay", layout, key)
                    .put("captureForReturn", captureForReturn))
            }
        }
    upperWeb?.evaluateJavascript(playScript(upperData), null)
    if (stacked) launch {
        withTimeoutOrNull(LOAD_WAIT_MS) { lowerLoaded.await() } ?: return@launch
        val lowerData = if (lowerPage?.staged == key) JSONObject().put("key", key).toString()
            else {
                val artwork = art.await()
                withContext(Dispatchers.Default) {
                    payloadText(stackedPayload(launchPayload(context, rom, artwork), "lower", layout, key))
                }
            }
        lowerWeb?.evaluateJavascript("window.EmufiiLaunch.play($lowerData);", null)
    }
    if (!awaitUpper(upperReady)) return@coroutineScope null
    val both = stacked && withTimeoutOrNull(LOWER_WAIT_MS) { lowerReady.await() } != null
    if (stacked && !both) show(true, false)
    // The carousel's own case steps aside only once the scene's stands over it, or its place would blink empty.
    if (anchored && (!stacked || both)) {
        CaseZoom.key = rom.libraryKey
        zoomed = rom.libraryKey
        repeat(2) { withFrameNanos { } }
    }
    playing = true
    try {
        upperWeb?.evaluateJavascript("window.EmufiiLaunch.start();", null)
        if (both) lowerWeb?.evaluateJavascript("window.EmufiiLaunch.start();", null)
        withTimeoutOrNull(PLAY_WAIT_MS) { ended.await() }
    } finally {
        playing = false
    }
    if (!handed.isCompleted) return@coroutineScope null
    val data = handed.await()
    withContext(Dispatchers.Default) { parseHandover(data, stage) }
}

/** Both pages built and held at the frame the opening stopped on; true once they are ready to be shown. */
internal suspend fun OpeningRun.playBack(
    context: Context,
    rom: Rom,
    show: (upper: Boolean, lower: Boolean) -> Unit,
): Boolean = coroutineScope {
    val stacked = kind == OpeningKind.Stacked
    val frames = layout ?: return@coroutineScope false
    val key = returnKey(rom, frames)
    stageKey = key
    val art = Lazily { artworkOf(context, rom) }
    show(true, stacked)
    withTimeoutOrNull(LOAD_WAIT_MS) { upperLoaded.await() } ?: return@coroutineScope false
    suspend fun data(page: LaunchPage?, view: String, handover: String): String {
        if (page?.staged == key) return JSONObject().put("key", key).toString()
        val artwork = art.await()
        return withContext(Dispatchers.Default) {
            payloadText(returnPayload(context, rom, artwork, view, frames, key, handover))
        }
    }
    upperWeb?.evaluateJavascript(playScript(data(upperPage, if (stacked) "upper" else "bay", if (stacked || anchored) "top" else "free")), null)
    if (stacked) launch {
        withTimeoutOrNull(LOAD_WAIT_MS) { lowerLoaded.await() } ?: return@launch
        val lowerData = data(lowerPage, "lower", if (anchored) "carousel" else "free")
        lowerWeb?.evaluateJavascript("window.EmufiiLaunch.play($lowerData);", null)
    }
    withTimeoutOrNull(LOAD_WAIT_MS) { upperReady.await() } ?: return@coroutineScope false
    !stacked || withTimeoutOrNull(LOWER_WAIT_MS) { lowerReady.await() } != null
}

/** The scene played backwards, built ahead in the kept pages while the session runs: leaving then only starts it. */
internal suspend fun stageReturn(context: Context, top: View, rom: Rom, layout: String, kind: OpeningKind, anchored: Boolean) {
    val stacked = kind == OpeningKind.Stacked
    val panel = if (stacked) PanelStage.context ?: return else null
    val art = artworkOf(context, rom) ?: return
    val key = returnKey(rom, layout)
    val view = if (stacked) "upper" else "bay"
    val (upper, lower) = withContext(Dispatchers.Default) {
        val upper = payloadText(returnPayload(context, rom, art, view, layout, key, if (stacked || anchored) "top" else "free"))
        val lower = if (!stacked) null else
            payloadText(returnPayload(context, rom, art, "lower", layout, key, if (anchored) "carousel" else "free"))
        upper to lower
    }
    LaunchPages.warm(top.context, panel, rom.console, view)
    LaunchPages.stage(key, upper, lower)
}

private fun returnKey(rom: Rom, layout: String) = "back|" + stackKey(rom, layout)

private fun returnPayload(context: Context, rom: Rom, art: JSONObject?, view: String, layout: String, key: String, handover: String): JSONObject =
    stackedPayload(launchPayload(context, rom, art), view, layout, key).put("reverse", true).put("handover", handover)

private class Lazily<T>(private val load: suspend () -> T) {
    private var value: Any? = Unset
    private val mutex = Mutex()

    @Suppress("UNCHECKED_CAST")
    suspend fun await(): T = mutex.withLock {
        if (value === Unset) value = load()
        value as T
    }

    private object Unset
}

private suspend fun artworkOf(context: Context, rom: Rom): JSONObject? = try {
    shelfArtwork(context, rom)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

private fun parseHandover(data: String, stage: IntSize): Handover? = runCatching {
    val shot = JSONObject(data)
    val uri = shot.optString("image")
    if (!uri.startsWith(PNG_PREFIX)) return null
    val bytes = Base64.decode(uri.substring(PNG_PREFIX.length), Base64.DEFAULT)
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    // The page fills the stage: its pixels, at whatever density it drew them, map straight onto the stage's.
    val kx = stage.width / shot.getDouble("cw").toFloat()
    val ky = stage.height / shot.getDouble("ch").toFloat()
    val halo = shot.optJSONObject("halo")
    val bay = shot.optJSONObject("bay")
    Handover(
        // Uploaded here, off the main thread: drawn first as a plain bitmap, its upload held the hand-over's frame.
        image = (bitmap.copy(android.graphics.Bitmap.Config.HARDWARE, false) ?: bitmap).asImageBitmap(),
        x = shot.getDouble("x").toFloat() * kx,
        y = shot.getDouble("y").toFloat() * ky,
        w = shot.getDouble("w").toFloat() * kx,
        h = shot.getDouble("h").toFloat() * ky,
        haloX = (halo?.optDouble("x")?.toFloat() ?: 0f) * kx,
        haloY = (halo?.optDouble("y")?.toFloat() ?: 0f) * ky,
        haloSize = (halo?.optDouble("size")?.toFloat() ?: 0f) * kx,
        haloOpacity = halo?.optDouble("opacity")?.toFloat() ?: 0f,
        bayGlow = bay?.optDouble("glow")?.toFloat() ?: 0f,
        bayWidth = bay?.optDouble("width")?.toFloat()?.times(kx),
        slotScale = shot.optDouble("slotScale", 1.0).toFloat().takeIf { it.isFinite() && it > 0f && it <= 1f } ?: 1f,
    )
}.getOrNull()

private fun playScript(data: String) =
    "Promise.resolve().then(function(){return window.EmufiiLaunch.play($data);}).then(function(result){if(result!=='cancelled')EmufiiLaunchBridge.complete();},function(){EmufiiLaunchBridge.complete();});"

private val BACK_KEYS = setOf(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE)
internal const val HIDDEN = 0.01f
private const val PNG_PREFIX = "data:image/png;base64,"
private const val LOAD_WAIT_MS = 4_000L
private const val LOWER_WAIT_MS = 1_500L
private const val PLAY_WAIT_MS = 10_000L
