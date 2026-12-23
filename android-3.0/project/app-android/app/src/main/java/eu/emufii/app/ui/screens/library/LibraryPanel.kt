package eu.emufii.app.ui.screens.library

import androidx.compose.runtime.Composable
import eu.emufii.app.compat.CompatDb
import eu.emufii.app.compat.CompatEntry
import eu.emufii.app.compat.CompatRating
import eu.emufii.app.compat.LocalCompatDb
import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import eu.emufii.app.library.compatKeys
import eu.emufii.app.ps2.Ps2Revival

@Composable
internal fun emufiiOnlineRating(
    rom: Rom,
    entry: CompatEntry?,
    enabled: Boolean,
    dsCards: DsCards? = null,
): CompatRating? {
    val hasProfile = when {
        !DsCartridgeProfiles.eligible(rom) -> false
        dsCards != null -> dsCards.identities.values.any { it?.profile?.availableForLaunch == true }
        else -> {
            val dumps = rom.dumps
            for (dump in dumps) DsProfileCheck(dump)
            dumps.any { DsCartridgeProfiles.of(it) != null }
        }
    }
    return emufiiOnlineRating(rom.console, entry, hasProfile, enabled, LocalCompatDb.current, rom.productCode)
}

internal fun CompatDb.coverRating(rom: Rom, entry: CompatEntry? = ratingFor(rom.compatKeys())): CompatRating? {
    if (rom.console.backend != Backend.EMUFII) return entry?.rating
    return emufiiOnlineRating(rom.console, entry, hasDsProfile = false, db = this, productCode = rom.productCode)
}

/**
 * Whether the catalogue has the game played with others: a cartridge it lists on the built-in consoles, a verdict
 * better than untested on the others. A game nobody tried stays out, where its cover gives it the benefit of the doubt.
 */
internal fun CompatDb.playsOnline(rom: Rom): Boolean {
    val console = rom.console
    if (console.backend == Backend.NONE) return false
    if (console.backend == Backend.EMUFII) return isMultiplayerCartridge(console, rom.productCode)
    if (rom.dsGoldMedal) return true
    val entry = ratingFor(rom.compatKeys()) ?: return false
    return listedOnline(entry, served = console != Console.PS2 || Ps2Revival.picks(entry.servers).isNotEmpty())
}

/**
 * Whether one of the entry's verdicts has the game played with others. A broken game is not, whatever its servers do;
 * a game listed for servers this build does not reach, [served] false, counts for its wireless play alone.
 */
internal fun listedOnline(entry: CompatEntry, served: Boolean): Boolean {
    fun played(rating: CompatRating?) = rating == CompatRating.PERFECT || rating == CompatRating.PARTIAL
    if (entry.online != null && !served) return played(entry.wireless)
    return entry.rating != CompatRating.BROKEN && (played(entry.rating) || played(entry.wireless) || played(entry.online))
}

internal fun emufiiOnlineRating(
    console: Console,
    entry: CompatEntry?,
    hasDsProfile: Boolean,
    enabled: Boolean = true,
    db: CompatDb = CompatDb.EMPTY,
    productCode: String? = null,
): CompatRating? {
    if (!enabled) return null
    if (console.backend == Backend.EMUFII && !db.isMultiplayerCartridge(console, productCode)) return null
    if (console.backend == Backend.NONE) return CompatRating.BROKEN
    if (hasDsProfile) return CompatRating.PERFECT

    val rating = if (console == Console.PS2 && entry?.online != null && Ps2Revival.picks(entry.servers).isEmpty()) {
        entry.wireless
    } else {
        entry?.rating
    }
    return when (rating) {
        null, CompatRating.UNTESTED -> CompatRating.PERFECT
        else -> rating
    }
}
