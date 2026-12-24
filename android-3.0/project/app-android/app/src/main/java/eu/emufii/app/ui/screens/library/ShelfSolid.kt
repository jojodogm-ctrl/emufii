package eu.emufii.app.ui.screens.library

import android.hardware.display.DisplayManager
import android.view.TextureView
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.Image
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.decode.BitmapFactoryDecoder
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.COVER_REQUEST_PX
import eu.emufii.app.artwork.FACE_FETCH_PX
import eu.emufii.app.artwork.EshopTemplates
import eu.emufii.app.artwork.PhysicalImages
import eu.emufii.app.artwork.MissingArtwork
import eu.emufii.app.artwork.forEachArtwork
import eu.emufii.app.artwork.keepTileArt
import eu.emufii.app.artwork.knownTileArt
import eu.emufii.app.artwork.PhysicalMediaArtwork
import eu.emufii.app.artwork.switchSleeveFits
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.secondscreen.watchDisplays
import eu.emufii.app.settings.SettingsStore
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberShelfStage(animated: Boolean, kept: Boolean = false): ShelfStage {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val stage = remember(animated) { (if (kept) ShelfKeeper.take(animated) else null) ?: ShelfStage(context.applicationContext, animated) }
    DisposableEffect(stage, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> stage.stop()
                Lifecycle.Event.ON_RESUME -> stage.start()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (kept) ShelfKeeper.park(stage) else stage.release()
        }
    }
    return stage
}

/** The library's shelf outlives its page for a while: built again on the way back, every sleeve was decoded and uploaded anew. */
private object ShelfKeeper {
    private var parked: ShelfStage? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val drop = Runnable {
        parked?.release()
        parked = null
    }

    fun take(animated: Boolean): ShelfStage? {
        val stage = parked?.takeIf { it.animated == animated } ?: return null
        parked = null
        main.removeCallbacks(drop)
        return stage
    }

    fun park(stage: ShelfStage) {
        stage.stop()
        parked?.takeIf { it !== stage }?.release()
        parked = stage
        main.removeCallbacks(drop)
        main.postDelayed(drop, KEEP_MS)
    }

    private const val KEEP_MS = 180_000L
}

@Composable
internal fun ShelfView(stage: ShelfStage, modifier: Modifier) {
    val host = LocalView.current
    DisposableEffect(stage, host) {
        val manager = host.context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        fun updateRate() = stage.setRefreshRate(host.display?.refreshRate ?: 60f)
        updateRate()
        val listener = manager.watchDisplays(::updateRate)
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    key(stage) {
        AndroidView(
            factory = { context ->
                TextureView(context).apply {
                    isOpaque = false
                    stage.attach(this)
                    val filament = surfaceTextureListener
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                            filament?.onSurfaceTextureAvailable(surface, width, height)
                        }

                        override fun onSurfaceTextureSizeChanged(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                            filament?.onSurfaceTextureSizeChanged(surface, width, height)
                        }

                        override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture): Boolean =
                            filament?.onSurfaceTextureDestroyed(surface) ?: true

                        override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) {
                            filament?.onSurfaceTextureUpdated(surface)
                            stage.latch()
                        }
                    }
                }
            },
            modifier = if (stage.lifting || !stage.animated) modifier else modifier
                .clipToBounds()
                .layout { measurable, constraints ->
                    val side = if (constraints.hasBoundedWidth) constraints.maxWidth / 16 else 0
                    stage.overscan = side
                    val surface = measurable.measure(constraints.offset(horizontal = 2 * side))
                    layout(surface.width - 2 * side, surface.height) { surface.place(-side, 0) }
                },
        )
    }
}

/**
 * Feeds the stage the catalogue sleeve or a provider cover. Front, back and
 * spine come from the lot the box viewer opens, a side it lacks already borrowed from the closest one.
 */
@Composable
internal fun ShelfCoverFeed(rom: Rom, stage: ShelfStage, turnable: Boolean = true, lots: List<ShelfLot>? = null) {
    val context = LocalContext.current
    val canTurn by rememberUpdatedState(turnable)
    DisposableEffect(stage, rom.libraryKey) {
        val key = rom.libraryKey
        stage.attachCoverFeed(key)
        onDispose { stage.detachCoverFeed(key) }
    }
    val apiKey by remember(context) { SettingsStore.get(context).steamGridDbKey }.collectAsState()
    val artRevision by ArtworkStore.revision.collectAsState()
    val shellRevision by ArtworkStore.shellRevision.collectAsState()
    val store = stage.artworkStore
    LaunchedEffect(rom, stage, shellRevision) { stage.refreshBoxColor(rom) }
    LaunchedEffect(rom.libraryKey, rom.emufiiEdition, rom.displayName, stage, lots, apiKey, artRevision, stage.requests[rom.libraryKey]) {
        val key = rom.libraryKey
        stage.localCoversChecked(key, false)
        stage.adopt(rom)
        val editions = lots ?: ShelfReleases.of(rom) ?: run {
            ShelfReleases.warm(context, listOf(rom))
            ShelfReleases.of(rom).orEmpty()
        }
        val scan = ShelfPrint(editions, rom.emufiiEdition, choice = store.chosenFor(rom), spine = store.spineFor(rom), title = rom.displayName)
        if (stage.hasPrint(key, scan)) return@LaunchedEffect
        if (stage.hasJacket(key, scan)) {
            snapshotFlow { canTurn && !stage.scrolling() || !stage.hasJacket(key, scan) }.first { it }
            if (stage.hasPrint(key, scan)) return@LaunchedEffect
        }
        val awaitDetails: suspend () -> Unit = { snapshotFlow { canTurn && !stage.scrolling() }.first { it } }
        val sides = editions.firstOrNull { "back" in it || "spine" in it }
        var fallbackJacket: ShelfSleeve? = null
        suspend fun showFallback(model: String, localOnly: Boolean): Boolean {
            val fallback = scan.copy(fallback = model)
            if (stage.hasPrint(key, fallback)) return true
            if (fallbackJacket?.print == fallback) return true
            val image = fetch(context, model, FACE_FETCH_PX, localOnly = localOnly, alternatePx = COVER_REQUEST_PX) ?: return false
            val whole = rom.console == Console.SWITCH && !switchSleeveFits(image.width, image.height)
            val jacket = stage.cutSleeve(rom, mapOf("front" to image), mapOf("front" to model), null, fallback,
                jacketOnly = sides != null, whole = whole)
            fallbackJacket = jacket
            stage.showSleeve(key, jacket)
            return true
        }
        val printed = readShelfLots(editions, scan.choice, beforeRemote = {
            if (scan.choice == null && stage.needsFront(key)) {
                val saved = store.cachedFor(rom) ?: knownTileArt(rom.uri)?.remote
                PhysicalMediaArtwork.fallbackUrls(context, rom, saved).any { showFallback(it, localOnly = true) }
            }
            stage.localCoversChecked(key, true)
        }) { lot, localOnly ->
            printLot(context, stage, key, rom, lot, scan, localOnly, awaitDetails) ?: run {
                delay(1_000)
                printLot(context, stage, key, rom, lot, scan, localOnly, awaitDetails) == true || stage.hasJacket(key, scan)
            }
        }
        if (printed) return@LaunchedEffect
        val fronts = PhysicalMediaArtwork.fallbackFronts(context, rom, apiKey)
        val model = fronts.firstOrNull { showFallback(it, localOnly = false) }
        if (model != null) {
            keepTileArt(rom, model)
            if (stage.hasPrint(key, scan.copy(fallback = model))) return@LaunchedEffect
        }
        if (sides == null || fallbackJacket == null && !stage.needsFront(key)) return@LaunchedEffect
        val jacket = fallbackJacket ?: ShelfSleeve(emptyMap(), emptyMap(), null, jacketOnly = true)
        printLot(context, stage, key, rom, sides.filterKeys { it == "back" || it == "spine" },
            jacket.print ?: scan, false, awaitDetails, jacket)
    }
}

private fun localShelfModel(context: Context, url: String, px: Int, alternatePx: Int? = null): Any? {
    if (url.startsWith("content://")) return try {
        context.contentResolver.openAssetFileDescriptor(android.net.Uri.parse(url), "r")?.use { url }
    } catch (_: java.io.FileNotFoundException) { null } catch (_: SecurityException) { null }
    if (url.startsWith("file:")) return url.takeIf { android.net.Uri.parse(it).path?.let(::File)?.isFile == true }
    if (url.startsWith("/")) return url.takeIf { File(it).isFile }
    val reduced = PhysicalImages.model(context, url, px, alternatePx)
    if (reduced is File) return reduced
    return SingletonImageLoader.get(context).diskCache?.openSnapshot(url)?.use { url }
}

internal suspend fun readShelfLots(
    lots: List<ShelfLot>, choice: String? = null, beforeRemote: suspend () -> Unit = {},
    read: suspend (ShelfLot, Boolean) -> Boolean,
): Boolean {
    if (choice != null) {
        val edition = lots.firstOrNull { choice in it["front"].orEmpty() } ?: lots.firstOrNull().orEmpty()
        val chosen = edition + ("front" to listOf(choice))
        if (read(chosen, true)) return true
        beforeRemote()
        if (read(chosen, false)) return true
    }
    if (lots.any { read(it, true) }) return true
    if (choice == null) beforeRemote()
    return lots.any { read(it, false) }
}

/**
 * One lot on the case; false when its hosts refused every front and wrap, for the next lot to be tried; null when a
 * face could not be reached, to be printed again later rather than swapped for another edition.
 */
private suspend fun printLot(
    context: Context, stage: ShelfStage, key: String, rom: Rom, lot: ShelfLot, print: ShelfPrint,
    localFrontOnly: Boolean, awaitDetails: suspend () -> Unit, fallback: ShelfSleeve? = null,
): Boolean? {
    val switch = rom.console == Console.SWITCH
    val scans = mutableMapOf<String, Bitmap>()
    val sources = mutableMapOf<String, String>()
    val unreached = mutableSetOf<String>()
    suspend fun read(slot: String, px: Int, localOnly: Boolean = false) {
        if (slot in sources) return
        val checkTemplate = switch && (slot == "front" || slot == "full")
        for (url in lot[slot].orEmpty()) {
            val chosen = slot == "front" && url == print.choice
            if (!chosen && checkTemplate && EshopTemplates.known(context, url)) continue
            val bitmap = fetch(context, url, px, keep = false, localOnly = localOnly)
            if (bitmap == null) {
                if (!localOnly && !MissingArtwork.contains(context, url)) unreached += slot
                continue
            }
            if (slot == "spine" && minOf(bitmap.width, bitmap.height) * 2 > maxOf(bitmap.width, bitmap.height)) {
                bitmap.freeLater()
                continue
            }
            if (!chosen && switch && slot != "spine" && !switchSleeveFits(bitmap.width, bitmap.height, wrap = slot == "full")) {
                bitmap.freeLater()
                continue
            }
            if (!chosen && checkTemplate && withContext(eu.emufii.app.ImageWork) { EshopTemplates.looksLikeTemplate(bitmap, wrap = slot == "full") }) {
                EshopTemplates.mark(context, url)
                bitmap.freeLater()
                continue
            }
            sources[slot] = url
            scans[slot] = bitmap
            unreached -= slot
            return
        }
    }

    fun releaseScans() {
        scans.values.forEach { it.freeLater() }
        scans.clear()
    }
    try {
        var jacket = fallback ?: ShelfFaces.jacketFor(key, lot, print)
        if (jacket == null) {
            read("front", FACE_FETCH_PX, localFrontOnly)
            if ("front" !in scans && !(localFrontOnly && print.choice != null && lot["front"] == listOf(print.choice))) {
                read("full", WRAP_PX, localFrontOnly)
            }
            if (scans.isEmpty()) return if (unreached.isEmpty()) false else null
            read("spine", SPINE_PX, localOnly = true)
            if ("spine" !in scans) read("full", WRAP_PX, localOnly = true)
            jacket = stage.cutSleeve(rom, scans, sources, null, print, jacketOnly = true)
            releaseScans()
        }
        if (fallback == null) stage.showSleeve(key, jacket)
        if (!jacket.jacketOnly) return true
        awaitDetails()
        if ("back" !in jacket.sources) read("back", FACE_FETCH_PX, localOnly = "back" in jacket.faces)
        if (!jacket.hasPrintedSpine) read("spine", SPINE_PX)
        if (("back" !in sources && "back" !in jacket.faces || "spine" !in sources && !jacket.hasPrintedSpine) &&
            "full" !in jacket.sources) {
            read("full", WRAP_PX)
        }
        if (jacket.faces.isEmpty() && scans.isEmpty()) return false
        val complete = jacket.front != null && (unreached.isEmpty() || "full" in sources || "full" in jacket.sources)
        stage.showSleeve(key, stage.cutSleeve(rom, scans, sources, jacket, print.takeIf { complete }))
        return if (complete) true else null
    } finally {
        releaseScans()
    }
}

/** Freed on the image threads: a large bitmap's free purges the allocator, 4 % of the main thread on a held pad. */
private fun Bitmap.freeLater() = eu.emufii.app.ImageWork.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable { recycle() })

internal data class ShelfPrint(
    val lots: List<ShelfLot>,
    val edition: Boolean,
    val fallback: String? = null,
    val choice: String? = null,
    val spine: String? = null,
    /** A spine made for the game carries its name: renamed, the case is printed again. */
    val title: String? = null,
)

internal data class ShelfSleeve(
    val faces: Map<String, Bitmap>,
    val sources: Map<String, Any>,
    val print: ShelfPrint?,
    val jacketOnly: Boolean = false,
    val preview: Bitmap? = null,
    val spineMade: Boolean = false,
    val choice: String? = print?.choice,
    val spineChoice: String? = print?.spine,
) {
    val front get() = faces["front"]
    val hasPrintedSpine get() = "spine" in faces && !spineMade
}

/** What the shelf printed on each case, face by face: the box viewer that takes a case over shows the same. */
internal object ShelfFaces {
    private class Printed(val sources: Map<String, Any>, val cover: String?, val spine: String?)
    private val printed = ConcurrentHashMap<String, Printed>()

    private val cut = object : android.util.LruCache<String, ShelfSleeve>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ShelfSleeve) = value.faces.values.sumOf { it.allocationByteCount }
    }
    private class Preview(val image: Bitmap, val choice: String?)
    private val previews = object : android.util.LruCache<String, Preview>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Preview) = value.image.allocationByteCount
    }

    fun keep(key: String, sleeve: ShelfSleeve) {
        cut.put(key, sleeve)
        if (sleeve.preview != null && sleeve.print != null) previews.put(key, Preview(sleeve.preview, sleeve.print.choice))
        if (!sleeve.jacketOnly) printed[key] = Printed(sleeve.sources, sleeve.choice, sleeve.spineChoice)
    }

    fun printedFor(key: String, cover: String?, spine: String?): Map<String, Any>? =
        printed[key]?.takeIf { it.cover == cover && it.spine == spine }?.sources

    fun previewFor(rom: Rom, choice: String?): Bitmap? = previews.get(rom.libraryKey)?.takeIf { it.choice == choice }?.image

    fun sleeveFor(key: String): ShelfSleeve? = cut.get(key)?.takeUnless { it.jacketOnly }

    fun frontFor(rom: Rom, lots: List<ShelfLot>, choice: String?): Bitmap? = cut.get(rom.libraryKey)?.takeIf {
        val print = it.print
        print != null && print.lots == lots && print.choice == choice && print.edition == rom.emufiiEdition
    }?.front

    fun jacketFor(key: String, lot: ShelfLot, print: ShelfPrint): ShelfSleeve? = cut.get(key)?.takeIf {
        it.print == print && (it.sources["front"] in lot["front"].orEmpty() || it.sources["full"] in lot["full"].orEmpty())
    }
}

internal suspend fun shelfFrontThumbnail(context: Context, rom: Rom): Bitmap? = withContext(kotlinx.coroutines.Dispatchers.IO) {
    val choice = ArtworkStore(context).chosenFor(rom)
    ShelfReleases.warm(context, listOf(rom))
    val lots = ShelfReleases.of(rom).orEmpty()
    ShelfFaces.frontFor(rom, lots, choice)?.let { return@withContext it }
    shelfFrontThumbnail(context, rom.console, lots, choice) ?: PhysicalMediaArtwork.fallbackFronts(context, rom).firstNotNullOfOrNull { url ->
        fetch(context, url, 160, alternatePx = FACE_FETCH_PX)
    }
}

internal suspend fun shelfFrontThumbnail(
    context: Context, console: Console, lots: List<ShelfLot>, choice: String? = null,
    printed: (lot: ShelfLot, url: String) -> Unit = { _, _ -> },
): Bitmap? {
    var front: Bitmap? = null
    readShelfLots(lots, choice) { lot, local ->
        for (slot in listOf("front", "full")) {
            val wrap = slot == "full"
            if (wrap && local && choice != null && lot["front"] == listOf(choice)) continue
            for (url in lot[slot].orEmpty()) {
                if (EshopTemplates.known(context, url)) continue
                val bitmap = fetch(context, url, if (wrap) 384 else 160, localOnly = local,
                    alternatePx = if (wrap) WRAP_PX else FACE_FETCH_PX) ?: continue
                if (console == Console.SWITCH && (!switchSleeveFits(bitmap.width, bitmap.height, wrap) ||
                    EshopTemplates.looksLikeTemplate(bitmap, wrap))) continue
                front = if (!wrap) bitmap else PhysicalMediaArtwork.withSleeveCrop(bitmap, url) { sheet ->
                    val width = sheet.width
                    val spine = (width * wrapSpineShare(shelfModel(console), width, sheet.height)).toInt().coerceAtLeast(1)
                    val left = ((width - spine) / 2 + spine).coerceIn(0, width - 1)
                    Bitmap.createBitmap(sheet, left, 0, width - left, sheet.height)
                }
                printed(lot, url)
                return@readShelfLots true
            }
        }
        false
    }
    return front
}

/**
 * The spine [rom]'s case wears, flat and [heightPx] long, picked as the shelf picks it: the player's own, else the one
 * the release of its front prints (a scan, or the strip of its wrap), else one made in the style of its box. Null
 * without a cover to make one after. [automatic] leaves the player's own out.
 */
internal suspend fun shelfSpineThumbnail(context: Context, rom: Rom, heightPx: Int, automatic: Boolean = false): Bitmap? =
    withContext(kotlinx.coroutines.Dispatchers.IO) {
        val store = ArtworkStore(context)
        val model = shelfModel(rom.console)
        var source: String? = null
        var front: Bitmap? = null
        resolveSpine(
            own = { store.spineFor(rom).takeUnless { automatic }?.let { fetch(context, it, SPINE_PX, keep = false, localOnly = true) } },
            printed = {
                ShelfReleases.warm(context, listOf(rom))
                val lots = ShelfReleases.of(rom).orEmpty()
                var lot: ShelfLot? = null
                front = shelfFrontThumbnail(context, rom.console, lots, store.chosenFor(rom)) { from, url ->
                    lot = from
                    source = url
                } ?: PhysicalMediaArtwork.fallbackFronts(context, rom).firstNotNullOfOrNull { url ->
                    fetch(context, url, 160, alternatePx = FACE_FETCH_PX)?.also { source = url }
                }
                (listOfNotNull(lot) + lots.filter { it != lot })
                    .firstNotNullOfOrNull { lotSpine(context, model, it) }
            },
            made = { madeSpine(context, rom, source, front) },
        )?.let { spineThumbnail(it.image, model, heightPx) }
    }

/** A lot's spine in the shelf's order: its scan then the strip of its wrap, a copy on the device before the network. */
private suspend fun lotSpine(context: Context, model: String, lot: ShelfLot): Bitmap? {
    for (local in listOf(true, false)) {
        for (url in lot["spine"].orEmpty()) {
            val scan = fetch(context, url, SPINE_PX, keep = false, localOnly = local) ?: continue
            if (spineShaped(scan.width, scan.height)) return scan
        }
        for (url in lot["full"].orEmpty()) {
            if (EshopTemplates.known(context, url)) continue
            val wrap = fetch(context, url, FACE_FETCH_PX, localOnly = local, alternatePx = WRAP_PX) ?: continue
            if (model == "switch" && (!switchSleeveFits(wrap.width, wrap.height, wrap = true) ||
                EshopTemplates.looksLikeTemplate(wrap, wrap = true))) continue
            return PhysicalMediaArtwork.withSleeveCrop(wrap, url) { sheet ->
                val spine = (sheet.width * wrapSpineShare(model, sheet.width, sheet.height)).toInt().coerceAtLeast(1)
                Bitmap.createBitmap(sheet, (sheet.width - spine) / 2, 0, spine, sheet.height)
            }
        }
    }
    return null
}

// Coil hands every BitmapImage it decodes to Bitmap.prepareToDraw(), an upload on HWUI's RenderThread: a 2048 px
// scan only Filament ever draws took up to 13 ms of the frame both screens share. Any other Image is left alone.
private class Scan(val bitmap: Bitmap) : Image {
    override val size get() = bitmap.allocationByteCount.toLong()
    override val width get() = bitmap.width
    override val height get() = bitmap.height
    override val shareable get() = false
    override fun draw(canvas: android.graphics.Canvas) = canvas.drawBitmap(bitmap, 0f, 0f, null)
}

private object ScanDecoder : Decoder.Factory {
    override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader) = object : Decoder {
        override suspend fun decode(): DecodeResult {
            val decoded = BitmapFactoryDecoder(result.source, options).decode()
            return DecodeResult(Scan(decoded.image.toBitmap()), decoded.isSampled)
        }
    }
}

private suspend fun fetch(
    context: Context, url: String, px: Int, keep: Boolean = true,
    localOnly: Boolean = false, alternatePx: Int? = null,
): Bitmap? {
    val data = withContext(kotlinx.coroutines.Dispatchers.IO) {
        when {
            localOnly -> localShelfModel(context, url, px, alternatePx)
            alternatePx != null -> localShelfModel(context, url, px) ?: PhysicalImages.model(context, url, alternatePx)
            else -> PhysicalImages.model(context, url, px)
        }
    } ?: return null
    if (!localOnly && data == url && MissingArtwork.contains(context, url)) return null
    if (!keep && data is File) {
        val bitmap = withContext(eu.emufii.app.ImageWork) { BitmapFactory.decodeFile(data.path) }
        if (bitmap != null) return bitmap
    }
    val request = ImageRequest.Builder(context).data(data).size(px)
        .allowHardware(false).decoderFactory(ScanDecoder)
        .apply { if (localOnly) networkCachePolicy(CachePolicy.DISABLED) }
        .memoryCachePolicy(if (keep) CachePolicy.ENABLED else CachePolicy.DISABLED).build()
    val result = SingletonImageLoader.get(context).execute(request)
    return when (result) {
        is SuccessResult -> ((result.image as? Scan)?.bitmap ?: result.image.toBitmap()).also { bitmap ->
            if (data == url) withContext(eu.emufii.app.ImageWork) { PhysicalImages.keep(context, url, px, bitmap) }
        }
        is ErrorResult -> null
    }
}

/**
 * Every face the shelf will print, fetched and reduced once ahead of it, for the whole library: printed as each case
 * came into view, a back arrived from the network seconds after its front, in front of the player turning it.
 */
internal suspend fun prefetchShelfFaces(
    context: Context,
    roms: List<Rom>,
    behind: kotlinx.coroutines.CoroutineScope? = null,
    onProgress: (Float) -> Unit = {},
) = withContext(kotlinx.coroutines.Dispatchers.IO) {
    val app = context.applicationContext

    val wanted = roms.mapNotNull { rom -> ShelfReleases.of(rom)?.firstOrNull() }.flatMap { lot ->
        listOfNotNull(
            lot["front"]?.let { it to FACE_FETCH_PX },
            lot["back"]?.let { it to FACE_FETCH_PX },
            lot["spine"]?.let { it to SPINE_PX },
            lot["full"]?.takeIf { lot["back"].isNullOrEmpty() || lot["spine"].isNullOrEmpty() }?.let { it to WRAP_PX },
        )
    }.distinct()
        // Reduced once on an earlier run: the shelf reads that copy from the disk, nothing to do here.
        .filter { (urls, px) -> urls.isNotEmpty() && urls.none { PhysicalImages.model(app, it, px) is File } }
    fun hostLimit(name: String) = when {
        name == "images.launchbox-app.com" -> LAUNCHBOX_PER_HOST
        name == "archive.org" || name.endsWith(".archive.org") -> ARCHIVE_PER_HOST
        else -> FACE_PER_HOST
    }
    suspend fun load(scans: List<Pair<List<String>, Int>>, finished: () -> Unit = {}) {
        val groups = scans.groupBy { (urls, _) -> android.net.Uri.parse(urls.first()).host.orEmpty() }
        groups.entries.toList().forEachArtwork(FACE_PREFETCH_PARALLEL) { (name, group) ->
            group.forEachArtwork(hostLimit(name)) { (urls, px) ->
                try {
                    val attempts = if (px == WRAP_PX) PREFETCH_WRAP_ALTERNATIVES else PREFETCH_ALTERNATIVES
                    for (url in urls.asSequence().filterNot { MissingArtwork.contains(app, it) }.take(attempts)) {
                        val address = android.net.Uri.parse(url).host.orEmpty()
                        val host = prefetchHosts.getOrPut(address) { kotlinx.coroutines.sync.Semaphore(hostLimit(address)) }
                        host.withPermit { prefetchGate.withPermit { fetch(app, url, px, keep = false)?.recycle() } }
                        if (!MissingArtwork.contains(app, url)) break
                    }
                } finally {
                    finished()
                }
            }
        }
    }
    val faces = if (behind == null) wanted else {
        val (wraps, fronts) = wanted.partition { it.second == WRAP_PX }
        behind.launch { load(wraps) }
        fronts
    }
    var done = 0
    onProgress(if (faces.isEmpty()) 1f else 0f)
    load(faces) {
        onProgress(synchronized(faces) { ++done }.toFloat() / faces.size)
    }
}

private val prefetchGate = kotlinx.coroutines.sync.Semaphore(FACE_PREFETCH_PARALLEL)
private val prefetchHosts = ConcurrentHashMap<String, kotlinx.coroutines.sync.Semaphore>()
private const val FACE_PREFETCH_PARALLEL = 8
private const val PREFETCH_ALTERNATIVES = 6
private const val PREFETCH_WRAP_ALTERNATIVES = 8
private const val FACE_PER_HOST = 2
private const val LAUNCHBOX_PER_HOST = 6
private const val ARCHIVE_PER_HOST = 4
private const val WRAP_PX = 2048
private const val SPINE_PX = 1024

internal fun shelfItems(
    state: LazyListState,
    row: List<ShelfEntry>,
    gamesByKey: Map<String, Rom>,
    selected: Int,
    bottomPad: Float,
    height: Float,
    following: Boolean,
    carry: Float,
    touched: Boolean,
    presence: Float,
): List<ShelfItem> {
    val info = state.layoutInfo
    val point = if (following) focusPoint(info) else null
    val bottom = info.viewportSize.height - bottomPad
    val lifted = CaseZoom.key
    val chosen = row.getOrNull(selected)?.key
    return info.visibleItemsInfo.mapNotNull { item ->
        // By key: a game added or removed shifts the indices before the row has measured again.
        val key = item.key as? String ?: return@mapNotNull null
        val rom = row.getOrNull(item.index)?.takeIf { it.key == key }?.rom
            ?: gamesByKey[key] ?: return@mapNotNull null
        val near = point?.let { focusAt(item, info.mainAxisItemSpacing, it) }
        ShelfItem(
            key = key,
            rom = rom,
            centerX = item.offset - info.viewportStartOffset + item.size / 2f - carry,
            slotWidth = item.size.toFloat(),
            bottom = bottom,
            // The cover's height, not its slot's width: a PS2 slot is narrower, its case is not smaller.
            size = height * shelfScale(rom) * presence.coerceIn(0.001f, 1f),
            selected = key == chosen,
            focus = near ?: if (key == chosen) 1f else 0f,
            follow = near != null,
            touched = touched && near != null,
            hidden = key == lifted,
        )
    }
}
