package eu.emufii.app.library

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import eu.emufii.app.azahar.AzaharPackage
import eu.emufii.app.eden.pickEden
import eu.emufii.app.players.PlayerCatalog
import eu.emufii.app.netplay.NetplayUiSupport
import eu.emufii.app.wfc.MelonDsPackage

object EmulatorPick {

    private const val PREFS = "emufii_emulator_pick"

    fun choices(context: Context, console: Console, filename: String? = null): EmulatorChoices {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val variants = variants(context, console, filename)
        return EmulatorChoices(
            console, variants,
            prefs.getString(console.name, null),
            prefs.getString("multi.${console.name}", null),
        )
    }

    fun choose(context: Context, console: Console, multiplayer: Boolean, key: String?) {
        val name = if (multiplayer) "multi.${console.name}" else console.name
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(name, key).apply()
    }

    fun packageFor(context: Context, console: Console): String? =
        if (console.backend == Backend.EMUFII || console.backend == Backend.NONE) null
        else choices(context, console).multiplayer?.packageName

    fun wfcPackage(context: Context): String? {
        return choices(context, Console.DS).wfc?.packageName
    }

    internal fun pickFor(context: Context, rom: Rom): String? =
        choices(context, rom.console, rom.filename).soloFor(GameOverrides.emulator(rom))?.key

    fun targetFor(context: Context, rom: Rom, mode: LaunchMode): String? = when (mode) {
        LaunchMode.SOLO -> pickFor(context, rom)?.substringBefore(CORE)
        LaunchMode.MULTIPLAYER -> packageFor(context, rom.console)
        LaunchMode.WFC -> wfcPackage(context)
    }

    internal fun soloKey(choices: List<EmulatorVariant>, override: String?, preferred: String?): String? =
        choices.firstOrNull { it.key == override }?.key ?: choices.firstOrNull { it.key == preferred }?.key ?: choices.firstOrNull()?.key

    internal fun resolve(console: Console, key: String?, solo: Boolean, fallback: () -> String?): String? {
        key ?: return null
        if (solo || console.backend == Backend.NONE) return key.substringBefore(CORE)
        if (console.backend == Backend.EMUFII) return null
        if (key in console.emulatorPackages) return key
        return fallback()?.takeIf { it in console.emulatorPackages }
    }

    fun variants(context: Context, console: Console, filename: String? = null): List<EmulatorVariant> =
        once { installedVariants(context, console, filename) }

    private fun installedVariants(context: Context, console: Console, filename: String?): List<EmulatorVariant> {
        val pm = context.packageManager
        val solo = PlayerCatalog.playersFor(console).mapNotNull { player ->
            if (filename != null && !player.accepts(filename)) return@mapNotNull null
            val info = installed(pm, player.pkg, player.activityClass)?.takeIf { it.applicationInfo?.enabled == true } ?: return@mapNotNull null
            EmulatorVariant(packageName = player.pkg, label = player.name, version = info.versionName, lastUpdate = info.lastUpdateTime, key = player.id)
        }
        if (console.backend == Backend.NONE) return solo
        if (console.backend == Backend.EMUFII) {
            val own = installed(pm, context.packageName)
            return listOf(
                EmulatorVariant(context.packageName, Backend.EMUFII.emulatorName, own?.versionName, own?.lastUpdateTime ?: 0L, online = true)
            ) + solo
        }
        return console.emulatorPackages.mapNotNull { pkg ->
            val info = installed(pm, pkg)?.takeIf { it.applicationInfo?.enabled == true } ?: return@mapNotNull null
            EmulatorVariant(
                packageName = pkg,
                label = runCatching { pm.getApplicationLabel(info.applicationInfo!!).toString() }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: pkg.substringAfterLast('.'),
                version = info.versionName,
                lastUpdate = info.lastUpdateTime,
                online = when (console.backend) {
                    Backend.MELONDS -> MelonDsPackage.supportsNetplay(pkg)
                    Backend.AZAHAR, Backend.EDEN -> NetplayUiSupport.isPresent(context, pkg)
                    else -> true
                },
            )
        }.plus(solo).distinctBy { it.key }
    }

    private val asked = ThreadLocal<HashMap<String, PackageInfo?>>()

    /**
     * One answer per package for the length of [block]: every console's line asks about each of its emulators three
     * times over, some 750 calls to the package manager for the Consoles page, a tenth of a second on the main thread.
     */
    fun <T> once(block: () -> T): T {
        if (asked.get() != null) return block()
        asked.set(HashMap())
        try {
            return block()
        } finally {
            asked.remove()
        }
    }

    private fun installed(pm: PackageManager, pkg: String, activity: String? = null): PackageInfo? {
        val held = asked.get()
        val info = if (held != null && pkg in held) held[pkg] else {
            runCatching { pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES) }.getOrNull().also { held?.put(pkg, it) }
        }
        // Lime 3DS and older Azahar releases share a package but export different activities.
        val target = activity ?: if (pkg == AzaharPackage.LEGACY) "org.citra.citra_emu.activities.EmulationActivity" else return info
        return info?.takeIf { it.activities?.any { a -> a.name == target && a.exported && a.enabled } == true }
    }

    const val CORE = '#'
}

data class EmulatorVariant(
    val packageName: String,
    val label: String,
    val version: String?,
    val lastUpdate: Long,
    /** What the pick stores: the package, or `package#core` where one app plays through several cores. */
    val key: String = packageName,
    /** Emufii drives it for Emufii Online; false for one that only opens a game alone. */
    val online: Boolean = false,
)

enum class LaunchMode { SOLO, MULTIPLAYER, WFC }

data class EmulatorChoices(
    val console: Console,
    val variants: List<EmulatorVariant>,
    val soloKey: String?,
    val multiplayerKey: String?,
) {
    val online = variants.filter { it.online }
    val soloVariants = if (console.usesGameLink) variants.filterNot { it.online } else variants
    val solo = soloVariants.firstOrNull { it.key == soloKey } ?: automatic(soloVariants)
    val multiplayer = online.firstOrNull { it.key == multiplayerKey } ?: automatic(online)
    val wfc: EmulatorVariant? get() = if (console != Console.DS) null else
        multiplayer ?: variants.firstOrNull { it.key in MelonDsPackage.candidates }

    fun soloFor(override: String?): EmulatorVariant? = soloVariants.firstOrNull { it.key == override } ?: solo

    fun automatic(options: List<EmulatorVariant>): EmulatorVariant? {
        if (console == Console.SWITCH) {
            val eden = pickEden(options.filter { it.key in console.emulatorPackages }.map { it.key to it.lastUpdate })
            options.firstOrNull { it.key == eden }?.let { return it }
        }
        return options.firstOrNull()
    }
}
