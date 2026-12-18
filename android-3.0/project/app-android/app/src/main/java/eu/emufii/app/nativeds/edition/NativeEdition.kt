package eu.emufii.app.nativeds.edition

import org.json.JSONObject
import java.net.URI

/** One entry of the native catalogue's `editions`: our BPS over the player's own dump, never a hosted ROM. */
data class NativeEdition(
    val gameId: String,
    val title: String,
    val baseGameCode: String,
    val baseSha256: String,
    val baseBytes: Long,
    val patchUrl: URI,
    val patchSha256: String,
    val patchBytes: Long,
    val resultSha256: String,
    val resultBytes: Long,
    val saveBytes: Long,
    val service: String,
    val provision: String,
    val intents: List<String>,
) {
    companion object {
        const val KART = "mkds-amcp-edition"
        const val BROS = "nsmb-a2dp-edition"
        const val KART_PROFILE = "emufii-kart-profile-v1"
        private val HEX64 = Regex("[0-9a-f]{64}")
        private val ID = Regex("[a-z0-9-]{1,48}")

        fun parseCatalog(catalog: JSONObject, origin: URI): List<NativeEdition> {
            require(catalog.optString("protocol") == "emufii-native-catalog-v1") { "catalogue protocol" }
            val editions = catalog.optJSONArray("editions") ?: return emptyList()
            return (0 until editions.length()).map { parse(editions.getJSONObject(it), origin) }
        }

        fun parse(entry: JSONObject, origin: URI): NativeEdition {
            val base = entry.getJSONObject("baseRom")
            val patch = entry.getJSONObject("patch")
            val result = entry.getJSONObject("result")
            val online = entry.getJSONObject("online")
            val intents = online.optJSONArray("intents")?.let { list -> (0 until list.length()).map { list.getString(it) } }
                ?: listOfNotNull(online.optString("intent").takeIf { it.isNotEmpty() })
            val url = URI(patch.getString("url"))
            val edition = NativeEdition(
                gameId = entry.getString("gameId"),
                title = entry.getString("title"),
                baseGameCode = base.getString("gameCode"),
                baseSha256 = base.getString("sha256"),
                baseBytes = base.getLong("bytes"),
                patchUrl = url,
                patchSha256 = patch.getString("sha256"),
                patchBytes = patch.getLong("bytes"),
                resultSha256 = result.getString("sha256"),
                resultBytes = result.getLong("bytes"),
                saveBytes = entry.optJSONObject("save")?.optLong("bytes") ?: 0L,
                service = online.getString("service"),
                provision = online.getString("provision"),
                intents = intents,
            )
            require(edition.gameId.matches(ID)) { "edition id" }
            require(patch.getString("format") == "bps") { "patch format" }
            require(edition.baseGameCode.matches(Regex("[A-Z0-9]{4}"))) { "base game code" }
            require(listOf(edition.baseSha256, edition.patchSha256, edition.resultSha256).all { it.matches(HEX64) }) { "edition hashes" }
            require(edition.baseBytes in 1..MAX_ROM && edition.resultBytes in 1..MAX_ROM && edition.patchBytes in 1..MAX_PATCH) { "edition sizes" }
            // The patch is fetched with the device's bearer: it must never leave the catalogue's own origin.
            require(url.scheme == "https" && url.host == origin.host && url.port == origin.port && url.userInfo == null &&
                url.rawQuery == null && url.path == "/native-dsi/editions/${edition.gameId}/patch") { "patch origin" }
            return edition
        }

        private const val MAX_ROM = 512L * 1024 * 1024
        private const val MAX_PATCH = 64L * 1024 * 1024
    }
}
