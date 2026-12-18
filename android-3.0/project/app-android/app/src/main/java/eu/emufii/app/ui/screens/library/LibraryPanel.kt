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

internal fun emufiiOnlineRating(
    console: Console,
    entry: CompatEntry?,
    hasDsProfile: Boolean,
    enabled: Boolean = true,
    db: CompatDb = CompatDb.EMPTY,
    productCode: String? = null,
): CompatRating? {
    if (!enabled) return null
    if (console.backend == Backend.EMUFII && !db.supportsMultipleControllers(console, productCode)) return null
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
