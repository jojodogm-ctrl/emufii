package eu.emufii.app.library

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import eu.emufii.app.azahar.AzaharPackage
import eu.emufii.app.eden.pickEden
import eu.emufii.app.players.ExternalPlayer
import eu.emufii.app.players.PlayerCatalog

object EmulatorPick {

    private const val PREFS = "emufii_emulator_pick"

    fun chosen(context: Context, console: Console): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pkg = prefs.getString(console.name, null) ?: return null
        if (isInstalled(context, console, pkg)) return pkg
        prefs.edit().remove(console.name).apply()
        return null
    }

    fun choose(context: Context, console: Console, pkg: String?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (pkg == null) prefs.edit().remove(console.name).apply()
        else prefs.edit().putString(console.name, pkg).apply()
    }

    /**
     * The package a launcher of Emufii's drives, sessions included. A console Emufii plays online on keeps to the
     * emulators it can drive: a fork picked for playing alone is set aside here, never driven blind.
     */
    fun packageFor(context: Context, console: Console): String? =
        resolve(console, keyFor(context, console), solo = false) { defaultPackage(context, console) }

    /** What the player picked: among the driven emulators, or one that only plays alone. */
    fun keyFor(context: Context, console: Console): String? =
        gameOverride?.takeIf { it.first == console && isInstalled(context, console, it.second) }?.second
            ?: chosen(context, console) ?: defaultPackage(context, console)

    /** The emulator of `PlayerCatalog` picked for playing alone, when the pick is not one Emufii drives. */
    fun soloPlayer(context: Context, console: Console): ExternalPlayer? {
        val key = keyFor(context, console) ?: return null
        if (console.backend == Backend.EMUFII) { if (key == context.packageName) return null }
        else if (console.backend != Backend.NONE && key in console.emulatorPackages) return null
        return PlayerCatalog.player(console, key)
    }

    /**
     * The package about to come to the front for [rom], for the launch mask: its own pick when the launch is a solo
     * one ([solo] was called for it), the driven emulator otherwise. Read once per launch.
     */
    fun targetFor(context: Context, console: Console, rom: Rom): String? {
        val alone = soloFor == rom.libraryKey
        soloFor = null
        return resolve(console, pickFor(context, rom), alone) { defaultPackage(context, console) }
    }

    internal fun pickFor(context: Context, rom: Rom): String? {
        val console = rom.console
        val override = GameOverrides.emulator(rom)
        if (console.backend == Backend.NONE) {
            val choices = variants(context, console, rom.filename)
            return soloKey(choices, override, chosen(context, console))
        }
        return override?.takeIf { isInstalled(context, console, it) } ?: chosen(context, console) ?: defaultPackage(context, console)
    }

    internal fun soloKey(choices: List<EmulatorVariant>, override: String?, preferred: String?): String? =
        choices.firstOrNull { it.key == override }?.key ?: choices.firstOrNull { it.key == preferred }?.key ?: choices.firstOrNull()?.key

    /** False for a game Emufii plays inside itself: a session always, alone unless an emulator of the player's is picked. */
    fun leavesApp(context: Context, rom: Rom): Boolean {
        if (rom.console.backend != Backend.EMUFII) return true
        if (soloFor != rom.libraryKey) return false
        if (pickFor(context, rom) != context.packageName) return true
        soloFor = null
        return false
    }

    /** Said by the library just before it launches [rom] alone. */
    fun solo(rom: Rom) {
        soloFor = rom.libraryKey
    }

    @Volatile
    private var soloFor: String? = null

    internal fun resolve(console: Console, key: String?, solo: Boolean, fallback: () -> String?): String? {
        key ?: return null
        if (solo || console.backend == Backend.NONE) return key.substringBefore(CORE)
        if (console.backend == Backend.EMUFII) return null
        if (key in console.emulatorPackages) return key
        return fallback()?.takeIf { it in console.emulatorPackages }
    }

    /** The emulator build the player set for the game about to run, over the console's own choice. */
    @Volatile
    private var gameOverride: Pair<Console, String>? = null

    fun forGame(console: Console, key: String?) {
        gameOverride = key?.let { GameOverrides.emulator(it) }?.let { console to it }
    }

    /** Switch: the most recently installed Eden package wins; ties keep list order. */
    private fun defaultPackage(context: Context, console: Console): String? {
        // A fork that only plays alone is never the default of a console Emufii drives.
        val variants = variants(context, console).let { all -> all.filter { it.online }.ifEmpty { all } }
        return if (console == Console.SWITCH && variants.any { it.online }) {
            pickEden(variants.map { it.packageName to it.lastUpdate })
        } else {
            variants.firstOrNull()?.key
        }
    }

    fun variants(context: Context, console: Console, filename: String? = null): List<EmulatorVariant> =
        once { installedVariants(context, console, filename) }

    private fun installedVariants(context: Context, console: Console, filename: String?): List<EmulatorVariant> {
        val pm = context.packageManager
        val solo = PlayerCatalog.playersFor(console).mapNotNull { player ->
            if (filename != null && !player.accepts(filename)) return@mapNotNull null
            val info = installed(pm, player.pkg, player.activityClass) ?: return@mapNotNull null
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
            val info = installed(pm, pkg) ?: return@mapNotNull null
            EmulatorVariant(
                packageName = pkg,
                label = runCatching { pm.getApplicationLabel(info.applicationInfo!!).toString() }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: pkg.substringAfterLast('.'),
                version = info.versionName,
                lastUpdate = info.lastUpdateTime,
                online = console.backend.hasNetplay || console.backend == Backend.PPSSPP || console.backend == Backend.MELONDS,
            )
        } + solo
    }

    private fun isInstalled(context: Context, console: Console, key: String): Boolean {
        val player = PlayerCatalog.player(console, key)
        if (player == null && !(console.backend == Backend.EMUFII && key == context.packageName) && key !in console.emulatorPackages) return false
        return installed(context.packageManager, key.substringBefore(CORE), player?.activityClass) != null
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
    /** The package, optionally followed by a core or launch variant. */
    val key: String = packageName,
    /** Emufii drives it for Emufii Online; false for one that only opens a game alone. */
    val online: Boolean = false,
)
