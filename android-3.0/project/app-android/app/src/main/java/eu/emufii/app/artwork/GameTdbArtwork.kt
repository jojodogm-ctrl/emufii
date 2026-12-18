package eu.emufii.app.artwork

import eu.emufii.app.appCatalogue

import android.content.Context
import coil3.SingletonImageLoader
import coil3.network.HttpException
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException

internal object GameTdbArtwork {
    private const val BASE = "https://art.gametdb.com"
    private val gameCode = Regex("[A-Z0-9]{4}")
    private val dsProduct = Regex("NDS-([A-Z0-9]{4})-[0-9]{2}")
    private val threeDsProduct = Regex("(?:CTR|KTR)-[A-Z]-([A-Z0-9]{4})")
    private val discId = Regex("[A-Z0-9]{6}")
    private val countries = mapOf(
        'E' to "US", 'P' to "EN", 'J' to "JA", 'K' to "KO", 'F' to "FR", 'D' to "DE",
        'S' to "ES", 'I' to "IT", 'H' to "NL", 'U' to "AU"
    )

    private val regionalPrint = mapOf("EU" to 'P', "UK" to 'P', "US" to 'E', "JP" to 'J', "KR" to 'K', "AU" to 'U')
    private val europeanMarkets = mapOf("fr" to "FR", "de" to "DE", "es" to "ES", "it" to "IT", "nl" to "NL", "pt" to "PT")

    private fun printCode(console: Console, productCode: String?, region: String?): String? {
        val product = productCode?.trim()?.uppercase() ?: return null
        val code = when (console) {
            Console.DS -> product.takeIf(gameCode::matches) ?: dsProduct.matchEntire(product)?.groupValues?.get(1)
            Console.THREE_DS -> product.takeIf(gameCode::matches) ?: threeDsProduct.matchEntire(product)?.groupValues?.get(1)
            Console.WII, Console.GAMECUBE -> product.takeIf(discId::matches)
            else -> null
        } ?: return null
        if (console == Console.THREE_DS && code.endsWith('A')) {
            val market = physicalRegion(region)
            val suffix = regionalPrint[market] ?: 'P'.takeIf { market in europeanMarkets.values }
            return suffix?.let { code.dropLast(1) + it }
        }
        return code.takeIf { it[3] in countries }
    }

    fun supports(rom: Rom): Boolean = !appCatalogue.release && printCode(rom.console, rom.productCode, physicalRomRegion(rom)) != null

    internal fun candidates(console: Console, productCode: String?, region: String?, language: String): Map<String, List<PhysicalAsset>> {
        val code = printCode(console, productCode, region) ?: return emptyMap()
        val country = countries.getValue(code[3])
        val handheld = console == Console.DS || console == Console.THREE_DS
        val platform = if (handheld) physicalConsole(console) else "wii"
        val extension = if (handheld) "jpg" else "png"
        val markets = if (country == "EN") listOfNotNull(europeanMarkets[language], country).distinct() else listOf(country)
        val sideMarkets = if (country == "EN") (markets + listOf("AU", "FR", "DE", "IT")).distinct() else markets
        val source = JSONObject().put("provider", "gametdb").put("id", code).put("direct", true)
        fun assets(type: String, folders: List<String>, places: List<String>) = places.flatMap { place ->
            val market = when (place) { "EN" -> "UK"; "JA" -> "JP"; "KO" -> "KR"; else -> place }
            folders.map { folder -> PhysicalAsset("$BASE/$platform/$folder/$place/$code.$extension", type,
                region = market, productCodes = listOf(code), source = source, match = "product-code") }
        }
        return buildMap {
            put("front", assets("box-front", if (handheld) listOf("coverHQ", "cover") else listOf("cover"), markets))
            if (handheld) put("back", assets("box-back", listOf("backHQ"), sideMarkets))
            val wraps = assets("box-full", listOf("coverfullHQ"), sideMarkets)
            val medium = if (handheld) assets("box-full", listOf("coverfullM"), sideMarkets) else emptyList()
            put("full", wraps + medium + assets("box-full", listOf("coverfull"), markets))
        }
    }

    suspend fun front(context: Context, rom: Rom): String? = withContext(Dispatchers.IO) {
        if (appCatalogue.release) return@withContext null
        val fronts = candidates(rom.console, rom.productCode, physicalRomRegion(rom), physicalLanguage(context))["front"].orEmpty()
        for (front in fronts) {
            if (MissingArtwork.contains(context, front.url)) continue
            if (CoverThumbs.prepare(context, rom, front.url)) return@withContext front.url
            if (!MissingArtwork.contains(context, front.url)) throw IOException("GameTDB cover request failed")
        }
        null
    }

    suspend fun availableFront(context: Context, fronts: List<PhysicalAsset>): PhysicalAsset? {
        if (appCatalogue.release) return null
        val loader = SingletonImageLoader.get(context)
        for (front in fronts) {
            if (MissingArtwork.contains(context, front.url)) continue
            val request = ImageRequest.Builder(context).data(front.url).size(192).build()
            when (val result = withTimeoutOrNull(5_000) { loader.execute(request) }) {
                is SuccessResult -> return front
                is ErrorResult -> if ((result.throwable as? HttpException)?.response?.code !in listOf(404, 410)) {
                    throw IOException("GameTDB cover request failed", result.throwable)
                }
                null -> throw IOException("GameTDB cover request timed out")
            }
        }
        return null
    }
}
