package eu.emufii.app.ui.screens.library

import java.text.Normalizer

internal const val RECENT_SECTION = '★'
internal const val OTHER_SECTION = '#'
internal const val RECENTS_MAX = 6

/** One place on the apps' row. A recent app stands twice, under the star and at its letter, so [key] tells them apart. */
internal data class ShelfSlot<T>(val app: T, val key: String, val section: Char)

/** The letter an app is filed under: its first letter without its accent, [OTHER_SECTION] for a digit or a sign. */
internal fun sectionOf(label: String): Char {
    val first = label.trim().firstOrNull() ?: return OTHER_SECTION
    val bare = Normalizer.normalize(first.toString(), Normalizer.Form.NFD).firstOrNull { it.isLetter() } ?: return OTHER_SECTION
    return bare.uppercaseChar()
}

private fun bare(label: String): String =
    Normalizer.normalize(label.trim(), Normalizer.Form.NFD).filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }.lowercase()

/** The row's order: the [recents] still installed, most recent first, then every app by letter, signs and digits last. */
internal fun <T : Any> appShelf(apps: List<T>, recents: List<String>, key: (T) -> String, label: (T) -> String): List<ShelfSlot<T>> {
    val byKey = apps.associateBy(key)
    val starred = recents.distinct().mapNotNull { byKey[it] }.take(RECENTS_MAX).map { ShelfSlot(it, "$RECENT_SECTION${key(it)}", RECENT_SECTION) }
    val filed = apps
        .map { ShelfSlot(it, key(it), sectionOf(label(it))) }
        .sortedWith(compareBy({ it.section == OTHER_SECTION }, { it.section }, { bare(label(it.app)) }))
    return starred + filed
}

internal fun <T> sectionsOf(slots: List<ShelfSlot<T>>): List<Char> = slots.map { it.section }.distinct()

/** The first app of the section [step] before or after the one [at] stands in, [at] itself at either end. */
internal fun <T> sectionStep(slots: List<ShelfSlot<T>>, at: Int, step: Int): Int {
    if (slots.isEmpty()) return 0
    val here = at.coerceIn(0, slots.lastIndex)
    val sections = sectionsOf(slots)
    val to = sections.indexOf(slots[here].section) + step
    if (to !in sections.indices) return here
    return slots.indexOfFirst { it.section == sections[to] }
}

internal fun <T> sectionStart(slots: List<ShelfSlot<T>>, section: Char): Int? = slots.indexOfFirst { it.section == section }.takeIf { it >= 0 }

/** The selection after the list changed: the slot it was on if it is still there, else the same place, inside the row. */
internal fun <T> clampSlot(slots: List<ShelfSlot<T>>, wanted: String?, fallback: Int): Int {
    if (slots.isEmpty()) return 0
    val kept = wanted?.let { w ->
        slots.indexOfFirst { it.key == w }.takeIf { it >= 0 }
            ?: slots.indexOfFirst { it.key == w.removePrefix(RECENT_SECTION.toString()) }.takeIf { it >= 0 }
    }
    return kept ?: fallback.coerceIn(0, slots.lastIndex)
}

/** The favourites' row: the starred apps still installed, by letter, with no recents ahead of them. */
internal fun <T : Any> favoriteShelf(apps: List<T>, favorites: Set<String>, key: (T) -> String, label: (T) -> String): List<ShelfSlot<T>> =
    appShelf(apps.filter { key(it) in favorites }, emptyList(), key, label)

internal fun <T> favoriteCount(apps: List<T>, favorites: Set<String>, key: (T) -> String): Int = apps.count { key(it) in favorites }

internal fun toggled(favorites: Set<String>, key: String): Set<String> = if (key in favorites) favorites - key else favorites + key

/** [recents] once [opened] has been opened: it comes first, once, and the list keeps [max] of them. */
internal fun recorded(recents: List<String>, opened: String, max: Int = RECENTS_MAX): List<String> =
    (listOf(opened) + recents.filter { it != opened }).take(max)
