package eu.emufii.app.library

enum class LibraryLayout { GRID, CAROUSEL, LIST }

enum class LibrarySort { NAME, RECENT, PLAYED, MOST_PLAYED, MANUAL, CONSOLE }

/** What a sort needs beyond the games: when each was last played, for how long, and the player's own order. */
class SortFacts(
    val lastPlayed: (Rom) -> Long = { 0L },
    val playTotal: (Rom) -> Long = { 0L },
    val manualIndex: (Rom) -> Int = { Int.MAX_VALUE },
)

fun List<Rom>.sortedFor(sort: LibrarySort, facts: SortFacts = SortFacts()): List<Rom> {
    if (size < 2) return this
    return when (sort) {
        LibrarySort.NAME, LibrarySort.CONSOLE -> sortedBy { it.sortName }
        LibrarySort.RECENT -> sortedWith(compareByDescending<Rom> { it.addedAt }.thenBy { it.sortName })
        LibrarySort.PLAYED -> sortedByFact(descending = true, facts.lastPlayed)
        LibrarySort.MOST_PLAYED -> sortedByFact(descending = true, facts.playTotal)
        LibrarySort.MANUAL -> sortedByFact(descending = false) { facts.manualIndex(it).toLong() }
    }
}

private class RankedGame(val game: Rom, val rank: Long)

private fun List<Rom>.sortedByFact(descending: Boolean, rank: (Rom) -> Long): List<Rom> {
    val order = if (descending) compareByDescending<RankedGame> { it.rank } else compareBy { it.rank }
    return map { RankedGame(it, rank(it)) }.sortedWith(order.thenBy { it.game.sortName }).map { it.game }
}

/** The player's own order once [moved] is set down next to a game of its row: [shown] is every game in the order on show. */
internal fun placedOrder(shown: List<String>, previous: List<String>, moved: String, after: String?, before: String?): List<String> {
    val keys = shown.filterTo(ArrayList(shown.size + 1)) { it != moved }
    val next = keys.indexOf(before)
    keys.add(if (next >= 0) next else keys.indexOf(after).let { if (it >= 0) it + 1 else keys.size }, moved)
    val held = keys.toHashSet()
    return previous.filterNotTo(keys) { it in held }
}

fun List<Rom>.byConsole(order: List<Console> = emptyList()): List<Pair<Console, List<Rom>>> =
    groupBy { it.console }
        .toList()
        .sortedBy { (console, _) -> console.rankIn(order) }
        .map { (console, roms) -> console to roms.sortedBy { it.sortName } }

/** Where [order] puts the console; one it leaves out comes after every placed one, in its own enum rank. */
fun Console.rankIn(order: List<Console>): Int = order.indexOf(this).let { if (it >= 0) it else order.size + ordinal }
