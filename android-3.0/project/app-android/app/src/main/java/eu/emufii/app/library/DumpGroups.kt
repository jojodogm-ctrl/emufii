package eu.emufii.app.library

import android.content.Context
import eu.emufii.video.VideoPreferences

/**
 * Dumps of one game as one library entry: the regions of a cartridge, a revision, a second copy of the same file.
 * The entry is the dump the player chose, carrying the others in [Rom.versions]; a file that fails its own checks
 * stays an entry of its own.
 */
object DumpGroups {
    /** What makes two dumps one game, or null for a dump that never shares its entry. */
    fun key(rom: Rom): String? =
        key(rom.console, rom.productCode, rom.titleIdHex, rom.ownName || rom.emufiiEdition)

    internal fun key(console: Console, productCode: String?, titleIdHex: String?, alone: Boolean): String? {
        if (alone) return null
        compatKeys(console, productCode, titleIdHex).firstOrNull()?.let { return it }
        // The engine's CRC: only the same file twice.
        if (console.backend == Backend.EMUFII) console.libraryProductCode(productCode)?.let { return "${console.name}:$it" }
        return null
    }

    /**
     * The entries, in the order of their first dump. [chosen] is the stored choice per group; without one, the first
     * dump the library already held, so that a copy added later never takes over what Play launches.
     */
    fun collapse(roms: List<Rom>, chosen: (String) -> String?, isNew: (Rom) -> Boolean = { false }): List<Rom> =
        collapse(roms, { key(it) }, { it.preferenceKey + "\n" + it.uri }, { it.uri.toString() }, chosen, isNew) { pick, members ->
            pick.copy(versions = members, groupPreferenceKey = members.first().preferenceKey, addedAt = members.maxOf { it.addedAt })
        }

    internal fun <T> collapse(
        items: List<T>,
        key: (T) -> String?,
        rank: (T) -> String,
        id: (T) -> String,
        chosen: (String) -> String?,
        isNew: (T) -> Boolean,
        entry: (pick: T, members: List<T>) -> T,
    ): List<T> {
        val groups = HashMap<String, MutableList<T>>()
        for (item in items) key(item)?.let { groups.getOrPut(it) { mutableListOf() } += item }
        val placed = HashSet<String>()
        return items.mapNotNull { item ->
            val key = key(item) ?: return@mapNotNull item
            val members = groups.getValue(key)
            if (members.size < 2) return@mapNotNull item
            if (!placed.add(key)) return@mapNotNull null
            val sorted = members.sortedBy(rank)
            val wanted = chosen(key)
            entry(sorted.firstOrNull { id(it) == wanted } ?: sorted.firstOrNull { !isNew(it) } ?: sorted.first(), sorted)
        }
    }

    /** The dump to run for a need: the chosen one when it fits, else the first version that does, else the chosen one. */
    fun pick(rom: Rom, fits: (Rom) -> Boolean): Rom = pick(rom, rom.dumps, fits)

    internal fun <T> pick(chosen: T, dumps: List<T>, fits: (T) -> Boolean): T =
        if (fits(chosen)) chosen else dumps.firstOrNull(fits) ?: chosen

    /** "Rev 1" or "v1.1": a DS header's revision once read, else the file's own tag. */
    fun revision(rom: Rom): String? =
        DumpCheck.of(rom)?.revision?.takeIf { it > 0 }?.let { "Rev $it" } ?: revisionTag(rom.filename)

    internal fun revisionTag(filename: String): String? = REVISION_TAG.find(filename)?.groupValues?.get(1)

    // Parentheses escaped on purpose: Android's ICU regex rejects what the JVM accepts.
    private val REVISION_TAG = Regex("""\((Rev\s*[0-9A-Z.]+|v\d+(\.\d+)*)\)""", RegexOption.IGNORE_CASE)

    /**
     * Copies once what the player set under [from] to [to] where [to] has nothing: a group's settings follow its first
     * dump, a failed file's leave the game's key it shared until it was read.
     */
    fun adopt(context: Context, console: Console, from: String, to: String, names: Boolean, hidden: Boolean) {
        if (from == to || !GameOverrides.markAdopted(from, to)) return
        GameOverrides.adopt(from, to)
        VideoPreferences(context).adoptGame(console.name, from, to)
        GameInfoStore.adopt(from, to)
        GameFolders.adopt(from, to)
        PileFronts.adopt(from, to)
        LastPlayed.adopt(from, to)
        if (names) RomNames(context).adopt(from, to)
        if (hidden) HiddenRoms(context).adopt(from, to)
    }
}
