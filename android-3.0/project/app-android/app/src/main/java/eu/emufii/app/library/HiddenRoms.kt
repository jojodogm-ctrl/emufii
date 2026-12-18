package eu.emufii.app.library

import android.content.Context
import androidx.core.content.edit

/** Nothing is deleted: the file stays with its saves, so another emulator that knows it by path sees no change. */
class HiddenRoms(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences("rom_hidden", Context.MODE_PRIVATE)

    /** Keyed like a rename, and must stay so. Never the displayed name. */
    private fun key(rom: Rom): String = rom.preferenceKey

    fun isHidden(rom: Rom): Boolean = prefs.contains(key(rom))

    fun restore(rom: Rom) = prefs.edit { remove(key(rom)) }

    /** Every version too: one left out would stand for the game in its place. */
    fun hide(rom: Rom) {
        prefs.edit { (rom.versions.map(::key) + key(rom)).forEach { putBoolean(it, true) } }
    }

    fun adopt(from: String, to: String) {
        if (prefs.contains(from) && !prefs.contains(to)) prefs.edit { putBoolean(to, true) }
    }

    fun count(): Int = prefs.all.size

    fun clear() {
        prefs.edit { clear() }
    }
}
