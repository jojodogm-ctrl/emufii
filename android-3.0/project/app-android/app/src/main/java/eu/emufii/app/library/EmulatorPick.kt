package eu.emufii.app.library

import android.content.Context
import eu.emufii.app.eden.pickEden
import eu.emufii.app.players.PlayerCatalog

object EmulatorPick {

    private const val PREFS = "emufii_emulator_pick"

    /** The key of the variant set for the console: a package, or `package#core` for a RetroArch core. */
    fun chosen(context: Context, console: Console): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pkg = prefs.getString(console.name, null) ?: return null
        if (isInstalled(context, pkg)) return pkg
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
    fun packageFor(context: Context, console: Console): String? = resolve(context, console, keyFor(context, console), solo = false)

    /** What the player picked: among the driven emulators, or one that only plays alone. */
    fun keyFor(context: Context, console: Console): String? =
        gameOverride?.takeIf { it.first == console && isInstalled(context, it.second) }?.second
            ?: chosen(context, console) ?: defaultPackage(context, console)

    /** The emulator of `PlayerCatalog` picked for playing alone, when the pick is not one Emufii drives. */
    fun soloPlayer(context: Context, console: Console): eu.emufii.app.players.ExternalPlayer? {
        val key = keyFor(context, console) ?: return null
        if (console.backend == Backend.EMUFII) { if (key == context.packageName) return null }
        else if (console.backend != Backend.NONE && key in console.emulatorPackages) return null
        return eu.emufii.app.players.PlayerCatalog.player(console, key)
    }

    /**
     * The package about to come to the front for [rom], for the launch mask: its own pick when the launch is a solo
     * one ([solo] was called for it), the driven emulator otherwise. Read once per launch.
     */
    fun targetFor(context: Context, console: Console, rom: Rom): String? {
        val alone = soloFor == rom.libraryKey
        soloFor = null
        return resolve(context, console, pickFor(context, console, rom), alone)
    }

    private fun pickFor(context: Context, console: Console, rom: Rom): String? =
        GameOverrides.emulator(rom)?.takeIf { isInstalled(context, it) }
            ?: if (rom.isNup) PlayerCatalog.PEANUTS else chosen(context, console) ?: defaultPackage(context, console)

    fun forSolo(context: Context, rom: Rom): Boolean {
        val key = pickFor(context, rom.console, rom)
        gameOverride = key?.let { rom.console to it }
        return key != PlayerCatalog.PEANUTS || isInstalled(context, key)
    }

    /** False for a game Emufii plays inside itself: a session always, alone unless an emulator of the player's is picked. */
    fun leavesApp(context: Context, rom: Rom): Boolean {
        if (rom.console.backend != Backend.EMUFII) return true
        if (soloFor != rom.libraryKey) return false
        if (pickFor(context, rom.console, rom) != context.packageName) return true
        soloFor = null
        return false
    }

    /** Said by the library just before it launches [rom] alone. */
    fun solo(rom: Rom) {
        soloFor = rom.libraryKey
    }

    @Volatile
    private var soloFor: String? = null

    private fun resolve(context: Context, console: Console, key: String?, solo: Boolean): String? {
        if (console.backend == Backend.EMUFII) {
            return if (solo) key?.substringBefore(CORE) else console.emulatorPackages.firstOrNull { isInstalled(context, it) }
        }
        key ?: return null
        if (solo || console.backend == Backend.NONE || key in console.emulatorPackages) return key.substringBefore(CORE)
        // With only a fork installed there is nothing to drive: the launcher says the emulator is missing.
        return defaultPackage(context, console)?.takeIf { it in console.emulatorPackages }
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

    fun variants(context: Context, console: Console, game: Rom? = null): List<EmulatorVariant> {
        val pm = context.packageManager
        val solo = eu.emufii.app.players.PlayerCatalog.playersFor(console).mapNotNull { player ->
            // Peanuts opens a pack or a title already on its Home screen, never a console-wide default.
            if (player.pkg == PlayerCatalog.PEANUTS && game?.isNup != true && game?.titleIdHex == null) return@mapNotNull null
            val info = installed(pm, player.pkg) ?: return@mapNotNull null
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

    private fun isInstalled(context: Context, key: String): Boolean = installed(context.packageManager, key.substringBefore(CORE)) != null

    private val asked = ThreadLocal<HashMap<String, android.content.pm.PackageInfo?>>()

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

    private fun installed(pm: android.content.pm.PackageManager, pkg: String): android.content.pm.PackageInfo? {
        val held = asked.get() ?: return runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull()
        if (pkg in held) return held[pkg]
        return runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull().also { held[pkg] = it }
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
