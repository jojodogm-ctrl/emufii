package eu.emufii.app.library

import java.text.Normalizer

/**
 * The library's search. What is typed is compared with a game's title, its file name and its console, all folded
 * the same way: no case, no accent, no punctuation. Every word typed has to be found, in any order.
 */
object GameSearch {
    /** "Pokémon: Let's Go, Pikachu!" becomes "pokemon let s go pikachu". */
    fun fold(text: String): String {
        val plain = Normalizer.normalize(text, Normalizer.Form.NFD)
        val out = StringBuilder(plain.length)
        var gap = false
        for (ch in plain) {
            when {
                Character.getType(ch) == Character.NON_SPACING_MARK.toInt() -> Unit
                ch.isLetterOrDigit() -> {
                    if (gap && out.isNotEmpty()) out.append(' ')
                    gap = false
                    out.append(ch.lowercaseChar())
                }
                else -> gap = true
            }
        }
        return out.toString()
    }

    /** Lower is closer; null when a word typed is nowhere in the game. */
    fun rank(needle: String, title: String, filename: String, console: String): Int? {
        val asked = fold(needle)
        if (asked.isEmpty()) return 0
        val name = fold(title)
        val words = name.split(' ')
        // "mk8", "ssbb": the first letter of each word, a number kept whole.
        val initials = words.joinToString("") { w -> if (w.firstOrNull()?.isDigit() == true) w else w.take(1) }
        val squeezed = asked.replace(" ", "")
        if (name == asked) return 0
        if (name.startsWith(asked)) return 1
        val tokens = asked.split(' ')
        if (tokens.all { t -> words.any { it.startsWith(t) } }) return 2
        if (name.contains(asked)) return 3
        if (tokens.all { name.contains(it) }) return 4
        if (squeezed.length >= 2 && initials.startsWith(squeezed)) return 5
        if (name.replace(" ", "").contains(squeezed) && squeezed.length >= 3) return 6
        val rest = "$name ${fold(filename.substringBeforeLast('.'))} ${fold(console)}"
        if (tokens.all { rest.contains(it) }) return 7
        // One wrong, missing or extra letter in a word of five or more: "zleda", "pokmon".
        val around = rest.split(' ')
        if (tokens.all { t -> rest.contains(t) || (t.length >= 5 && around.any { near(t, it) }) }) return 8
        return null
    }

    /** A game with several dumps is found by any of their files. */
    fun find(roms: List<Rom>, needle: String): List<Rom> =
        roms.mapNotNull { rom ->
            val files = if (rom.versions.isEmpty()) rom.filename else rom.versions.joinToString(" ") { it.filename.substringBeforeLast('.') } + "."
            rank(needle, rom.displayName, files, rom.console.label)?.let { it to rom }
        }
            .sortedWith(compareBy<Pair<Int, Rom>> { it.first }.thenBy { fold(it.second.displayName) })
            .map { it.second }

    /** [typed] against the start of [word], one edit apart at most; a swap of two neighbours counts as one. */
    private fun near(typed: String, word: String): Boolean {
        for (len in typed.length - 1..typed.length + 1) {
            if (len < 1 || len > word.length) continue
            if (distance(typed, word.substring(0, len)) <= 1) return true
        }
        return false
    }

    private fun distance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 1) return 2
        var before = IntArray(b.length + 1)
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var best = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) best = minOf(best, before[j - 2] + 1)
                next[j] = best
            }
            before = row
            row = next
        }
        return row[b.length]
    }
}
