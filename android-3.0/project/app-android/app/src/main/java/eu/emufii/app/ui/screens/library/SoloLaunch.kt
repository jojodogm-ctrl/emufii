package eu.emufii.app.ui.screens.library

import android.content.Context
import eu.emufii.app.azahar.AzaharLauncher
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.eden.EdenLauncher
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorPick
import eu.emufii.app.library.GameOverrides
import eu.emufii.app.library.Rom
import eu.emufii.app.ps2.Ps2Launcher
import eu.emufii.app.psp.PpssppLauncher
import eu.emufii.app.session.RomRef
import eu.emufii.app.wfc.MelonDs

/**
 * The game alone, no session. ARMSX2 first has the last session's link switched off in the game's layer, or it
 * would rejoin it; null for a console no emulator here can boot a game for.
 */
internal suspend fun launchSolo(context: Context, rom: Rom): LaunchResult? {
    EmulatorPick.forGame(rom.console, GameOverrides.keyOf(rom))
    return try {
        if (EmulatorPick.soloPlayer(context, rom.console) != null) return eu.emufii.app.players.PlayerLauncher(context).launchGame(rom)
        when (rom.console) {
            Console.THREE_DS -> AzaharLauncher(context).launchGame(rom.uri)
            Console.SWITCH -> EdenLauncher(context).launchGame(rom.uri)
            Console.PSP -> PpssppLauncher(context).launchPublicGame(rom)
            Console.DS -> MelonDs(context).launchGame(rom.uri)
            Console.PS2 -> Ps2Launcher(context).launchSoloGame(
                RomRef(uri = rom.uri, displayName = rom.displayName, console = rom.console, filename = rom.filename,
                    productCode = rom.productCode, ps2ElfCrc = rom.ps2ElfCrc)
            )
            Console.GAMECUBE, Console.WII -> eu.emufii.app.dolphin.DolphinLauncher(context).launchGame(rom.uri)
            Console.NES, Console.SNES, Console.N64 -> eu.emufii.app.retro.RetroLaunch.start(
                context,
                eu.emufii.app.retro.RetroActivity.launchIntent(context, rom.uri, rom.console,
                    eu.emufii.app.retro.RetroActivity.MODE_SOLO, productCode = rom.productCode)
            )
            else -> eu.emufii.app.players.PlayerLauncher(context).launchGame(rom)
        }
    } finally {
        EmulatorPick.forGame(rom.console, null)
    }
}
