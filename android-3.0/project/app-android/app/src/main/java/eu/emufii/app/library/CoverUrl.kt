package eu.emufii.app.library

import java.text.Normalizer

fun displayNameFromFilename(filename: String): String {
    val noExt = filename.substringBeforeLast('.', filename)
    val stripped = noExt
        .replace(Regex("""\s*\[[^\]]*\]"""), "")
        .substringBefore(" (")
        .trim()
        .replace(Regex("""\s+"""), " ")
    // 4+ trailing digits is a scene release number; shorter runs are titles ("Portal 2").
    val withoutSceneNumber = stripped.replace(Regex("""\s+\d{4,}$"""), "")
    return withoutSceneNumber.ifBlank { noExt }
}

/**
 * A dump that fails its own checks goes by its file's name: what tells a hack apart stays ("(Debug Menu)",
 * "[T+Fre]"), the scene number, region, languages, revision and dump flags go, and a name with no space at all has
 * its dashes and underscores opened into spaces.
 */
fun ownTitleFromFilename(filename: String): String = cleanDumpTitle(filename.substringBeforeLast('.', filename))

internal fun cleanDumpTitle(stem: String): String {
    val kept = FILE_TAG.replace(stem.replace(SCENE_NUMBER, "")) { tag ->
        if (fileMetadata(tag.groupValues[1])) "" else " " + tag.value.trim()
    }
    val spaced = kept.replace(FILE_SPACES, " ").trim().trim('-', '_').trim()
    val opened = if (' ' in spaced) spaced else spaced.replace('_', ' ').replace('-', ' ').replace(FILE_SPACES, " ").trim()
    return opened.ifBlank { stem }
}

private val trailingArticle = Regex("""^(.+?), (The|A|An|Le|La|Les|Der|Die|Das|El|Los|Las|Il)(?= - |$)""", RegexOption.IGNORE_CASE)
private val latinAccents = Regex("""(\p{sc=Latin})\p{M}+""")
private val punctuation = Regex("""[^\p{L}\p{M}\p{N}]+""")

internal fun dumpTitleKey(title: String): String {
    val name = cleanDumpTitle(title).replace(trailingArticle, "$2 $1").replace("&", " and ")
    return Normalizer.normalize(name, Normalizer.Form.NFKD).lowercase()
        .replace(latinAccents, "$1").replace(punctuation, " ").trim()
}

private val FILE_SPACES = Regex("""\s+""")
private val SCENE_NUMBER = Regex("""^\d{3,5}\s*-\s*""")

// Brackets escaped on purpose: Android's ICU regex rejects what the JVM accepts.
private val FILE_TAG = Regex("""\s*[(\[]([^()\[\]]*)[)\]]""")

private fun fileMetadata(tag: String): Boolean {
    val t = tag.trim()
    if (t.isEmpty()) return true
    if (t.split(',').all { it.trim().uppercase() in FILE_REGIONS }) return true
    return FILE_LANGUAGES.matches(t) || FILE_REVISION.matches(t) || FILE_DUMP_FLAG.matches(t) ||
        t.uppercase() in setOf("NDSI ENHANCED", "DSI ENHANCED")
}

private val FILE_REGIONS = setOf(
    "USA", "US", "U", "EUROPE", "EUR", "EU", "E", "JAPAN", "JPN", "JP", "J", "WORLD", "W", "KOREA", "K", "CHINA",
    "TAIWAN", "AUSTRALIA", "A", "FRANCE", "FR", "F", "GERMANY", "DE", "G", "SPAIN", "ES", "S", "ITALY", "IT", "I",
    "NETHERLANDS", "NL", "SWEDEN", "BRAZIL", "CANADA", "ASIA", "UK", "PAL", "NTSC", "UE", "JU", "JUE",
)

private val FILE_LANGUAGES = Regex("""[A-Z][a-z](\s*[,+]\s*[A-Z][a-z])*|M\d{1,2}""")

private val FILE_REVISION = Regex("""(Rev\s*[0-9A-Z.]+|v\s*\d+(\.\d+)*[a-z]?)""", RegexOption.IGNORE_CASE)

/** No-Intro and GoodTools dump flags: verified, alternate, bad, fixed, overdump, pirate. */
private val FILE_DUMP_FLAG = Regex("""!|[abfop]\d*""")

fun shortLabel(displayName: String): String {
    val words = displayName.split(Regex("[\\s._-]+")).filter { it.isNotBlank() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> words.take(2).joinToString("") { it.take(1).uppercase() }
    }
}
