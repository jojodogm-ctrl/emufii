package eu.emufii.app.retro

import android.content.Context
import androidx.core.content.edit
import eu.emufii.app.R
import org.json.JSONArray

internal val RetroSystem.hasCoreSettings: Boolean
    get() = when (this) {
        RetroSystem.NES, RetroSystem.SNES, RetroSystem.N64, RetroSystem.MASTER_SYSTEM, RetroSystem.MEGA_DRIVE -> true
        else -> false
    }

internal data class RetroCoreOption(
    val key: String,
    val label: String,
    val values: List<String>,
    val labelRes: Int? = null,
) {
    fun selection(value: String?): String? = value?.takeIf { it in values }
}

internal class RetroCoreSettings(context: Context, private val system: RetroSystem) {
    private val prefs = context.getSharedPreferences("core-options-${system.inputMap}", Context.MODE_PRIVATE)

    fun options(): List<RetroCoreOption> {
        if (system == RetroSystem.N64) return n64Options
        val stored = prefs.getString("catalog", null) ?: return emptyList()
        return runCatching {
            val entries = JSONArray(stored)
            decodeCoreOptions(List(entries.length()) { entries.getString(it) })
        }.getOrDefault(emptyList())
    }

    fun hasCatalog(): Boolean = prefs.contains("catalog")

    fun storeCatalog(entries: Array<String>) {
        val catalog = JSONArray(entries.toList()).toString()
        if (prefs.getString("catalog", null) != catalog) prefs.edit { putString("catalog", catalog) }
    }

    fun selected(option: RetroCoreOption): String? =
        option.selection(prefs.getString("value.${option.key}", null))

    fun select(option: RetroCoreOption, value: String?) {
        prefs.edit { putString("value.${option.key}", option.selection(value)) }
    }

    fun overrides(): List<String> = options().mapNotNull { option ->
        selected(option)?.let { "${option.key}=$it" }
    }

    fun restoreDefaults() {
        prefs.edit { prefs.all.keys.filter { it.startsWith("value.") }.forEach { remove(it) } }
    }
}

private val optionKey = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*")
private val managedOptions = setOf("blastem_io_1", "blastem_io_2", "blastem_megawifi", "supafaust_multitap")

internal fun decodeCoreOptions(entries: List<String>): List<RetroCoreOption> = entries.chunked(3)
    .mapNotNull { entry ->
        if (entry.size != 3) return@mapNotNull null
        val (key, label, choices) = entry
        if (!optionKey.matches(key) || key.startsWith("emufii_") || key in managedOptions) return@mapNotNull null
        val values = choices.split('|').filter { it.isNotBlank() }.distinct()
        if (values.size < 2) return@mapNotNull null
        RetroCoreOption(key, label.ifBlank { key }, values)
    }.distinctBy { it.key }

private val n64Options = listOf(
    RetroCoreOption(
        "mupen64plus-parallel-rdp-upscaling", "", listOf("1x", "2x", "4x", "8x"), R.string.console_core_resolution,
    ),
    RetroCoreOption("mupen64plus-parallel-rdp-vi-aa", "", listOf("True", "False"), R.string.console_core_antialias),
    RetroCoreOption("mupen64plus-parallel-rdp-vi-bilinear", "", listOf("True", "False"), R.string.console_core_bilinear),
    RetroCoreOption("mupen64plus-parallel-rdp-divot-filter", "", listOf("True", "False"), R.string.console_core_divot),
    RetroCoreOption("mupen64plus-parallel-rdp-gamma-dither", "", listOf("True", "False"), R.string.console_core_gamma),
    RetroCoreOption("mupen64plus-parallel-rdp-dither-filter", "", listOf("True", "False"), R.string.console_core_dither),
)
