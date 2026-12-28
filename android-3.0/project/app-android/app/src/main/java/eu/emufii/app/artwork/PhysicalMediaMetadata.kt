package eu.emufii.app.artwork

import eu.emufii.app.appCatalogue

import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomTagReader
import eu.emufii.app.library.compatKeys
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.Normalizer

data class PhysicalAsset(
    val url: String,
    val type: String,
    val region: String? = null,
    val languages: List<String> = emptyList(),
    val productCodes: List<String> = emptyList(),
    val edition: String? = null,
    val source: JSONObject = JSONObject(),
    val match: String = "title",
    val crop: PhysicalCrop? = null,
    val width: Int? = null,
    val height: Int? = null,
) {
    fun json(): JSONObject = JSONObject().apply {
        put("url", url); put("type", type); put("region", region ?: JSONObject.NULL)
        put("languages", JSONArray(languages)); put("productCodes", JSONArray(productCodes))
        put("edition", edition ?: JSONObject.NULL); put("source", source); put("match", match)
        crop?.let { put("crop", it.json()) }
        width?.let { put("width", it) }; height?.let { put("height", it) }
    }

    val area: Long get() = (width ?: 0).toLong() * (height ?: 0)
}

data class PhysicalCrop(val x: Double, val y: Double, val width: Double, val height: Double) {
    fun json() = JSONObject().put("x", x).put("y", y).put("width", width).put("height", height)
}

data class PhysicalManual(
    val id: String,
    val title: String,
    val console: String,
    val url: String,
    val kind: String,
    val regions: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val productCodes: List<String> = emptyList(),
    val edition: String? = null,
    val source: JSONObject = JSONObject(),
    val match: String = "title",
) {
    fun json(includeUrl: Boolean = true): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("console", console); put("format", "pdf"); put("kind", kind)
        if (includeUrl) put("url", url)
        put("regions", JSONArray(regions)); put("languages", JSONArray(languages)); put("productCodes", JSONArray(productCodes))
        put("edition", edition ?: JSONObject.NULL); put("source", source); put("match", match)
    }
}

private val unsupportedServiceHost = Regex("""(?:^|\.)(?:nintendo\.(?:com|net|eu|(?:co\.|com\.)?[a-z]{2})|nintendo-europe\.com|nintendowifi\.net)$""")

internal fun physicalHttpsUrl(value: String): Boolean = runCatching {
    val uri = URI(value)
    val host = uri.host?.lowercase()?.trimEnd('.') ?: return@runCatching false
    uri.scheme == "https" && host.isNotBlank() && !appCatalogue.blocked(host, uri.path.orEmpty()) &&
        !unsupportedServiceHost.containsMatchIn(host) && uri.userInfo == null && uri.fragment == null
}.getOrDefault(false)

internal fun usableArtworkChoice(value: String): Boolean =
    value.isNotBlank() && (!value.startsWith("http", ignoreCase = true) || physicalHttpsUrl(value))

internal fun JSONObject.stringList(name: String): List<String> = optJSONArray(name)?.let { array ->
    (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
} ?: emptyList()

internal fun parsePhysicalAsset(obj: JSONObject): PhysicalAsset? {
    val url = obj.optString("url").takeIf(::physicalHttpsUrl) ?: return null
    val type = obj.optString("type").takeIf { it in setOf("box-front", "box-back", "box-spine", "box-full", "flyer-front", "flyer-back", "cartridge-photo", "disc-scan", "label") } ?: return null
    val crop = obj.optJSONObject("crop")?.let {
        val x = it.optDouble("x"); val y = it.optDouble("y")
        val w = it.optDouble("width"); val h = it.optDouble("height")
        if (listOf(x, y, w, h).all(Double::isFinite) && x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= 1 && y + h <= 1)
            PhysicalCrop(x, y, w, h) else null
    }
    fun size(name: String) = obj.optInt(name, 0).takeIf { it > 0 }
    return PhysicalAsset(url, type, obj.optString("region").takeIf { it.isNotBlank() && it != "null" },
        obj.stringList("languages"), obj.stringList("productCodes"),
        obj.optString("edition").takeIf { it.isNotBlank() && it != "null" }, obj.optJSONObject("source") ?: JSONObject(),
        obj.optString("match", "title"), crop, size("width"), size("height"))
}

private val manualConsoles = Console.entries.map(::physicalConsole).toSet()

internal fun importedManual(item: JSONObject): PhysicalManual? {
    val manual = parsePhysicalManual(item, allowImported = true) ?: return null
    if (!manual.url.startsWith("import:") || manual.id != "import-" + manual.url.removePrefix("import:")) return null
    return manual.takeIf { item.optString("sourceUri").startsWith("content://") }
}

internal fun parsePhysicalManual(obj: JSONObject, allowImported: Boolean = false): PhysicalManual? {
    val id = obj.optString("id").takeIf { it.isNotBlank() && it.length <= 256 } ?: return null
    val url = obj.optString("url").takeIf { physicalHttpsUrl(it) || allowImported && it.matches(Regex("import:[a-f0-9]{64}")) } ?: return null
    val console = obj.optString("console").takeIf { it in manualConsoles } ?: return null
    if (obj.optString("format") != "pdf") return null
    return PhysicalManual(id, obj.optString("title"), console, url, obj.optString("kind", "instruction-booklet"),
        obj.stringList("regions"), obj.stringList("languages"), obj.stringList("productCodes"),
        obj.optString("edition").takeIf { it.isNotBlank() && it != "null" }, obj.optJSONObject("source") ?: JSONObject(), obj.optString("match", "title"))
}

internal fun physicalRegion(value: String?): String? = when (val region = value?.trim()?.lowercase()) {
    null, "", "unknown" -> null
    "us", "usa", "north america", "ntsc-u" -> "US"
    "eu", "eur", "europe", "pal" -> "EU"
    "jp", "jpn", "japan", "ntsc-j" -> "JP"
    "uk", "gb", "united kingdom" -> "UK"
    "fr", "france" -> "FR"
    "de", "germany" -> "DE"
    "es", "spain" -> "ES"
    "it", "italy" -> "IT"
    "nl", "netherlands" -> "NL"
    "au", "australia" -> "AU"
    "kr", "korea" -> "KR"
    "ca", "canada" -> "CA"
    "br", "brazil" -> "BR"
    "se", "sweden" -> "SE"
    "tw", "taiwan" -> "TW"
    "cn", "china" -> "CN"
    "world", "ww", "worldwide" -> "WORLD"
    else -> region.uppercase()
}

/** The markets one ROM region is sold in: a PAL dump wears any European or Australian box, never a US one. */
private fun physicalFamily(market: String?): String? = when (market) {
    null, "WORLD" -> null
    "US", "CA", "MX", "BR" -> "NA"
    "JP" -> "JP"
    "KR" -> "KR"
    "TW", "CN", "HK", "ASIA" -> "ASIA"
    else -> "PAL"
}

private val EUROPE = setOf("UK", "FR", "DE", "AT", "CH", "BE", "NL", "ES", "IT", "PT", "SE", "DK", "NO", "FI", "RU", "PL", "GR", "TR", "IE")

// What a country's box is printed in. PSX DataCenter, Kirkland, xlenore and libretro carry the game's languages, read
// off Redump and the DATs: a Spanish box of a five-language disc is no French box, and libretro's "Europe" Mario &
// Luigi is the US box with its ESRB rating. Only GameTDB and LaunchBox name the languages of the print itself.
private val MARKET_LANGUAGES = mapOf(
    "UK" to listOf("en"), "US" to listOf("en"), "AU" to listOf("en"), "IE" to listOf("en"), "CA" to listOf("en", "fr"),
    "FR" to listOf("fr"), "DE" to listOf("de"), "AT" to listOf("de"), "CH" to listOf("de", "fr", "it"), "BE" to listOf("fr", "nl"),
    "NL" to listOf("nl"), "ES" to listOf("es"), "MX" to listOf("es"), "IT" to listOf("it"), "PT" to listOf("pt"), "BR" to listOf("pt"),
    "SE" to listOf("sv"), "DK" to listOf("da"), "NO" to listOf("no"), "FI" to listOf("fi"), "RU" to listOf("ru"), "PL" to listOf("pl"),
    "GR" to listOf("el"), "TR" to listOf("tr"), "JP" to listOf("ja"), "KR" to listOf("ko"), "TW" to listOf("zh"), "CN" to listOf("zh"),
)

private fun printedLanguages(asset: PhysicalAsset): List<String> =
    MARKET_LANGUAGES[physicalRegion(asset.region)]
        ?: asset.languages.takeIf { asset.source.optString("provider") in setOf("gametdb", "launchbox") }.orEmpty()

private val PROVIDER_RANK = listOf("xlenore", "libretro", "launchbox", "kirkland", "psxdatacenter", "gametdb")

private fun physicalProduct(value: String): String = value.uppercase().trim()
    .replace(Regex("^(?:CTR|KTR|NTR|TWL|NDS|PSP)-(?:[PN]-)?"), "")
    .replace(Regex("-(?:EUR|USA|UKV|JPN|JAP|AUS|KOR|FRA|GER|ESP|ITA|\\d{2})$"), "").filter(Char::isLetterOrDigit)

internal fun physicalProductMatches(a: String, b: String): Boolean = physicalProduct(a) == physicalProduct(b)

private val sortedTitleArticle = Regex(""",\s*the(?=\s*(?:[-:–]|$))""", RegexOption.IGNORE_CASE)

internal fun physicalArtworkKeys(console: Console, productCode: String?, titleId: String?, filename: String? = null, title: String? = null): List<String> {
    val stem = filename?.substringBeforeLast('.')?.replace(Regex("\\.(?:nkit|nds|dsi|ids|srl)$", RegexOption.IGNORE_CASE), "")
    val names = listOfNotNull(stem, title).map {
        val bare = it.replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]"), "").trim()
        Normalizer.normalize(bare, Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "")
            .lowercase(java.util.Locale.ROOT).replace(sortedTitleArticle, "").replace(Regex("^the\\s+"), "")
            .replace("&", "and").replace("+", "plus").replace(Regex("[^\\p{L}\\p{N}]"), "")
    }.filter(String::isNotEmpty).map { "${physicalConsole(console)}:name:$it" }
    return (releaseArtworkKeys(console, productCode, titleId, filename, title) + names).distinct()
}

private fun releaseArtworkKeys(console: Console, productCode: String?, titleId: String?, filename: String?, title: String?): List<String> {
    val original = compatKeys(console, productCode, titleId)
    if (console == Console.SWITCH) {
        val stem = filename?.replace(Regex("\\.(?:nsp|nsz|xci|xcz)$", RegexOption.IGNORE_CASE), "")
        val titles = listOfNotNull(title, stem).map {
            physicalTitle(it.replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]"), ""))
        }.filter { it.any(Char::isLetter) }
        return (original + titles.map { "switch:name:$it" }).distinct()
    }
    if (console == Console.WII_U && productCode?.trim()?.matches(Regex("[A-Za-z0-9]{6}")) == true)
        return (original + "wiiu:${productCode.trim().uppercase(java.util.Locale.ROOT)}").distinct()
    val classicConsole = console in setOf(Console.NES, Console.SNES, Console.N64)
    val nameKey = if (classicConsole && filename != null) {
        val stem = filename.replace(Regex("\\.(?:nes|sfc|smc|n64|z64|v64|zip|7z)$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\([^)]*\\)|\\[[^\\]]*\\]"), "")
            .replace(sortedTitleArticle, "")
        val title = Normalizer.normalize(stem, Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "")
            .lowercase(java.util.Locale.ROOT).replace(Regex("^the\\s+"), "").replace("&", "and")
            .replace(Regex("[^a-z0-9]"), "")
        title.takeIf { it.contains(Regex("[a-z]")) }?.let { "${console.name.lowercase(java.util.Locale.ROOT)}:name:$it" }
    } else null
    val crcPrefix = when (console) { Console.NES -> "NES-"; Console.SNES -> "SNES-"; Console.N64 -> "N64-"; else -> null }
    val crcKey = crcPrefix?.let { prefix ->
        productCode?.trim()?.uppercase()?.removePrefix(prefix)?.takeIf { it.matches(Regex("[0-9A-F]{8}")) }
            ?.let { "${prefix.removeSuffix("-").lowercase()}:$it" }
    }
    if (classicConsole) return (original + listOfNotNull(nameKey, crcKey)).distinct()
    val normalized = productCode?.let(::physicalProduct)?.takeIf { it.matches(Regex("[A-Z0-9]{4}")) }
    val prefix = when (console) { Console.DS -> "ds"; Console.THREE_DS -> "3ds"; else -> null }
    return if (normalized != null && prefix != null) (original + listOf("$prefix:${normalized.dropLast(1)}", "$prefix:$normalized")).distinct() else original
}

internal fun physicalRomRegion(rom: Rom): String? = physicalArtworkRegion(rom.console, rom.productCode, rom.titleIdHex, rom.filename)

/**
 * The code that names the ROM's release, null when it names none. A 3DS game code ending in A (`CTR-P-AT3A`) is a
 * region-free cartridge: it matches none of the printed releases (AT3P, AT3E), and taken as one it threw out every
 * real box and let a US one through for a European dump.
 */
internal fun physicalReleaseCode(console: Console, productCode: String?): String? =
    productCode?.takeUnless { console == Console.THREE_DS && physicalProduct(it).let { code -> code.length == 4 && code.endsWith('A') } }

internal fun physicalReleaseCode(rom: Rom): String? = physicalReleaseCode(rom.console, rom.productCode)

internal fun physicalArtworkRegion(console: Console, productCode: String?, titleId: String?, filename: String): String? {
    val canonical = productCode?.let(::physicalProduct)?.takeIf { it.matches(Regex("[A-Z0-9]{4}")) }
    val code = when {
        canonical != null && console == Console.DS -> "NDS-$canonical-01"
        canonical != null && console == Console.THREE_DS -> "CTR-P-$canonical"
        else -> productCode
    }
    val region = RomTagReader.read(console, code, titleId, filename).region
    // A region-free code says nothing of where the box was sold; the dump's name does.
    if (region == "World") RomTagReader.read(console, null, null, filename).region?.let { return it }
    return region
}

private fun regionCompatible(candidate: String?, desired: String?): Boolean {
    val actual = physicalRegion(candidate)
    val target = physicalFamily(physicalRegion(desired)) ?: return true
    return actual == "WORLD" || actual != null && physicalFamily(actual) == target
}

/** One lot: what one provider printed for one release, in one market and one edition. */
private fun groupKey(asset: PhysicalAsset) = listOf(asset.source.optString("provider"), asset.source.optString("id"),
    physicalRegion(asset.region).orEmpty(), asset.edition?.lowercase().orEmpty())

/**
 * Every lot this ROM could wear, best first; each slot holds its images best first, so a dead address falls back
 * inside the lot before the next lot is tried. Another region's box only comes when the ROM's own region has none.
 * A lot keeps its own faces; a back, spine or media it lacks is borrowed from the closest lot that has one (see
 * [borrowMissing]), since a blank back or spine on a case looked worse than a print from a neighbouring market.
 */
internal fun rankPhysicalLots(
    candidates: Map<String, List<PhysicalAsset>>,
    productCode: String?,
    preferredRegion: String?,
    chosenFrontUrl: String? = null,
    language: String? = null,
    country: String? = null,
    sharpHeight: Int = 0,
): List<Map<String, List<PhysicalAsset>>> {
    val chosen = chosenFrontUrl?.let { url -> candidates["front"]?.firstOrNull { it.url == url } }
    if (chosenFrontUrl != null && chosen == null) return listOf(mapOf("front" to listOf(PhysicalAsset(chosenFrontUrl, "box-front",
        source = JSONObject().put("provider", "user-selection")))))
    val region = physicalRegion(preferredRegion)
    val home = physicalRegion(country)
    fun exactCode(asset: PhysicalAsset) = productCode != null && asset.productCodes.any { physicalProductMatches(it, productCode) }
    fun sameRelease(asset: PhysicalAsset) = productCode == null || asset.productCodes.isEmpty() || exactCode(asset)
    fun lots(regional: Boolean) = candidates.flatMap { (slot, assets) -> assets.filter {
        if (chosen != null) groupKey(it) == groupKey(chosen)
        else sameRelease(it) && (!regional || regionCompatible(it.region, region) || exactCode(it))
    }.map { slot to it } }.groupBy { (_, asset) -> groupKey(asset) }.values
    fun faced(lots: Collection<List<Pair<String, PhysicalAsset>>>) = lots.any { lot -> lot.any { it.first == "front" || it.first == "full" } }
    val groups = lots(regional = true).takeIf { faced(it) } ?: lots(regional = false)
    fun languageTier(asset: PhysicalAsset): Int {
        val printed = printedLanguages(asset)
        return when {
            language != null && language in printed -> when {
                printed.size == 1 -> 4
                printed.size <= 3 -> 3
                else -> 2
            }
            "en" in printed && printed.size <= 3 && physicalRegion(asset.region).let { it in EUROPE || physicalFamily(it) != "PAL" } -> 1
            else -> 0
        }
    }
    // The generic European print before one country's in another language, and Europe before Australia.
    fun marketRank(market: String?): Int = when {
        market == null -> 0
        region != null && region != "EU" && market == region -> 3
        region == null && market == home -> 3
        market == "EU" -> 2
        market in EUROPE -> 1
        else -> 0
    }
    // A PAL or region-free game is sold in many languages and the player's comes first; any other keeps its market.
    val languageFirst = physicalFamily(region) == null || physicalFamily(region) == "PAL"
    fun language(lot: List<Pair<String, PhysicalAsset>>) = languageTier(lot.first().second)
    fun exact(lot: List<Pair<String, PhysicalAsset>>) = lot.any { exactCode(it.second) }
    fun market(lot: List<Pair<String, PhysicalAsset>>) = marketRank(physicalRegion(lot.first().second.region))
    // GameTDB's Wii wraps stop at 680 px and libretro's fronts at 680: blown up to the zoom's 1024 px face they blur.
    // A box printed at [sharpHeight] comes first, if it is printed in the player's language, in English or as the
    // generic European print: a sharp Spanish box is no better than a soft French one. Twice that height only wins
    // among prints in the same language.
    fun readable(lot: List<Pair<String, PhysicalAsset>>) = !languageFirst || language(lot) >= 1 ||
        physicalRegion(lot.first().second.region).let { it == null || it == "EU" || it == "WORLD" }
    fun shape(lot: List<Pair<String, PhysicalAsset>>) =
        lot.groupBy({ it.first }, { it.second }).mapValues { (slot, assets) ->
            val ordered = assets.distinctBy { it.url }.sortedWith(compareByDescending<PhysicalAsset> { exactCode(it) }
                .thenByDescending { if (slot == "media") MEDIA_RANK.indexOf(mediaKind(it)) else 0 }
                .thenByDescending { it.area })
            if (slot == "front" && chosen != null) listOf(chosen) + ordered.filter { it.url != chosen.url } else ordered
        }
    val shaped = groups.associateWith(::shape)
    val own = groups.map { groupKey(it.first().second) }.toSet()
    val others = if (chosen != null) emptyList() else lots(regional = false).filter { groupKey(it.first().second) !in own }
    // Whether the case ends up with a back and a spine, its own or lent: whoever lends, the answer is the same.
    val sided = if (sharpHeight <= 0) emptyMap() else {
        val farShaped = others.map(::shape)
        groups.associateWith { group ->
            borrowMissing(shaped.getValue(group), shaped.values.toList(), farShaped).let { lot ->
                ("back" in lot || "full" in lot) && ("spine" in lot || "full" in lot)
            }
        }
    }
    // A sharp front on a case left without a back or a spine looked worse than a soft but whole print (Inazuma
    // Eleven Strikers: an English front and back, no spine, against the French GameTDB wrap).
    fun sharpAt(lot: List<Pair<String, PhysicalAsset>>, height: Int) = sharpHeight > 0 && readable(lot) &&
        (sided[lot] != false || sided.values.none { it }) &&
        lot.any { (slot, asset) -> (slot == "front" || slot == "full") && (asset.height ?: 0) >= height }
    // A box printed in the player's language outranks a fuller set printed in another one.
    val closeness = compareByDescending<List<Pair<String, PhysicalAsset>>> { lot -> sharpAt(lot, sharpHeight) }
        .thenByDescending { lot -> if (languageFirst) language(lot) else 0 }
        .thenByDescending { lot -> sharpAt(lot, sharpHeight * 2) }
        .thenByDescending { lot -> exact(lot) }
        .thenByDescending { lot -> market(lot) }
        .thenByDescending { lot -> language(lot) }
        .thenByDescending { lot -> lot.first().second.edition == null }
        .thenByDescending { lot -> lot.map { it.first }.toSet().size }
        .thenByDescending { lot -> PROVIDER_RANK.indexOf(lot.first().second.source.optString("provider")) }
        .thenByDescending { lot -> lot.filter { it.first == "front" || it.first == "full" }.maxOfOrNull { it.second.area } ?: 0L }
    val faced = compareByDescending<List<Pair<String, PhysicalAsset>>> { lot -> lot.any { it.first == "front" || it.first == "full" } }
    // A lot without a face of its own still lends its back: closeness alone orders the lenders. Another region's
    // back or spine comes last, and only where the ROM's own region has none at all.
    val lenders = groups.sortedWith(closeness).map { shaped.getValue(it) }
    val far = others.sortedWith(closeness).map(::shape)
    return groups.sortedWith(faced.then(closeness)).map { borrowMissing(shaped.getValue(it), lenders, far, sharpHeight) }
}

/**
 * [lot] with the back, spine and media it lacks taken from [lenders], closest first: the same language and market
 * ahead, a lot with no front of its own included. Its own wrap is cut into the back and spine of the same print and
 * is only overruled when it is below [sharpHeight] and a near lender has a sharp side (GameTDB's 570 px medium Switch
 * scans); the front is never borrowed; a named reprint lends nothing to another print; only an English print lends (the
 * owner's rule: a stand-in side is in English, whatever the front's language), the generic European print counted
 * as one; and another region's back or spine ([far]) only stands in where no lot of the ROM's region has one.
 */
private fun borrowMissing(
    lot: Map<String, List<PhysicalAsset>>,
    lenders: List<Map<String, List<PhysicalAsset>>>,
    far: List<Map<String, List<PhysicalAsset>>>,
    sharpHeight: Int = 0,
): Map<String, List<PhysicalAsset>> {
    val edition = lot.values.firstOrNull()?.firstOrNull()?.edition
    fun samePrint(donor: Map<String, List<PhysicalAsset>>) = donor.values.firstOrNull()?.firstOrNull()?.edition.let { it == null || it == edition }
    fun english(donor: Map<String, List<PhysicalAsset>>) = donor.values.firstOrNull()?.firstOrNull()
        ?.let { "en" in printedLanguages(it) || physicalRegion(it.region) == "EU" } == true
    val near = lenders.filter { it !== lot && samePrint(it) && english(it) }
    val farther = far.filter { samePrint(it) && english(it) }
    val result = lot.toMutableMap()
    fun sharp(asset: PhysicalAsset) = (asset.height ?: 0) >= sharpHeight
    fun soft(slot: String) = slot !in result || sharpHeight > 0 && result.getValue(slot).none(::sharp)
    fun borrow(slot: String, from: List<Map<String, List<PhysicalAsset>>>, sharpen: Boolean = false) {
        val offered = from.flatMap { it[slot].orEmpty() }.distinctBy { it.url }.let { list -> if (sharpHeight > 0) list.sortedByDescending(::sharp) else list }
        val own = result[slot]
        when {
            own == null -> offered.takeIf { it.isNotEmpty() }?.let { result[slot] = it }
            sharpen && soft(slot) -> offered.filter(::sharp).takeIf { it.isNotEmpty() }?.let { result[slot] = it + own }
        }
    }
    if ("full" !in lot || "front" in lot && soft("full")) {
        for (from in listOf(near, farther)) {
            // A lot printed from its wrap alone keeps it whole: that wrap is its front too.
            val sharpen = from === near && sharpHeight > 0 && "front" in lot
            borrow("back", from, sharpen)
            borrow("spine", from, sharpen)
            if (soft("back") || soft("spine")) borrow("full", from, sharpen)
        }
    }
    if ("full" !in lot && "back" in result) {
        val backups = (near + farther).flatMap { it["back"].orEmpty() }
        if (backups.isNotEmpty()) result["back"] = (result.getValue("back") + backups).distinctBy { it.url }
    }
    // A dead front falls back to the same region's next fronts before a borrowed wrap is cut into one.
    if ("front" in lot && "full" !in lot && "full" in result) {
        result["front"] = (lot.getValue("front") + lenders.filter(::samePrint).flatMap { it["front"].orEmpty() }).distinctBy { it.url }
    }
    // A cartridge's label says its region on its face: never another region's.
    borrow("media", near)
    return result
}

// A label is printed to be a texture; a photograph is the whole cartridge, usable as one only once it was cropped.
private val MEDIA_RANK = listOf("cartridge-photo", "cropped-photo", "disc-scan", "label")

private fun mediaKind(asset: PhysicalAsset) = if (asset.type == "cartridge-photo" && asset.crop != null) "cropped-photo" else asset.type

/** The best lot's best image per slot. */
internal fun selectPhysicalAssets(candidates: Map<String, List<PhysicalAsset>>, productCode: String?, preferredRegion: String?, chosenFrontUrl: String? = null, language: String? = null, country: String? = null): Map<String, PhysicalAsset> =
    rankPhysicalLots(candidates, productCode, preferredRegion, chosenFrontUrl, language, country).firstOrNull()?.mapValues { it.value.first() }.orEmpty()

internal fun switchSleeveFits(width: Int, height: Int, wrap: Boolean = false): Boolean =
    width.toFloat() / height in (if (wrap) 1.15f..1.55f else 0.50f..0.76f)

internal fun physicalTitle(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("^the\\s+"), "").replace("&", "and")
    .replace(Regex("[^a-z0-9]+"), "")

internal fun matchingPhysicalManuals(manuals: List<PhysicalManual>, console: String, title: String, productCode: String?, region: String?, identityMatched: Boolean = false, language: String? = null): List<PhysicalManual> =
    manuals.filter { manual ->
        manual.console == console &&
            (if (productCode != null && manual.productCodes.isNotEmpty()) manual.productCodes.any { physicalProductMatches(it, productCode) }
            else identityMatched || physicalTitle(manual.title) == physicalTitle(title)) &&
            (region == null || manual.regions.any { regionCompatible(it, region) } ||
                manual.regions.isEmpty() && productCode != null && manual.productCodes.any { physicalProductMatches(it, productCode) })
    }.distinctBy { it.id }.sortedWith(compareByDescending<PhysicalManual> { language != null && language in it.languages }
        .thenByDescending { it.productCodes.isNotEmpty() }.thenByDescending { "en" in it.languages })
