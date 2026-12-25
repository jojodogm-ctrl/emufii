package eu.emufii.app.ui.screens.library

import android.content.Context
import eu.emufii.app.azahar.AzaharLauncher
import eu.emufii.app.azahar.LaunchResult
import eu.emufii.app.eden.EdenLauncher
import eu.emufii.app.library.Backend
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorPick
import eu.emufii.app.library.GameOverrides
import eu.emufii.app.library.Rom
import eu.emufii.app.library.emulatorPackages
import eu.emufii.app.players.PlayerLauncher
import eu.emufii.app.ps2.Ps2Launcher
import eu.emufii.app.psp.PpssppLauncher
import eu.emufii.app.session.RomRef
import eu.emufii.app.wfc.MelonDs

/**
 * The game alone, no session. ARMSX2 first has the last session's link switched off in the game's layer, or it
 * would rejoin it; null for a console no emulator here can boot a game for.
 */
internal suspend fun launchSolo(context: Context, rom: Rom): LaunchResult? {
    val key = EmulatorPick.pickFor(context, rom) ?: return LaunchResult.NotInstalled
    val console = rom.console
    val external = when (console.backend) {
        Backend.NONE -> true
        Backend.EMUFII -> key != context.packageName
        else -> key !in console.emulatorPackages
    }
    if (external) return PlayerLauncher(context).launchGame(rom, key)
    return when (console) {
        Console.THREE_DS -> AzaharLauncher(context).launchGame(rom.uri, pkg = key)
        Console.SWITCH -> EdenLauncher(context).launchGame(rom.uri, pkg = key)
        Console.PSP -> PpssppLauncher(context).launchPublicGame(rom, key)
        Console.DS -> MelonDs(context).launchGame(rom.uri, key)
        Console.PS2 -> Ps2Launcher(context).launchSoloGame(
            RomRef(uri = rom.uri, displayName = rom.displayName, console = console, filename = rom.filename,
                productCode = rom.productCode, ps2ElfCrc = rom.ps2ElfCrc), key
        )
        Console.GAMECUBE, Console.WII -> eu.emufii.app.dolphin.DolphinLauncher(context, console).launchGame(rom.uri, key)
        Console.NES, Console.SNES, Console.N64, Console.MASTER_SYSTEM, Console.MEGA_DRIVE -> eu.emufii.app.retro.RetroLaunch.start(
            context,
            eu.emufii.app.retro.RetroActivity.launchIntent(context, rom.uri, console,
                eu.emufii.app.retro.RetroActivity.MODE_SOLO, productCode = rom.productCode, filename = rom.filename,
                videoGame = GameOverrides.keyOf(rom))
        )
        else -> null
    }
}
