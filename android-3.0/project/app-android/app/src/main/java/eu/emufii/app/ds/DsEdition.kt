package eu.emufii.app.ds

import android.content.Context
import eu.emufii.app.library.Console
import eu.emufii.app.library.HiddenRoms
import eu.emufii.app.library.Rom

/**
 * DS games that carry an Emufii Edition, the native DSi edition (our BPS over that exact cartridge,
 * then the game's own lobby). The launcher currently runs stock HLE multiplayer for both games.
 * This retains the native edition's exact base-cartridge metadata for future use.
 */
enum class DsEdition(private val gameCode: String, private val editionBase: String,
                     val native: eu.emufii.app.nativeds.edition.EditionGame,
                     private val reservesFamily: Boolean) {
    MARIO_KART_DS("AMC", "AMCP", eu.emufii.app.nativeds.edition.EditionGame.KART, reservesFamily = true),
    MARIO_BROS("A2D", "A2DP", eu.emufii.app.nativeds.edition.EditionGame.BROS, reservesFamily = false);

    companion object {
        private const val LAUNCH_NATIVE_EDITIONS = false

        fun of(rom: Rom): DsEdition? = of(rom.console, rom.productCode)

        fun hleOnly(rom: Rom): Boolean = hleOnly(rom.console, rom.productCode)

        internal fun hleOnly(console: Console, productCode: String?, testHleEnabled: Boolean = DsCatalog.enabled): Boolean =
            testHleEnabled && !LAUNCH_NATIVE_EDITIONS && of(console, productCode) != null

        /** Whether the generic multiplayer action is reserved for the native edition. */
        fun reservesHle(rom: Rom): Boolean =
            LAUNCH_NATIVE_EDITIONS && reservesHle(rom.console, rom.productCode)

        internal fun reservesHle(console: Console, productCode: String?): Boolean {
            val family = of(console, productCode) ?: return false
            return family.reservesFamily || dsGameCode(productCode) == family.editionBase
        }

        internal fun of(console: Console, productCode: String?): DsEdition? {
            if (console != Console.DS) return null
            val family = dsGameCode(productCode)?.take(3) ?: return null
            return entries.firstOrNull { it.gameCode == family }
        }

        /** The edition this entry plays in multiplayer, or null: its exact base cartridge, on a device that runs it. */
        fun playable(rom: Rom): DsEdition? {
            if (!LAUNCH_NATIVE_EDITIONS || !DsCatalog.enabled || !eu.emufii.dshle.DsHleRuntime.supported) return null
            return if (titleFor(rom.console, rom.productCode, rom.displayName) != null) of(rom) else null
        }

        suspend fun libraryEntries(context: Context, roms: List<Rom>): List<Rom> {
            val hidden = HiddenRoms(context)
            return roms.filterNot { it.emufiiEdition }.filterNot(hidden::isHidden)
        }

        /** The edition's title, only for the edition's exact base cartridge (no HLE profile involved). */
        internal fun titleFor(console: Console, productCode: String?, title: String): String? {
            val family = of(console, productCode) ?: return null
            return if (dsGameCode(productCode) == family.editionBase) "$title · Emufii Edition" else null
        }
    }
}
