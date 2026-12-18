package eu.emufii.app.meta

import eu.emufii.app.appCatalogue
import org.json.JSONObject
import java.util.Locale

data class GameSummary(val text: String, val credit: WikipediaCredit? = null)

data class WikipediaCredit(
    val language: String,
    private val revision: String? = null,
    private val item: String? = null,
    val shortened: Boolean = false,
) {
    val current: Boolean get() = item != null
    val articleUrl: String?
        get() = when {
            revision != null -> "https://$language.wikipedia.org/wiki/Special:PermanentLink/$revision"
            item != null -> "https://www.wikidata.org/wiki/Special:GoToLinkedPage/${language}wiki/$item"
            else -> null
        }
}

data class GameMeta(
    val keys: List<String>,
    val genreFr: String? = null,
    val genreEn: String? = null,
    val released: String? = null,
    val summaryFr: String? = null,
    val summaryEn: String? = null,
    val screenshots: List<String> = emptyList(),
    val source: String? = null,
    val creditFr: WikipediaCredit? = null,
    val creditEn: WikipediaCredit? = null,
) {
    fun summaryWithCredit(locale: Locale): GameSummary? {
        val french = summaryEn == null || (summaryFr != null && locale.language.equals("fr", ignoreCase = true))
        val text = (if (french) summaryFr else summaryEn) ?: return null
        return GameSummary(text, if (french) creditFr else creditEn)
    }

    fun summaryFor(locale: Locale): String? = summaryWithCredit(locale)?.text

    fun genreFor(locale: Locale): String? {
        val both = if (locale.language.equals("fr", ignoreCase = true)) genreFr ?: genreEn
        else genreEn ?: genreFr
        return both?.substringBefore(" · ")
    }

    fun isEmpty(locale: Locale): Boolean =
        genreFor(locale) == null && released == null && screenshots.isEmpty() &&
            summaryFor(locale) == null
}

class GameMetaDb private constructor(private val byKey: Map<String, GameMeta>) {
    val size: Int get() = byKey.size

    fun metaFor(keys: List<String>): GameMeta? = keys.firstNotNullOfOrNull { byKey[it] }

    companion object {
        val EMPTY = GameMetaDb(emptyMap())

        fun parse(json: String): GameMetaDb = runCatching {
            val games = JSONObject(json).optJSONArray("games") ?: return@runCatching EMPTY
            val map = LinkedHashMap<String, GameMeta>()
            for (i in 0 until games.length()) {
                val obj = games.optJSONObject(i) ?: continue
                val keysArray = obj.optJSONArray("keys") ?: continue
                val keys = (0 until keysArray.length())
                    .mapNotNull { keysArray.optString(it).trim().takeIf(String::isNotEmpty) }
                if (keys.isEmpty()) continue
                val shots = if (appCatalogue.release) null else obj.optJSONArray("screenshots")
                val entry = GameMeta(
                    keys = keys,
                    genreFr = obj.text("genre_fr"),
                    genreEn = obj.text("genre_en"),
                    released = obj.text("released"),
                    summaryFr = obj.text("summary_fr"),
                    summaryEn = obj.text("summary_en"),
                    source = obj.text("source"),
                    creditFr = obj.credit("fr"),
                    creditEn = obj.credit("en"),
                    // https only: a picture fetched in clear is one anybody can replace.
                    screenshots = (0 until (shots?.length() ?: 0))
                        .mapNotNull { shots?.optString(it)?.trim() }
                        .filter { it.startsWith("https://") }
                        .take(4),
                )
                for (key in keys) map.putIfAbsent(key, entry)
            }
            GameMetaDb(map)
        }.getOrDefault(EMPTY)

        private val itemId = Regex("Q[1-9][0-9]{0,17}")
        private val revisionId = Regex("[1-9][0-9]{0,17}")

        private fun JSONObject.credit(language: String): WikipediaCredit? {
            if (text("summary_$language") == null) return null
            val source = text("source")
            if (source != "Wikipedia" && source != "Wikipédia") return null
            val key = "summary_credit_$language"
            if (!has(key)) {
                val item = text("wikidata")?.takeIf(itemId::matches)
                return WikipediaCredit(language, item = item)
            }
            val credit = optJSONObject(key) ?: return WikipediaCredit(language)
            val prefix = "https://$language.wikipedia.org/wiki/"
            val page = credit.text("page")
            val revision = (credit.opt("revision") as? String)?.takeIf(revisionId::matches)
            if (page == null || !page.startsWith(prefix) || page.length == prefix.length ||
                page.any { it.isWhitespace() || it in "?#\\" } || revision == null
            ) return WikipediaCredit(language)
            return WikipediaCredit(language, revision = revision, shortened = credit.optBoolean("shortened"))
        }

        private fun JSONObject.text(key: String): String? =
            optString(key).takeIf { it.isNotBlank() && it != "null" }
    }
}

val LocalGameMetaDb = androidx.compose.runtime.staticCompositionLocalOf { GameMetaDb.EMPTY }
