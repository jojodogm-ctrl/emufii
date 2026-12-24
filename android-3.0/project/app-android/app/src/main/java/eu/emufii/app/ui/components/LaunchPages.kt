package eu.emufii.app.ui.components

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.core.view.doOnAttach
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import eu.emufii.app.ImageWork
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.PhysicalMediaArtwork
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.screens.library.FACE_ASPECT
import eu.emufii.app.ui.screens.library.ShelfFaces
import eu.emufii.app.ui.screens.library.ShelfInk
import eu.emufii.app.ui.screens.library.shelfModel
import eu.emufii.app.ui.screens.library.usesShelfIcon
import eu.emufii.app.ui.screens.library.withSpine
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The scans a launch's scene prints on its case: the very faces the carousel's case wears, cut and cropped by the
 * shelf, so that the scene's case and the shelf's are the same box where one takes over from the other.
 */
internal suspend fun shelfArtwork(context: Context, rom: Rom): JSONObject {
    val key = rom.libraryKey
    val store = ArtworkStore(context)
    val choice = store.chosenFor(rom)
    val spineChoice = store.spineFor(rom)
    val sleeve = ShelfFaces.sleeveFor(key)?.takeIf { it.choice == choice && it.spineChoice == spineChoice }
    val printed = sleeve?.sources ?: ShelfFaces.printedFor(key, choice, spineChoice)
    val faces = sleeve?.faces ?: printed.orEmpty()
    val art = PhysicalMediaArtwork.withCartridgeLabel(context, rom, PhysicalMediaArtwork.loadAsShelf(context, rom, faces, printed)).let {
        // The shelf's own spine went through the same choice when its sleeve was cut.
        if ("spine" in faces && it.has("spine")) it else it.withSpine(context, rom, printed?.get("front"))
    }
    if (rom.console.usesShelfIcon || art.has("full")) return art
    val face = !art.has("front") || !art.has("back")
    val spine = !art.has("spine")
    if (!face && !spine) return art
    return withContext(ImageWork) {
        val ink = ShelfInk(context)
        JSONObject(art, art.keys().asSequence().toList().toTypedArray()).apply {
            if (face) put("inkFace", PhysicalMediaArtwork.encode(ink.face(rom, FACE_ASPECT.getValue(shelfModel(rom.console)))))
            if (spine) put("inkSpine", PhysicalMediaArtwork.encode(ink.spine(rom)))
        }
    }
}

/** The scans of a case no shelf stands behind, its spine picked as the shelf picks one. */
internal suspend fun boxArtwork(context: Context, rom: Rom): JSONObject =
    PhysicalMediaArtwork.withCartridgeLabel(context, rom, PhysicalMediaArtwork.load(context, rom)).withSpine(context, rom)

internal fun WebView.revealLaunchFrame(isCurrent: () -> Boolean, onReady: () -> Unit) {
    doOnAttach {
        if (!isCurrent()) return@doOnAttach
        postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                if (!isAttachedToWindow || !isCurrent()) return
                visibility = View.VISIBLE
                onReady()
            }
        })
    }
}

/** Hands the page's calls to whichever launch holds the page now. */
internal class RelayBridge {
    var target: LaunchBridge? = null
    var staged: (String, Boolean) -> Unit = { _, _ -> }

    @JavascriptInterface fun complete() { target?.complete() }
    @JavascriptInterface fun ready() { target?.ready() }
    @JavascriptInterface fun staged(key: String, ready: Boolean) { staged.invoke(key, ready) }
    @JavascriptInterface fun cue(name: String) { target?.cue(name) }
    @JavascriptInterface fun handover(data: String) { target?.handover(data) }
}

/** A two-screen launch page kept between launches, its WebView started and its models parsed beforehand. */
internal class LaunchPage(val context: Context) {
    val bridge = RelayBridge()
    var web: WebView? = null
        private set
    var loaded = false
        private set
    var failed = false
        private set
    var onLoaded: () -> Unit = {}
    var onFailed: () -> Unit = {}
    var inUse = false
    /** The key of the scene waiting at its first frame in this page, staged for the selected game. */
    var staged: String? = null
        private set
    private var staging: String? = null
    private var preloaded: Console? = null

    val container: FrameLayout = launchView(
        context, bridge,
        onLoaded = { loaded = true; onLoaded() },
        onFailed = { failed = true; onFailed() },
        onCreated = { web = it },
        see = true,
    )

    fun preload(console: Console, view: String) {
        if (!loaded || preloaded == console) return
        preloaded = console
        web?.evaluateJavascript("window.EmufiiLaunch&&window.EmufiiLaunch.preload('${console.wireName}','$view');", null)
    }

    fun stage(key: String, data: String) {
        if (inUse || staged == key || staging == key || !LaunchArt.availableFor(data)) return
        staged = null
        staging = key
        web?.evaluateJavascript("window.EmufiiLaunch&&window.EmufiiLaunch.play(Object.assign($data,{staged:true}));", null)
    }

    private var priming: ViewGroup? = null
    private var primed = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    init {
        bridge.staged = { key, ready -> main.post {
            if (inUse || staging != key) return@post
            staging = null
            if (ready) {
                staged = key
                prime()
            }
        } }
    }

    /**
     * Drawn once with its staged scene, under the window's own opaque content, in the window it will show in: a page's
     * first frame on screen took WebView 30 to 60 ms on the RenderThread on the Thor, and the first launch froze on it.
     * Done while the player rests on the game, the late frame is a still one. Covered rather than faded: faded, a
     * WebView is drawn through a layer, not the way it will be shown.
     */
    private fun prime() {
        val renderer = web ?: return
        if (primed || inUse || failed || container.parent != null) return
        val decor = decor() ?: return
        primed = true
        priming = decor
        renderer.visibility = View.VISIBLE
        decor.addView(container, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        renderer.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                if (priming !== decor) return
                var frames = PRIME_FRAMES
                val tick = object : android.view.Choreographer.FrameCallback {
                    override fun doFrame(nanos: Long) {
                        if (--frames > 0 && priming != null) android.view.Choreographer.getInstance().postFrameCallback(this) else endPrime()
                    }
                }
                android.view.Choreographer.getInstance().postFrameCallback(tick)
            }
        })
        main.postDelayed({ endPrime() }, PRIME_MAX_MS)
    }

    /** Out of the window again, hidden as a kept page waits. */
    fun endPrime() {
        val host = priming ?: return
        priming = null
        host.removeView(container)
        if (!inUse) web?.visibility = View.INVISIBLE
    }

    private fun decor(): ViewGroup? {
        if (context === eu.emufii.app.ui.dual.PanelStage.context) return eu.emufii.app.ui.dual.PanelStage.view?.rootView as? ViewGroup
        var host = context
        while (host !is android.app.Activity && host is android.content.ContextWrapper) host = host.baseContext
        return (host as? android.app.Activity)?.window?.decorView as? ViewGroup
    }

    /**
     * The page to a launch of [key]. A scene staged here for another game is dropped first: finishing its build as
     * the launch took the page, it answered ready for the launch's own scene, which started before it was drawn.
     */
    fun hand(target: LaunchBridge, key: String?) {
        if (!loaded || (key != null && staged == key)) {
            bridge.target = target
            return
        }
        staged = null
        staging = null
        bridge.target = null
        web?.evaluateJavascript("window.EmufiiLaunch&&window.EmufiiLaunch.cancel();") { if (inUse) bridge.target = target }
    }

    /** Back from a launch: its scene dropped, hidden again, out of the window it was shown in. */
    fun putBack() {
        inUse = false
        staged = null
        staging = null
        LaunchPages.freed++
        bridge.target = null
        onLoaded = {}
        onFailed = {}
        web?.visibility = View.INVISIBLE
        web?.evaluateJavascript("window.EmufiiLaunch&&window.EmufiiLaunch.cancel();", null)
        (container.parent as? ViewGroup)?.removeView(container)
    }

    fun destroy() {
        // A staging acknowledgement can already be queued on the main thread when the library closes.
        web = null
        staging = null
        staged = null
        bridge.target = null
        bridge.staged = { _, _ -> }
        onLoaded = {}
        onFailed = {}
        main.removeCallbacksAndMessages(null)
        endPrime()
        (container.parent as? ViewGroup)?.removeView(container)
        releaseLaunchView(container)
    }
}

/**
 * The top and panel pages, made while the library is on two screens. A launch that finds them ready only has
 * the game's art to load: without them it waited on Chromium, a 16 MB script and the models, two seconds.
 */
internal object LaunchPages {
    private var upper: LaunchPage? = null
    private var lower: LaunchPage? = null

    /** Counts pages handed back after a launch, unstaged: the selected game's scene is staged in them again. */
    var freed by androidx.compose.runtime.mutableIntStateOf(0)

    fun warm(top: Context, panel: Context?, console: Console?, view: String = "upper") {
        val above = upper?.takeIf { it.context === top && !it.failed } ?: run {
            upper?.takeUnless { it.inUse }?.destroy()
            LaunchPage(top).also { upper = it }
        }
        val below = panel?.let { context ->
            lower?.takeIf { it.context === context && !it.failed } ?: run {
                lower?.takeUnless { it.inUse }?.destroy()
                LaunchPage(context).also { lower = it }
            }
        }
        if (console != null) {
            above.preloadWhenLoaded(console, view)
            below?.preloadWhenLoaded(console, "lower")
        }
        // A scene asked for before its page was made.
        wanted?.let { (key, upperData, lowerData) ->
            above.stageWhenLoaded(key, upperData)
            if (lowerData != null) below?.stageWhenLoaded(key, lowerData)
        }
    }

    private fun LaunchPage.preloadWhenLoaded(console: Console, view: String) {
        if (inUse) return
        if (loaded) preload(console, view) else onLoaded = { preload(console, view) }
    }

    /** The selected game's scene built in both pages, waiting at its first frame for A. */
    fun stage(key: String, upperData: String, lowerData: String?, keep: Boolean = false) {
        if (keep) wanted = Triple(key, upperData, lowerData)
        upper?.stageWhenLoaded(key, upperData)
        if (lowerData != null) lower?.stageWhenLoaded(key, lowerData)
    }

    private fun LaunchPage.stageWhenLoaded(key: String, data: String) {
        if (inUse || failed) return
        if (loaded) stage(key, data) else {
            val before = onLoaded
            onLoaded = { before(); stage(key, data) }
        }
    }

    /** The selected game's scene data, art encoded and payloads written, made as soon as the player rests on it. */
    class Prepared(val key: String, val upper: String, val lower: String?) {
        fun available() = LaunchArt.availableFor(upper) && (lower == null || LaunchArt.availableFor(lower))
    }

    private var prepared: Prepared? = null
    private var wanted: Triple<String, String, String?>? = null
    private var preparing: Pair<String, kotlinx.coroutines.Deferred<Prepared?>>? = null

    fun prepared(key: String): Prepared? = prepared?.takeIf { it.key == key && it.available() }

    /** [make]'s result for [uri], kept for the launch; a press meanwhile awaits it. */
    suspend fun prepare(uri: String, make: suspend () -> Prepared?): Prepared? {
        val job = kotlinx.coroutines.CompletableDeferred<Prepared?>()
        preparing = uri to job
        try {
            return make()?.also { prepared = it }.also { job.complete(it) }
        } finally {
            job.complete(null)
            if (preparing?.second === job) preparing = null
        }
    }

    /** The data made for [key], awaited when its game is still being prepared: the press then does not make it twice. */
    suspend fun preparedFor(uri: String, key: String): Prepared? {
        prepared(key)?.let { return it }
        val pending = preparing?.takeIf { it.first == uri }?.second ?: return null
        return pending.await()?.takeIf { it.key == key && it.available() }
    }

    fun isStaged(key: String, lowerToo: Boolean): Boolean = upper?.staged == key && (!lowerToo || lower?.staged == key)

    fun takeUpper(top: Context): LaunchPage? = upper?.takeIf { !it.inUse && !it.failed && it.context === top }?.also { it.endPrime(); it.inUse = true }

    fun takeLower(panel: Context): LaunchPage? = lower?.takeIf { !it.inUse && !it.failed && it.context === panel }?.also { it.endPrime(); it.inUse = true }

    fun clear() {
        prepared = null
        wanted = null
        // A session's media goes back into its case through them when it is left.
        if (SessionCartridge.ticket != null) return
        upper?.takeUnless { it.inUse }?.destroy()
        lower?.takeUnless { it.inUse }?.destroy()
        if (upper?.inUse != true) upper = null
        if (lower?.inUse != true) lower = null
    }
}

private const val PRIME_FRAMES = 4
private const val PRIME_MAX_MS = 1_500L
