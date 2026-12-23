package eu.emufii.app.ui.screens.library

import eu.emufii.app.library.Rom

/** A pile on the shelf: one tab's games, [cases] of them stood one behind the other, the first in front. */
internal data class Pile(val tab: LibraryTab, val count: Int, val cases: List<Rom>) {
    val front: Rom get() = cases.first()
}

/**
 * The shelf of piles: one for each of [tabs] that holds a game, All games left out, in their order. A favourite is in
 * two tabs: each pile stands games the others do not show, as long as there are enough to go round.
 */
internal fun shelfPiles(tabs: List<TabEntry>, gamesOf: (LibraryTab) -> List<Rom>): List<Pile> {
    val entries = tabs.filter { it.tab != LibraryTab.All }
    val stood = standCases(entries.map { gamesOf(it.tab) }, PILE_DEPTH, Rom::libraryKey) { !it.console.usesShelfIcon }
    return entries.mapIndexedNotNull { i, entry -> stood[i].takeIf { it.isNotEmpty() }?.let { Pile(entry.tab, entry.count, it) } }
}

/**
 * Up to [depth] entries of each list to stand for it, its front first. A list takes the first entry no other holds;
 * left with none, it takes one from a list that can stand another in its place, and shares its own first entry only
 * when no list can give way. Then each fills up behind its front, with entries no list holds that can stand [behind] one.
 */
internal fun <T> standCases(lists: List<List<T>>, depth: Int, key: (T) -> Any, behind: (T) -> Boolean = { true }): List<List<T>> {
    val holder = HashMap<Any, Int>()
    val fronts = arrayOfNulls<Any>(lists.size)
    fun claim(list: Int, asked: MutableSet<Any>): Boolean {
        val free = lists[list].firstOrNull { key(it) !in holder }
        if (free != null) {
            holder[key(free)] = list
            fronts[list] = free
            return true
        }
        for (entry in lists[list]) {
            val id = key(entry)
            if (!asked.add(id)) continue
            if (claim(holder.getValue(id), asked)) {
                holder[id] = list
                fronts[list] = entry
                return true
            }
        }
        return false
    }
    for (list in lists.indices) claim(list, HashSet())
    return lists.mapIndexed { list, entries ->
        @Suppress("UNCHECKED_CAST")
        val front = fronts[list] as T? ?: entries.firstOrNull() ?: return@mapIndexed emptyList()
        if (depth <= 1 || !behind(front)) return@mapIndexed listOf(front)
        val rest = entries.asSequence().filter { behind(it) && holder.putIfAbsent(key(it), list) == null }.take(depth - 1)
        listOf(front) + rest
    }
}

/** The pile [tab] opens, where the cursor lands on the way back to the shelf; the first when the tab has none. */
internal fun pileOf(piles: List<Pile>, tab: LibraryTab): Int = piles.indexOfFirst { it.tab == tab }.coerceAtLeast(0)

/** The pile [step] away from [tab] in the bumpers' order, round the shelf; null when there is no other. */
internal fun neighbourPile(piles: List<Pile>, tab: LibraryTab, step: Int): LibraryTab? {
    if (piles.size < 2) return null
    val at = piles.indexOfFirst { it.tab == tab }
    if (at < 0) return piles.first().tab
    return piles[(at + step).mod(piles.size)].tab
}

internal const val PILE_DEPTH = 3

/**
 * The games that open the home row: the [slots] played last, the latest first. One never played has no place there,
 * and games played at the same time keep the library's order.
 */
/**
 * The home row: the [slots] games played last open it, the most recent first, and the others follow in the order
 * they came. A game stands once.
 */
internal fun <T> homeRow(games: List<T>, slots: Int, playedAt: (T) -> Long): List<T> {
    val at = games.map(playedAt)
    val opening = lastPlayed(games.indices.toList(), slots) { at[it] }
    if (opening.isEmpty()) return games
    val taken = opening.toHashSet()
    return opening.map(games::get) + games.filterIndexed { i, _ -> i !in taken }
}

internal fun <T> lastPlayed(games: List<T>, slots: Int, playedAt: (T) -> Long): List<T> =
    games.filter { playedAt(it) > 0L }.sortedByDescending(playedAt).take(slots.coerceAtLeast(0))
