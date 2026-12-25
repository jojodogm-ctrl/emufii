package eu.emufii.app.ui.screens.library

import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.settings.SettingsStore

/** What a pile holds: one console's games, the favourites, the ones played online, or a folder the player made. */
internal sealed interface PileId {
    /** How the player's page stores the pile. */
    val token: String

    data class OfConsole(val console: Console) : PileId {
        override val token: String get() = console.name
    }

    data object Favorites : PileId {
        override val token: String get() = SettingsStore.TAB_FAVORITES
    }

    data object Online : PileId {
        override val token: String get() = ONLINE
    }

    /** By the id the folder was given when it was made: its name is the player's to change. */
    data class Folder(val id: String) : PileId {
        override val token: String get() = FOLDER + id
    }

    companion object {
        private const val ONLINE = "*online"
        private const val FOLDER = "+"

        fun of(token: String): PileId? = when {
            token == SettingsStore.TAB_FAVORITES -> Favorites
            token == ONLINE -> Online
            token.startsWith(FOLDER) -> token.removePrefix(FOLDER).takeIf { it.isNotEmpty() }?.let(::Folder)
            else -> Console.entries.firstOrNull { it.name == token }?.let(::OfConsole)
        }
    }
}

/** The pile a tab opens. All games is the home row: it has none. */
internal val LibraryTab.pile: PileId? get() = when {
    shelved != null -> shelved
    favorites -> PileId.Favorites
    console != null -> PileId.OfConsole(console)
    else -> null
}

/** A pile on the shelf: [cases] of its [count] games stood one behind the other, the first in front. */
internal data class Pile(val id: PileId, val count: Int, val cases: List<Rom>) {
    val front: Rom? get() = cases.firstOrNull()
}

/** A pile to stand: its games in the order of its row, and the one its owner put in [front]. */
internal class PileGames(val id: PileId, val games: List<Rom>, val front: Rom? = null)

/**
 * The shelf of piles, in the order given. A game is often in several, a favourite in its console's too: each pile
 * stands games the others do not show, as long as there are enough to go round. One with no game is left out, except
 * a folder of the player's, which waits for its first.
 */
internal fun shelfPiles(piles: List<PileGames>): List<Pile> {
    val stood = standCases(piles.map { it.games }, PILE_DEPTH, Rom::libraryKey, { !it.console.usesShelfIcon }) { piles[it].front }
    return piles.mapIndexedNotNull { i, pile ->
        if (stood[i].isEmpty() && pile.id !is PileId.Folder) null else Pile(pile.id, pile.games.size, stood[i])
    }
}

/**
 * Up to [depth] entries of each list to stand for it, its front first. A list takes the first entry no other holds;
 * left with none, it takes one from a list that can stand another in its place, and shares its own first entry only
 * when no list can give way. Then each fills up behind its front, with entries no list holds that can stand [behind] one.
 * The front [chosen] for a list is its front whatever the others hold, and is never given away.
 */
internal fun <T> standCases(
    lists: List<List<T>>,
    depth: Int,
    key: (T) -> Any,
    behind: (T) -> Boolean = { true },
    chosen: (Int) -> T? = { null },
): List<List<T>> {
    val holder = HashMap<Any, Int>()
    val fronts = arrayOfNulls<Any>(lists.size)
    val kept = BooleanArray(lists.size)
    for (list in lists.indices) {
        val wanted = chosen(list)?.let(key) ?: continue
        fronts[list] = lists[list].firstOrNull { key(it) == wanted } ?: continue
        kept[list] = true
        holder.putIfAbsent(wanted, list)
    }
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
            val owner = holder.getValue(id)
            if (!kept[owner] && claim(owner, asked)) {
                holder[id] = list
                fronts[list] = entry
                return true
            }
        }
        return false
    }
    for (list in lists.indices) if (!kept[list]) claim(list, HashSet())
    return lists.mapIndexed { list, entries ->
        @Suppress("UNCHECKED_CAST")
        val front = fronts[list] as T? ?: entries.firstOrNull() ?: return@mapIndexed emptyList()
        if (depth <= 1 || !behind(front)) return@mapIndexed listOf(front)
        val rest = entries.asSequence().filter { behind(it) && holder.putIfAbsent(key(it), list) == null }.take(depth - 1)
        listOf(front) + rest
    }
}

/** Where [id] stands on the shelf, the cursor's place on the way back from it; the first pile when it is gone. */
internal fun pileOf(piles: List<Pile>, id: PileId): Int = piles.indexOfFirst { it.id == id }.coerceAtLeast(0)

/** The pile [step] away from [id] in the bumpers' order, round the shelf; null when there is no other. */
internal fun neighbourPile(piles: List<Pile>, id: PileId, step: Int): PileId? {
    if (piles.size < 2) return null
    val at = piles.indexOfFirst { it.id == id }
    if (at < 0) return piles.first().id
    return piles[(at + step).mod(piles.size)].id
}

internal const val PILE_DEPTH = 3

/**
 * What opens the home row, out of the games and apps [opened], the last first: up to [slots] games and the apps among
 * them. An app after the last of those games has left the row, as the next game has, unless the player [placed] it there.
 */
internal fun <T> openingRow(opened: List<T>, slots: Int, game: (T) -> Boolean, placed: (T) -> Boolean): List<T> {
    var games = 0
    val row = opened.takeWhile { !game(it) || ++games <= slots }
    return if (games == 0 || slots == 0) emptyList() else row.dropLastWhile { !game(it) && !placed(it) }
}

/** The [first] games, then the others of [games] in the order they came. */
internal fun <T> startingOn(first: List<T>, games: List<T>, key: (T) -> Any): List<T> {
    if (first.isEmpty()) return games
    val taken = first.mapTo(HashSet(), key)
    return first + games.filter { key(it) !in taken }
}

/** What stands on the home row after the games played last: every other game, those of one pile, or nothing. */
internal object RowRest {
    const val ALL = ""
    const val NOTHING = "-"
}
