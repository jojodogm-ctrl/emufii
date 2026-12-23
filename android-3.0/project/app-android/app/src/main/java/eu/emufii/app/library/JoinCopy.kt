package eu.emufii.app.library

import com.mpds.online.DsLinkEditions
import android.content.Context
import android.net.Uri
import eu.emufii.app.psp.PpssppIni
import java.util.concurrent.ConcurrentHashMap

/**
 * What a room asks of a guest's file: the host's game and, when the room runs on the host's exact file, its hash. An
 * HLE or SILVER cartridge room gives the SHA-256, a DS netplay room the CRC32; a Download Play room needs neither.
 */
data class HostCopy(
    val titleId: String?,
    val title: String?,
    val sha256: String? = null,
    val crc32: String? = null,
    val console: Console? = null,
    val partner: DsLinkEditions.Edition? = null,
) {
    val exact: Boolean get() = sha256 != null || crc32 != null
}

/** A file against the host's: the same bytes, other bytes, or not read yet. */
enum class CopyFit { SAME, COMPATIBLE, DIFFERS, UNKNOWN }

/** The local file and any known version or hash mismatch. */
data class JoinChoice(val rom: Rom?, val fit: CopyFit?)

/**
 * The library file a join takes, the same choice wherever the join starts (a code, the rooms, an invitation, a
 * friend, Discord, a party): the host's game first, the version Play launches before another, and for a room that
 * runs on the host's file, whichever copy has its bytes.
 */
object JoinCopy {
    private class Whole(val sha256: String?, val crc32: String?)

    // The whole file read here, by uri, size and date: the library's own read covers a ROM inside a zip, not the zip.
    private val read = ConcurrentHashMap<String, Whole>()

    private fun keyOf(rom: Rom) = "${rom.uri}|${rom.size}|${rom.addedAt}"

    fun candidates(library: List<Rom>, asked: Uri?, host: HostCopy): List<Rom> = candidates(
        library, host,
        isAsked = { asked != null && it.uri == asked },
        console = Rom::console,
        matchesId = { rom, id -> matchesId(rom.console, rom.titleIdHex, rom.productCode, rom.filename, id) },
        family = { it.compatKeys().firstOrNull() },
        group = { DumpGroups.key(it) },
        matchesTitle = { rom, key -> key in rom.sessionTitles },
        chosen = { rom -> DumpGroups.key(rom)?.let { GameOverrides.version(it) } == rom.uri.toString() },
    )

    internal fun matchesId(console: Console, titleId: String?, productCode: String?, filename: String?, id: String): Boolean {
        if (id.equals(titleId, ignoreCase = true)) return true
        if (console == Console.PSP && productCode?.startsWith(PSP_HOMEBREW_PREFIX) == true) return false
        if (id.equals(productCode, ignoreCase = true)) return true
        if (console != Console.PSP) return false
        val disc = PpssppIni.resolveDiscId(id, null, null) ?: return false
        return disc == PpssppIni.resolveDiscId(productCode, filename, null)
    }

    internal fun differentNetplayCopy(console: Console, localId: String?, hostId: String?): Boolean =
        (console.backend == Backend.EMUFII || console.backend == Backend.DOLPHIN) && !localId.isNullOrBlank() && !hostId.isNullOrBlank() &&
            !localId.equals(hostId, ignoreCase = true)

    /**
     * The files that can stand for the host's game, best first. A room on the host's bytes takes any copy of the
     * cartridge (another region, a revision, a trim, a hack): only the bytes decide. Otherwise the host's game id,
     * within the asked file's game when one was asked, so a code typed from another game's card still says so.
     */
    internal fun <T> candidates(
        items: List<T>,
        host: HostCopy,
        isAsked: (T) -> Boolean,
        console: (T) -> Console,
        matchesId: (T, String) -> Boolean,
        family: (T) -> String?,
        group: (T) -> String?,
        matchesTitle: (T, String) -> Boolean,
        chosen: (T) -> Boolean,
    ): List<T> {
        val platform = host.console ?: Console.DS.takeIf { host.exact }
        val id = host.titleId?.trim()?.takeIf(String::isNotEmpty)
        val sameId = { item: T -> id != null && matchesId(item, id) }
        val eligible = items.filter {
            val system = console(it)
            system.backend != Backend.NONE && (platform == null || system == platform) &&
                (!system.usesGameLink || sameId(it))
        }
        val asked = eligible.firstOrNull(isAsked)
        val ranked = compareByDescending<T> { isAsked(it) }.thenByDescending { sameId(it) }.thenByDescending { chosen(it) }
        if (host.exact) {
            val wanted = id?.takeIf { it.startsWith("NDS-", ignoreCase = true) }?.let { compatKeys(Console.DS, it, null).firstOrNull() }
                ?: (asked ?: eligible.firstOrNull(sameId))?.let(family)
            val partnerId = host.partner?.let { "NDS-${it.product}-01" }
            if (wanted != null || partnerId != null) return eligible.filter {
                isAsked(it) || (wanted != null && family(it) == wanted) || (partnerId != null && matchesId(it, partnerId))
            }.sortedWith(ranked)
        }
        if (asked != null) {
            val askedGroup = group(asked)
            val siblings = eligible.filter { sameId(it) && (isAsked(it) || (askedGroup != null && group(it) == askedGroup)) }
            return siblings.sortedWith(ranked).ifEmpty { listOf(asked) }
        }
        val matches = eligible.filter(sameId).ifEmpty {
            val key = host.title?.let(::dumpTitleKey)
            if (key.isNullOrEmpty()) emptyList() else eligible.filter { matchesTitle(it, key) }
        }.ifEmpty {
            if (id?.length != 6) return emptyList()
            val families = compatKeys(Console.WII, id, null).take(1) + compatKeys(Console.GAMECUBE, id, null).take(1)
            eligible.filter { family(it) in families }
        }
        if (matches.isEmpty() || matches.any { console(it) != console(matches.first()) }) return emptyList()
        return matches.sortedWith(ranked)
    }

    /** The host's copy when one is there; else the best candidate, with why it cannot be trusted. */
    internal fun <T> pick(candidates: List<T>, exact: Boolean, fit: (T) -> CopyFit): Pair<T?, CopyFit?> {
        val first = candidates.firstOrNull() ?: return null to null
        if (!exact) return first to null
        candidates.firstOrNull { fit(it) == CopyFit.SAME }?.let { return it to CopyFit.SAME }
        candidates.firstOrNull { fit(it) == CopyFit.COMPATIBLE }?.let { return it to CopyFit.COMPATIBLE }
        return first to if (candidates.any { fit(it) == CopyFit.UNKNOWN }) CopyFit.UNKNOWN else CopyFit.DIFFERS
    }

    /** From what was already read, the library's pass or a join's: nothing is read here. */
    fun fit(rom: Rom, host: HostCopy): CopyFit {
        val whole = read[keyOf(rom)]
        val facts = DumpCheck.of(rom)?.takeUnless { NdsArchive.isArchive(rom.filename) }
        host.sha256?.let { sha ->
            val mine = whole?.sha256 ?: facts?.sha256 ?: return CopyFit.UNKNOWN
            return when (mine) {
                sha -> CopyFit.SAME
                host.partner?.sha256 -> CopyFit.COMPATIBLE
                else -> CopyFit.DIFFERS
            }
        }
        host.crc32?.let { crc ->
            val mine = whole?.crc32 ?: facts?.crc32 ?: return CopyFit.UNKNOWN
            return if (mine.equals(crc, ignoreCase = true)) CopyFit.SAME else CopyFit.DIFFERS
        }
        return CopyFit.SAME
    }

    /** The choice from what was already read: for a page that lists rooms. */
    fun known(library: List<Rom>, asked: Uri?, host: HostCopy): JoinChoice {
        val (rom, fit) = pick(candidates(library, asked, host), host.exact) { fit(it, host) }
        return JoinChoice(rom, if (rom != null && fit != CopyFit.COMPATIBLE && differentNetplayCopy(rom.console, rom.sessionId, host.titleId)) CopyFit.DIFFERS else fit)
    }

    /**
     * Reads the candidates not read yet, one by one, until the host's copy turns up; never another game's files, and
     * a file that cannot be read is not tried again. True when something was read.
     */
    suspend fun readMissing(context: Context, candidates: List<Rom>, host: HostCopy): Boolean {
        if (!host.exact) return false
        var any = false
        for (rom in candidates) {
            if (fit(rom, host) == CopyFit.SAME) break
            if (rom.console != Console.DS || fit(rom, host) != CopyFit.UNKNOWN || read.containsKey(keyOf(rom))) continue
            val sha = if (host.sha256 == null) null else tryRead { eu.emufii.app.ds.DsCatalog.assess(context, rom.uri).sha256 }
            val crc = if (host.crc32 == null) null else tryRead { RomFileHash.of(context, rom.uri) }
            read[keyOf(rom)] = Whole(sha, crc)
            any = true
        }
        return any
    }

    private suspend fun tryRead(block: suspend () -> String?): String? = try {
        block()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    /** The file to join with, reading on demand what the library has not read yet. Call off the main thread. */
    suspend fun resolve(context: Context, library: List<Rom>, asked: Uri?, host: HostCopy): JoinChoice {
        readMissing(context, candidates(library, asked, host), host)
        return known(library, asked, host)
    }
}
