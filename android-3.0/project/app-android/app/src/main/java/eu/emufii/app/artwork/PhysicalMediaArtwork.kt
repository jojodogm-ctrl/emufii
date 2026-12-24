package eu.emufii.app.artwork

import eu.emufii.app.appCatalogue

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.settings.ArtSourceOrder
import eu.emufii.app.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.roundToInt

internal object PhysicalMediaArtwork {
    /**
     * Every lot this ROM could wear, best first: the bundled catalogue, the local LaunchBox catalogue, then
     * direct cover alternatives. Call on IO.
     */
    fun lots(
        context: Context, rom: Rom, chosen: String? = ArtworkStore(context).chosenFor(rom), includeSides: Boolean = false,
    ): List<Map<String, List<PhysicalAsset>>> {
        val region = physicalRomRegion(rom)
        val language = physicalLanguage(context)
        val catalogued = PhysicalMediaCatalogue.forRom(context, rom)?.candidates.orEmpty()
        val order = SettingsStore.get(context).artSources.value
        val launchbox = if (order != ArtSourceOrder.SGDB_ONLY) runCatching { LaunchBoxDb.physicalCandidates(rom) }.getOrDefault(emptyMap()) else emptyMap()
        val direct = if (order == ArtSourceOrder.LAUNCHBOX_ONLY || order == ArtSourceOrder.SGDB_ONLY) emptyMap()
            else GameTdbArtwork.candidates(rom.console, rom.productCode, region, language)
        val candidates = (catalogued.keys + launchbox.keys + direct.keys.filter { it == "front" }).associateWith { slot ->
            (catalogued[slot].orEmpty() + launchbox[slot].orEmpty() + if (slot == "front") direct[slot].orEmpty() else emptyList())
                .distinctBy { it.url }
        }
        fun rank(front: String?): List<Map<String, List<PhysicalAsset>>> {
            val ranked = withoutTemplates(context, rankPhysicalLots(candidates, physicalReleaseCode(rom), region,
                front, language, physicalCountry(), sharpHeight(rom.console)))
            val faced = ranked.filter { "front" in it || "full" in it }
            return if (includeSides && faced.isEmpty()) ranked.filter { "back" in it || "spine" in it } else faced
        }
        val automatic = rank(null)
        val preferred = chosen?.let { rank(it) }.orEmpty().map { lot ->
            if (lot["front"]?.firstOrNull()?.source?.optString("provider") == "user-selection") automatic.firstOrNull().orEmpty() + lot else lot
        }
        return (preferred + automatic).distinct().map { lot -> addDirectSides(lot, direct) }
    }

    suspend fun fallbackFronts(context: Context, rom: Rom, apiKey: String = SettingsStore.get(context).steamGridDbKey.value): List<String> {
        val provider = artworkResult { ArtworkStore(context).providerCover(rom, apiKey) }.getOrElse { knownTileArt(rom.uri)?.remote }
        if (appCatalogue.release && provider?.takeIf(::usableArtworkChoice) == null) {
            return artworkResult { IiDb.media(context, rom, IiDb.Slot.COVER) }.getOrDefault(emptyList())
        }
        return fallbackUrls(context, rom, provider)
    }

    fun fallbackUrls(context: Context, rom: Rom, provider: String?): List<String> {
        if (appCatalogue.release) {
            return provider?.takeIf(::usableArtworkChoice)?.let(::listOf) ?: IiDb.known(context, rom, IiDb.Slot.COVER)
        }
        val libretro = when (SettingsStore.get(context).artSources.value) {
            ArtSourceOrder.SGDB_ONLY, ArtSourceOrder.LAUNCHBOX_ONLY -> null
            else -> libretroCoverUrl(rom.console, rom.filename)
        }
        return listOfNotNull(provider, libretro).distinct()
    }

    fun catalogueFronts(context: Context, rom: Rom): Sequence<String> {
        val candidates = PhysicalMediaCatalogue.forRom(context, rom)?.candidates ?: return emptySequence()
        val language = physicalLanguage(context)
        val country = physicalCountry()
        // Ranked once per game: every case scrolling into view asked again, a fifth of a core on a held pad.
        val fronts = rankedFronts.getOrPut(listOf(rom.console, rom.productCode, rom.titleIdHex, rom.filename, language, country)) {
            rankPhysicalLots(candidates, physicalReleaseCode(rom), physicalRomRegion(rom), language = language,
                country = country, sharpHeight = sharpHeight(rom.console)).mapNotNull { it["front"] }.flatten().distinctBy { it.url }
        }
        val urls = fronts.asSequence().map { it.url }.filterNot { MissingArtwork.contains(context, it) }
        if (rom.console != Console.SWITCH) return urls
        return urls.filterNot { EshopTemplates.known(context, it) } + urls.filter { EshopTemplates.known(context, it) }
    }

    private val rankedFronts = java.util.concurrent.ConcurrentHashMap<List<Any?>, List<PhysicalAsset>>()

    /**
     * [lots] with every known eShop stand-in behind the real scans: a lot whose fronts are all stand-ins but which
     * has a real wrap prints the wrap, and a lot with nothing but a stand-in goes last, to print only when no other does.
     */
    private fun withoutTemplates(context: Context, lots: List<Map<String, List<PhysicalAsset>>>): List<Map<String, List<PhysicalAsset>>> {
        fun template(asset: PhysicalAsset) = EshopTemplates.known(context, asset.url)
        fun realFirst(assets: List<PhysicalAsset>) = assets.filterNot(::template) + assets.filter(::template)
        val cleaned = lots.map { lot ->
            val fronts = lot["front"].orEmpty()
            val fulls = lot["full"].orEmpty()
            when {
                fronts.none(::template) && fulls.none(::template) -> lot
                fronts.isNotEmpty() && fronts.all(::template) && fulls.any { !template(it) } -> lot - "front" + ("full" to realFirst(fulls))
                else -> lot.mapValues { (slot, assets) -> if (slot == "front" || slot == "full") realFirst(assets) else assets }
            }
        }
        return cleaned.sortedBy { lot -> (lot["front"].orEmpty() + lot["full"].orEmpty()).all(::template) }
    }

    /**
     * The height from which a scan prints sharp on the 1024 px face: a DS box is short, 680 px GameTDB scans are its
     * norm and libretro's 465 px thumbnails are not; on the tall cases GameTDB's Wii wraps and libretro stop at 680.
     */
    private fun sharpHeight(console: eu.emufii.app.library.Console): Int = when (console) {
        eu.emufii.app.library.Console.DS, eu.emufii.app.library.Console.THREE_DS -> 600
        else -> 900
    }

    /** The best lot's best face per slot. Call on IO. */
    suspend fun selection(context: Context, rom: Rom): Map<String, PhysicalAsset> {
        for (lot in lots(context, rom)) {
            val picked = lot.mapValues { it.value.first() }
            if (picked["front"]?.source?.optBoolean("direct") != true) return picked
            val available = try {
                GameTdbArtwork.availableFront(context, lot.getValue("front"))
            } catch (_: IOException) {
                null
            }
            if (available != null) return picked + ("front" to available)
        }
        val front = fallbackFronts(context, rom).firstOrNull() ?: return emptyMap()
        return mapOf("front" to PhysicalAsset(front, "box-front"))
    }

    suspend fun preload(context: Context, rom: Rom) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val loader = SingletonImageLoader.get(app)
        withTimeoutOrNull(4_000) {
            coroutineScope {
                selection(app, rom).values.map { it.url }.distinct().map { url ->
                    async { loader.execute(ImageRequest.Builder(app).data(url).size(768).build()) }
                }.awaitAll()
            }
        }
    }

    // The last few games' scans, decoded and encoded once: the launch reads them the instant A is pressed.
    private data class ArtKey(val game: String, val language: String, val choice: String?, val printed: List<String> = emptyList())

    private val recent = object : LinkedHashMap<ArtKey, JSONObject>(4, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ArtKey, JSONObject>) = size > RECENT
    }
    private val recentBesideShelf = object : LinkedHashMap<ArtKey, JSONObject>(4, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ArtKey, JSONObject>) = size > RECENT
    }

    suspend fun load(context: Context, rom: Rom): JSONObject {
        val key = ArtKey(rom.libraryKey, physicalLanguage(context), ArtworkStore(context).chosenFor(rom))
        synchronized(recent) { recent[key] }?.let { return it }
        val fresh = loadFresh(context, rom, key.choice)
        // Kept only with a face: one fetched without it (a slow start, no network) printed the blank sleeve on every
        // launch after it.
        if ((fresh.has("front") || fresh.has("full")) && canKeep(rom, fresh)) synchronized(recent) { recent[key] = fresh }
        return fresh
    }

    /**
     * [load] with the faces the shelf prints left unencoded, as empty strings: a launch over the carousel replaces them.
     * With [printed], the addresses the shelf printed, only the rest of that lot is read: walking the lots again
     * fetched and decoded every face and the 2048 px wrap just to drop them, seconds on a Switch game's first zoom.
     */
    private suspend fun loadBesideShelf(context: Context, rom: Rom, printed: Map<String, Any>?): JSONObject {
        val base = ArtKey(rom.libraryKey, physicalLanguage(context), ArtworkStore(context).chosenFor(rom))
        val urls = listOfNotNull(printed?.get("front") as? String, printed?.get("full") as? String)
        val key = base.copy(printed = urls)
        synchronized(recent) { recent[base] }?.let { return it }
        synchronized(recentBesideShelf) { recentBesideShelf[key] }?.let { return it }
        val lot = printedLot(context, rom, urls, key.choice)
        val fresh = if (lot != null) withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val uncovered = lot.filterKeys { it !in SHELF_SLOTS }.withUmdScans(umdScans(app, rom))
            val results = withTimeoutOrNull(LOAD_MS) { loadLot(app, uncovered, rom.console) }.orEmpty()
            JSONObject().apply {
                val sources = JSONObject()
                results.forEach { (slot, data, source) -> put(slot, data); sources.put(slot, source) }
                put("sources", sources)
            }
        } else loadFresh(context, rom, key.choice) { slot -> slot !in SHELF_SLOTS }
        if ((lot != null || fresh.length() > 1) && canKeep(rom, fresh)) synchronized(recentBesideShelf) { recentBesideShelf[key] = fresh }
        return fresh
    }

    private fun canKeep(rom: Rom, art: JSONObject) = rom.console != Console.PSP || art.has("media")

    private fun umdScans(app: Context, rom: Rom): List<PhysicalAsset> {
        if (rom.console != Console.PSP) return emptyList()
        val candidates = PhysicalMediaCatalogue.forRom(app, rom)?.candidates ?: return emptyList()
        if (candidates["media"].isNullOrEmpty()) return emptyList()
        return rankPhysicalLots(candidates, physicalReleaseCode(rom), physicalRomRegion(rom),
            language = physicalLanguage(app), country = physicalCountry())
            .flatMap { it["media"].orEmpty() }.filter { it.type == "disc-scan" }.distinctBy { it.url }
    }

    private fun Map<String, List<PhysicalAsset>>.withUmdScans(scans: List<PhysicalAsset>): Map<String, List<PhysicalAsset>> {
        if (scans.isEmpty()) return this
        val own = get("media").orEmpty()
        val media = (own.filter { it.type == "disc-scan" } + scans + own).distinctBy { it.url }
        return this + ("media" to media)
    }

    /** The lot whose front or wrap the shelf printed, among those [lots] offers. */
    private suspend fun printedLot(context: Context, rom: Rom, urls: List<String>, choice: String?): Map<String, List<PhysicalAsset>>? {
        if (urls.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            runCatching { lots(context.applicationContext, rom, choice) }.getOrNull()
                ?.firstOrNull { lot -> (lot["front"].orEmpty() + lot["full"].orEmpty()).any { it.url in urls } }
        }
    }

    private suspend fun loadFresh(context: Context, rom: Rom, choice: String?, encoded: (String) -> Boolean = { true }): JSONObject = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val switch = rom.console == eu.emufii.app.library.Console.SWITCH
        fun faced(faces: List<Triple<String, String, JSONObject>>) = faces.any { it.first == "front" || it.first == "full" }
        val results = withTimeoutOrNull(LOAD_MS) {
            val lots = lots(app, rom, choice)
            val umds = umdScans(app, rom)
            for (lot in lots) {
                val faces = loadLot(app, lot.withUmdScans(umds), rom.console, refuseTemplates = switch, choice = choice, encoded = encoded)
                if (faced(faces)) return@withTimeoutOrNull faces
            }
            val fallback = fallbackFronts(app, rom).map { PhysicalAsset(it, "box-front") }
            if (fallback.isNotEmpty()) {
                val faces = loadLot(app, mapOf("front" to fallback).withUmdScans(umds), rom.console, refuseTemplates = switch, encoded = encoded)
                if (faced(faces)) return@withTimeoutOrNull faces
            }
            if (switch) lots.firstOrNull()?.let { loadLot(app, it, rom.console, refuseTemplates = false, encoded = encoded) }?.takeIf(::faced) else null
        }.orEmpty()
        JSONObject().apply {
            val sources = JSONObject()
            results.forEach { (slot, data, source) -> put(slot, data); sources.put(slot, source) }
            put("sources", sources)
        }
    }

    /** One lot's faces, each slot falling back to the lot's next image when an address is dead or not a picture. */
    private suspend fun loadLot(app: Context, lot: Map<String, List<PhysicalAsset>>, console: eu.emufii.app.library.Console, refuseTemplates: Boolean = false, choice: String? = null, encoded: (String) -> Boolean = { true }): List<Triple<String, String, JSONObject>> =
        coroutineScope {
            lot.map { (slot, assets) -> async {
                var picked: Pair<PhysicalAsset, Bitmap>? = null
                val faceSlot = refuseTemplates && (slot == "front" || slot == "full")
                for (asset in assets) {
                    val chosen = slot == "front" && asset.url == choice
                    if (!chosen && faceSlot && EshopTemplates.known(app, asset.url)) continue
                    val bitmap = decode(app, asset.url, if (slot == "full") WRAP_PX else FACE_PX) ?: continue
                    if (!chosen && console == eu.emufii.app.library.Console.SWITCH && slot in SHELF_SLOTS &&
                        slot != "spine" && !switchSleeveFits(bitmap.width, bitmap.height, wrap = slot == "full")) continue
                    if (!chosen && faceSlot && EshopTemplates.looksLikeTemplate(bitmap, wrap = slot == "full")) {
                        EshopTemplates.mark(app, asset.url)
                        continue
                    }
                    picked = asset to bitmap
                    break
                }
                val (asset, bitmap) = picked ?: return@async emptyList<Triple<String, String, JSONObject>>()
                val metadata = asset.json()
                if (asset.type == "cartridge-photo") {
                    buildList {
                        add(Triple("mediaPhoto", encode(bitmap), metadata))
                        // Uncropped, the scene prints the cover on the card's label instead.
                        (asset.crop ?: CartridgeLabel.format(console)?.let { CartridgeLabel.find(bitmap, it) })?.let { crop ->
                            add(Triple("media", encode(cropped(bitmap, crop)), JSONObject(metadata.toString()).put("type", "label")))
                        }
                    }
                } else if (slot == "media") {
                    val crop = asset.crop ?: if (console == eu.emufii.app.library.Console.PSP && asset.type == "disc-scan") CartridgeLabel.umd(bitmap) else null
                    listOf(Triple(slot, encode(crop?.let { cropped(bitmap, it) } ?: bitmap), metadata))
                } else {
                    // A spine made for a case no shelf cut takes its colours from this front.
                    if (slot == "front") CoverTone.read(asset.url, bitmap)
                    val data = when {
                        !encoded(slot) -> ""
                        slot == "full" -> withSleeveCrop(bitmap, asset.url, ::encode)
                        else -> encode(bitmap)
                    }
                    listOf(Triple(slot, data, metadata))
                }
            } }.awaitAll().flatten()
        }

    fun <T> withSleeveCrop(bitmap: Bitmap, source: Any?, render: (Bitmap) -> T): T {
        val crop = sleeveCrops[source] ?: return render(bitmap)
        val sleeve = cropped(bitmap, crop)
        return try {
            render(sleeve)
        } finally {
            if (sleeve !== bitmap) sleeve.recycle()
        }
    }

    private fun cropped(bitmap: Bitmap, crop: PhysicalCrop): Bitmap {
        val x = (bitmap.width * crop.x).roundToInt().coerceIn(0, bitmap.width - 1)
        val y = (bitmap.height * crop.y).roundToInt().coerceIn(0, bitmap.height - 1)
        val width = (bitmap.width * crop.width).roundToInt().coerceIn(1, bitmap.width - x)
        val height = (bitmap.height * crop.height).roundToInt().coerceIn(1, bitmap.height - y)
        return Bitmap.createBitmap(bitmap, x, y, width, height)
    }

    /**
     * The release's scans as [load] picks them, but the case's own faces as the shelf printed them: the viewer
     * that takes the shelf's case over in place must not change its print. The label, photos and sources stay.
     */
    suspend fun loadAsShelf(context: Context, rom: Rom, faces: Map<String, Any>, printed: Map<String, Any>? = null): JSONObject {
        if (faces.isEmpty()) return load(context, rom)
        return coroutineScope {
            val beside = async { loadBesideShelf(context, rom, printed) }
            val shelf = withContext(eu.emufii.app.ImageWork) {
                val app = context.applicationContext
                faces.mapNotNull { (slot, model) ->
                    (model as? Bitmap ?: decode(app, model, if (slot == "full") WRAP_PX else FACE_PX))?.let { slot to encode(it) }
                }
            }
            if (shelf.isEmpty()) return@coroutineScope load(context, rom)
            val picked = beside.await()
            JSONObject(picked, picked.keys().asSequence().filter { it !in SHELF_SLOTS }.toList().toTypedArray()).apply {
                shelf.forEach { (slot, data) -> put(slot, data) }
            }
        }
    }

    suspend fun withCartridgeLabel(context: Context, rom: Rom, art: JSONObject): JSONObject {
        val choice = ArtworkStore(context).cartridgeLabelFor(rom) ?: return art
        val label = withContext(eu.emufii.app.ImageWork) { decode(context, choice, FACE_PX)?.let(::encode) } ?: return art
        return JSONObject(art, art.keys().asSequence().toList().toTypedArray()).put("media", label)
    }

    private suspend fun decode(context: Context, model: Any, px: Int): Bitmap? = withTimeoutOrNull(DECODE_MS) {
        val url = model as? String
        val result = SingletonImageLoader.get(context).execute(
            ImageRequest.Builder(context).data(url?.let { PhysicalImages.model(context, it, px) } ?: model).size(px).allowHardware(false).build()
        ) as? SuccessResult ?: return@withTimeoutOrNull null
        result.image.toBitmap().also { if (url != null) PhysicalImages.keep(context, url, px, it) }
    }

    // A scan as PNG weighed a megabyte or more: slow to write, slower for the scene to read back. JPEG unless it
    // has see-through parts. The shelf's own faces stay lossless, or the page's case would not be the shelf's to the
    // pixel: WebP at its quickest effort, 60 ms a face on the Thor where PNG took half a second, and once per face.
    internal fun encode(bitmap: Bitmap): String {
        synchronized(encoded) { encoded[bitmap] }?.let { return it }
        val lossless = bitmap.hasAlpha()
        val bytes = ByteArrayOutputStream().use { output ->
            bitmap.compress(if (lossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.JPEG, if (lossless) 0 else JPEG_QUALITY, output)
            output.toByteArray()
        }
        val data = (if (lossless) "data:image/webp;base64," else "data:image/jpeg;base64,") + Base64.encodeToString(bytes, Base64.NO_WRAP)
        synchronized(encoded) { encoded[bitmap] = data }
        return data
    }

    /** Held as long as the bitmap is: the shelf's faces are encoded again at every settle, zoom and launch otherwise. */
    private val encoded = java.util.WeakHashMap<Bitmap, String>()

    private val sleeveCrops = mapOf(
        "https://archive.org/download/CG_Nintendo_Wii/MadWorld/EU/Keep%20Case.jpg" to
            PhysicalCrop(110.0 / 7987, 106.0 / 5326, 7777.0 / 7987, 5149.0 / 5326),
        "https://archive.org/download/CG_Nintendo_Wii/Super%20Mario%20Galaxy%202/EU/v1/Keep%20Case.jpg" to
            PhysicalCrop(132.0 / 8006, 102.0 / 5376, 7754.0 / 8006, 5146.0 / 5376),
    )

    private const val JPEG_QUALITY = 90
    private const val RECENT = 3
    private val SHELF_SLOTS = setOf("front", "back", "spine", "full")
    private const val FACE_PX = 1024
    private const val WRAP_PX = 2048
    private const val DECODE_MS = 4_000L
    private const val LOAD_MS = 6_000L
}

internal fun addDirectSides(lot: Map<String, List<PhysicalAsset>>, direct: Map<String, List<PhysicalAsset>>): Map<String, List<PhysicalAsset>> {
    if (direct.isEmpty() || "back" in lot && "spine" in lot) return lot
    return lot.toMutableMap().apply {
        if ("full" !in lot && "back" !in lot) direct["back"]?.let { put("back", it) }
        direct["full"]?.let { put("full", (lot["full"].orEmpty() + it).distinctBy { asset -> asset.url }) }
    }
}

/** The player's language as chosen in Emufii, the system's when they left it to the system; Android 12 included. */
internal fun physicalLanguage(context: Context): String =
    eu.emufii.app.settings.SettingsStore.get(context).language.value.tag
        ?: android.content.res.Resources.getSystem().configuration.locales[0].language

/** The device's country, for a game sold the same in every market (Switch): the box of the shop next door. */
internal fun physicalCountry(): String? =
    android.content.res.Resources.getSystem().configuration.locales[0].country.takeIf { it.isNotBlank() }
