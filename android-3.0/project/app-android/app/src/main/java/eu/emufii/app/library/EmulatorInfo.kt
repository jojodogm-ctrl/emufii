package eu.emufii.app.library

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import eu.emufii.app.dolphin.DolphinTarget
import eu.emufii.app.netplay.NetplayTarget
import eu.emufii.app.ps2.Ps2Target
import eu.emufii.app.psp.PpssppPackage
import eu.emufii.app.wfc.MelonDsPackage

data class EmulatorInfo(
    val console: Console,
    val name: String,
    val installedPackage: String?,
    val version: String?,
    val icon: ImageBitmap?,
) {
    val installed: Boolean get() = installedPackage != null
}

val Console.emulatorPackages: List<String>
    get() = when (this) {
        Console.THREE_DS -> NetplayTarget.AZAHAR.packages
        Console.SWITCH -> NetplayTarget.EDEN.packages
        Console.PSP -> PpssppPackage.candidates
        Console.DS -> MelonDsPackage.candidates
        Console.GAMECUBE, Console.WII -> DolphinTarget.packages
        Console.PS2 -> Ps2Target.packages
        Console.NES, Console.SNES, Console.N64 -> emptyList()
        else -> if (backend == Backend.NONE) eu.emufii.app.players.PlayerCatalog.playersFor(this).map { it.pkg }.distinct() else emptyList()
    }

/** Every package a launch of the console's may bring to the front, those that only play alone included. */
val Console.launchPackages: List<String>
    get() = (emulatorPackages + eu.emufii.app.players.PlayerCatalog.playersFor(this).map { it.pkg }).distinct()

fun emulatorInfo(context: Context, console: Console, icon: Boolean = true, multiplayer: Boolean = false): EmulatorInfo = EmulatorPick.once { readEmulatorInfo(context, console, icon, multiplayer) }

private fun readEmulatorInfo(context: Context, console: Console, withIcon: Boolean, multiplayer: Boolean): EmulatorInfo {
    val choices = EmulatorPick.choices(context, console)
    val selected = if (multiplayer) choices.multiplayer else choices.solo
    val pkg = selected?.packageName
    val icon = pkg?.takeIf { withIcon }?.let { emulatorIcon(context, it) }
    return EmulatorInfo(
        console = console,
        name = selected?.label ?: console.backend.emulatorName,
        installedPackage = pkg,
        version = selected?.version,
        icon = icon,
    )
}

internal fun emulatorIcon(context: Context, pkg: String): ImageBitmap? = runCatching {
    val pm = context.packageManager
    val app = pm.getApplicationInfo(pkg, 0)
    if (app.icon == 0) null else pm.getApplicationIcon(app).toBitmap(ICON_PX, ICON_PX).asImageBitmap()
}.getOrNull()

fun emulatorVersion(context: Context, console: Console): String? =
    EmulatorPick.packageFor(context, console)?.let { packageVersion(context, it) }

private fun packageVersion(context: Context, pkg: String): String? =
    runCatching { context.packageManager.getPackageInfo(pkg, 0).versionName }.getOrNull()

/** [icons] false for a list that draws none: an adaptive icon is a few milliseconds to paint, and there is one per console. */
fun allEmulators(context: Context, icons: Boolean = true): List<EmulatorInfo> =
    EmulatorPick.once { Console.entries.map { emulatorInfo(context, it, icons) } }

private const val ICON_PX = 144
