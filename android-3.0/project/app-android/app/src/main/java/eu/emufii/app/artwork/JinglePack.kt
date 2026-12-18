package eu.emufii.app.artwork

import com.google.re2j.Pattern
import eu.emufii.app.BuildConfig
import eu.emufii.app.appCatalogue
import eu.emufii.app.library.Console
import eu.emufii.app.library.dumpTitleKey
import org.json.JSONArray
import org.json.JSONObject

internal class JinglePack private constructor(
    private val names: Map<Pair<Console?, String>, String>,
    private val aliases: Map<Pair<Console?, String>, Alias?>,
    private val patterns: Map<Console?, List<Pair<Pattern, String>>>,
) {
    private class Alias(val title: String, val file: String)

    fun find(console: Console, titles: List<String>, regionalTitles: () -> Sequence<String>): String? {
        val candidates = linkedSetOf<String>()
        val keys = linkedSetOf<String>()
        val allTitles = sequence {
            yieldAll(titles)
            yieldAll(regionalTitles())
        }
        for (title in allTitles) {
            if (title.isBlank() || !candidates.add(title)) continue
            val key = dumpTitleKey(title)
            if (key.isEmpty() || !keys.add(key)) continue
            names[console to key]?.let { return it }
        }
        fun alias(scope: Console?) = keys.firstNotNullOfOrNull { key ->
            aliases[scope to key]?.file
        }
        fun pattern(scope: Console?) = candidates.firstNotNullOfOrNull { title ->
            patterns[scope]?.firstOrNull { (regex, _) -> regex.matcher(title.take(256)).find() }?.second
        }
        return alias(console) ?: pattern(console) ?: keys.firstNotNullOfOrNull { names[null to it] }
            ?: alias(null) ?: pattern(null)
    }

    fun find(console: Console, title: String): String? = find(console, listOf(title)) { emptySequence() }

    companion object {
        fun parse(json: JSONObject): JinglePack {
            val names = mutableMapOf<Pair<Console?, String>, String>()
            val aliases = mutableMapOf<Pair<Console?, String>, Alias?>()
            val patterns = mutableMapOf<Console?, MutableList<Pair<Pattern, String>>>()
            var hasIndex = false
            for (key in json.keys()) {
                val entries = json.optJSONArray(key) ?: continue
                val console = when (key) {
                    "entries" -> null
                    "pc steam & multiplat" -> Console.WINDOWS
                    "psv" -> Console.PS_VITA
                    else -> Console.forFolder(key) ?: continue
                }
                hasIndex = true
                add(entries, console, names, aliases, patterns)
            }
            require(hasIndex)
            return JinglePack(names, aliases, patterns)
        }

        private fun add(
            entries: JSONArray,
            console: Console?,
            names: MutableMap<Pair<Console?, String>, String>,
            aliases: MutableMap<Pair<Console?, String>, Alias?>,
            patterns: MutableMap<Console?, MutableList<Pair<Pattern, String>>>,
        ) {
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val title = (entry.opt("name") as? String)?.takeIf { it.isNotBlank() }
                    ?: (entry.opt("game") as? String) ?: continue
                val path = (entry.opt("file") as? String)?.takeIf(::validPath) ?: continue
                val key = dumpTitleKey(title.take(256))
                if (key.isEmpty()) continue
                names.putIfAbsent(console to key, path)
                val regex = (entry.opt("regex") as? String)?.takeIf { it.isNotBlank() && it.length <= 8192 } ?: continue
                val generated = generatedAliases(regex)
                if (generated != null) {
                    val target = Alias(key, path)
                    for (alias in generated) {
                        if (alias == key || key.startsWith("$alias ")) continue
                        val scoped = console to alias
                        if (scoped !in aliases) aliases[scoped] = target
                        else if (aliases[scoped]?.title != key) aliases[scoped] = null
                    }
                    continue
                }
                if (regex.length > 200) continue
                val scoped = patterns.getOrPut(console) { mutableListOf() }
                if (scoped.size >= 256) continue
                runCatching { Pattern.compile(regex, Pattern.CASE_INSENSITIVE) }.getOrNull()?.let { scoped.add(it to path) }
            }
        }

        private val words = Regex("[a-z0-9 ]+")
        private val numberChoice = Regex("""\(\?:([0-9]+|[ivxlcdm]+)\|([0-9]+|[ivxlcdm]+)\)""")

        // The community index encodes whole title aliases as regex alternatives. Index them once instead of
        // running thousands of suffix matches against every game (e.g. "Kirby" can be a generated suffix).
        private fun generatedAliases(regex: String): List<String>? {
            if (!regex.startsWith("(?:") || !regex.endsWith("$)") || "$|" !in regex || "[^a-z0-9]+" !in regex) return null
            val result = mutableListOf<String>()
            for (branch in regex.substring(3, regex.length - 2).split("$|")) {
                val title = branch.replace("[^a-z0-9]+", " ")
                if (words.matches(title)) {
                    result.add(title)
                    continue
                }
                if (!words.matches(title.replace(numberChoice, "1"))) return null
                var variants = listOf(title)
                while (numberChoice.containsMatchIn(variants.first())) {
                    if (variants.size >= 8) return null
                    variants = variants.flatMap { value ->
                        val choice = numberChoice.find(value)!!
                        listOf(value.replaceRange(choice.range, choice.groupValues[1]), value.replaceRange(choice.range, choice.groupValues[2]))
                    }
                }
                result.addAll(variants)
            }
            return result
        }

        private fun validPath(path: String): Boolean =
            path.length in 1..512 && path.none { it.isISOControl() || it in "\\:?#%" } &&
                path.split('/').none { it.isBlank() || it == "." || it == ".." } &&
                path.substringAfterLast('.').lowercase() in setOf("mp3", "ogg", "wav", "flac", "aac", "m4a")
    }
}

internal fun jingleSourceFor(selection: String): String =
    if (BuildConfig.BUILD_TYPE == "release") selection else selection.ifBlank { "Flapperultra02/Cocoon-Community-Jingles" }

internal fun jingleRepository(value: String): String? {
    val slug = value.trim().removePrefix("https://github.com/").trimEnd('/').removeSuffix(".git")
    return slug.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,39}/[A-Za-z0-9_.-]{1,100}")) &&
        it.substringAfter('/') !in setOf(".", "..") && !appCatalogue.blocked("raw.githubusercontent.com", it) }
}
