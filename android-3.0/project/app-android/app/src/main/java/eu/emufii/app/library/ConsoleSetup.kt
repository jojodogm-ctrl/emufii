package eu.emufii.app.library

import android.content.Context
import androidx.core.content.edit
import eu.emufii.app.wfc.MelonDsPackage
import java.io.File
import java.util.Locale

/**
 * What a console asks the first time it is switched on, asked once in Emufii before its first game: the DS
 * firmware for WatermelonDS Emufii Edition, the system language (and on Wii the country and screen) for the
 * built-in Dolphin.
 */
object ConsoleSetup {
    val consoles = setOf(Console.DS) + setOf(Console.GAMECUBE, Console.WII).filter { it.backend == Backend.EMUFII }

    data class Values(
        val name: String,
        val language: Int,
        val colour: Int = 0,
        val day: Int = 1,
        val month: Int = 1,
        val country: Int = 49,
        val widescreen: Boolean = true,
    )

    /** Index = the value the console stores. */
    fun languages(console: Console): List<String> = when (console) {
        Console.DS -> listOf("ja", "en", "fr", "de", "it", "es")
        Console.GAMECUBE -> listOf("en", "de", "fr", "es", "it", "nl")
        else -> listOf("ja", "en", "de", "fr", "es", "it", "nl", "zh-Hans", "zh-Hant", "ko")
    }

    val languageNames = mapOf(
        "ja" to "日本語", "en" to "English", "fr" to "Français", "de" to "Deutsch", "it" to "Italiano",
        "es" to "Español", "nl" to "Nederlands", "zh-Hans" to "简体中文", "zh-Hant" to "繁體中文", "ko" to "한국어",
    )

    /** ISO country to the Wii's own country code (IPL.SADR), the codes Dolphin's BootManager uses for its fallbacks. */
    val countries = linkedMapOf(
        "FR" to 77, "BE" to 67, "CH" to 108, "LU" to 88, "CA" to 18, "US" to 49, "MX" to 36, "BR" to 16,
        "GB" to 110, "IE" to 82, "DE" to 78, "AT" to 66, "ES" to 105, "PT" to 98, "IT" to 83, "NL" to 94,
        "AU" to 65, "NZ" to 95, "JP" to 1, "KR" to 136,
    )

    /** The DS firmware's 16 favourite colours, in firmware order. */
    val dsColours = longArrayOf(
        0xFF61829A, 0xFFBA4900, 0xFFFB0018, 0xFFFB8AFB, 0xFFFB9200, 0xFFF3E300, 0xFFAAFB00, 0xFF00FB00,
        0xFF00A238, 0xFF49DB8A, 0xFF30BAF3, 0xFF0059F3, 0xFF000092, 0xFF8A00D3, 0xFFD300EB, 0xFFFB0092,
    )

    const val NAME_MAX = 10

    fun done(context: Context, console: Console): Boolean = prefs(context).getBoolean("${console.name}.done", false)

    fun load(context: Context, console: Console, name: String): Values {
        val locale = context.resources.configuration.locales[0]
        val p = prefs(context)
        val k = console.name
        val fallback = defaults(console, name, locale)
        return Values(
            name = p.getString("$k.name", null) ?: fallback.name,
            language = p.getInt("$k.language", fallback.language),
            colour = p.getInt("$k.colour", fallback.colour),
            day = p.getInt("$k.day", fallback.day),
            month = p.getInt("$k.month", fallback.month),
            country = p.getInt("$k.country", fallback.country),
            widescreen = p.getBoolean("$k.widescreen", fallback.widescreen),
        )
    }

    fun save(context: Context, console: Console, v: Values) = prefs(context).edit {
        val k = console.name
        putString("$k.name", v.name.take(NAME_MAX))
        putInt("$k.language", v.language)
        putInt("$k.colour", v.colour)
        putInt("$k.day", v.day)
        putInt("$k.month", v.month)
        putInt("$k.country", v.country)
        putBoolean("$k.widescreen", v.widescreen)
        putBoolean("$k.done", true)
    }

    internal fun defaults(console: Console, name: String, locale: Locale): Values {
        val tags = languages(console)
        val language = locale.language.let { lang ->
            tags.indexOf(if (lang == "zh") (if (locale.country in setOf("TW", "HK", "MO")) "zh-Hant" else "zh-Hans") else lang)
        }.takeIf { it >= 0 } ?: tags.indexOf("en")
        return Values(name = name.trim().take(NAME_MAX), language = language, country = countries[locale.country] ?: 49)
    }

    /** Asked before a solo launch only where the emulator about to run applies it. */
    fun wanted(context: Context, rom: Rom): Boolean {
        if (rom.console !in consoles || done(context, rom.console)) return false
        EmulatorPick.forGame(rom.console, GameOverrides.keyOf(rom))
        return try {
            EmulatorPick.soloPlayer(context, rom.console) == null &&
                (rom.console != Console.DS || EmulatorPick.packageFor(context, Console.DS) == MelonDsPackage.DUALS_EMUFII)
        } finally {
            EmulatorPick.forGame(rom.console, null)
        }
    }

    /** Read by WatermelonDS Emufii Edition into its firmware settings; nothing until the setup was made. */
    fun dsExtras(context: Context): Map<String, String> {
        if (!done(context, Console.DS)) return emptyMap()
        return dsExtras(load(context, Console.DS, ""))
    }

    internal fun dsExtras(v: Values): Map<String, String> = buildMap {
        if (v.name.isNotBlank()) put("eu.emufii.nickname", v.name.take(NAME_MAX))
        put("eu.emufii.language", v.language.toString())
        put("eu.emufii.colour", v.colour.toString())
        put("eu.emufii.birthday", "%02d/%02d".format(Locale.ROOT, v.day, v.month))
    }

    /** Dolphin's local game INI: `[Core]` maps to Main.Core, `[SYSCONF.IPL]` to the Wii's SYSCONF entries. */
    internal fun dolphinIni(console: Console, v: Values): String =
        if (console == Console.WII) "[SYSCONF.IPL]\nLNG = ${v.language}\nAR = ${if (v.widescreen) "True" else "False"}\nSADR = ${v.country}\n"
        else "[Core]\nSelectedLanguage = ${v.language}\n"

    /** Before a solo boot of the built-in Dolphin, whose user folder is [userDir]. */
    fun applyDolphin(context: Context, console: Console, userDir: File, rom: File, productCode: String?) {
        if (!done(context, console)) return
        val id = productCode ?: DiscImage.gameId(rom.inputStream().use { input ->
            val head = ByteArray(DiscImage.PVD_BYTES)
            var n = 0
            while (n < head.size) { val r = input.read(head, n, head.size - n); if (r < 0) break; n += r }
            head.copyOf(n)
        }) ?: return
        File(userDir, "GameSettings").apply { mkdirs() }.resolve("$id.ini").writeText(dolphinIni(console, load(context, console, "")))
    }

    private fun prefs(context: Context) = context.getSharedPreferences("console_setup", Context.MODE_PRIVATE)
}
