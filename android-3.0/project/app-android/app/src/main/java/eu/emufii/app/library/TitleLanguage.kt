package eu.emufii.app.library

import android.content.Context
import eu.emufii.app.settings.SettingsStore

object TitleLanguage {

    /** The app's language, not the device's: `Locale.getDefault()` ignores the per-app locale. */
    @Volatile
    private var current: String = "en"

    fun apply(context: Context) {
        set(SettingsStore.legacyLocaleContext(context).resources.configuration.locales[0].language)
    }

    fun set(language: String) {
        current = language
    }

    val tag: String get() = if (current == "fr") "fr" else "en"

    private val isFrench: Boolean get() = tag == "fr"

    /** SMDH slots: 0 ja, 1 en, 2 fr, 3 de, 4 it, 5 es, 6 zh-Hans, 7 ko, 8 nl, 9 pt, 10 ru, 11 zh-Hant. */
    val smdh: IntArray
        get() = if (isFrench) intArrayOf(2, 1, 0, 3, 4, 5, 8, 9, 10, 6, 11, 7)
        else intArrayOf(1, 2, 0, 3, 4, 5, 8, 9, 10, 6, 11, 7)

    /** 0 ja, 1 en, 2 fr, 3 de, 4 it, 5 es. */
    val ndsBanner: IntArray
        get() = if (isFrench) intArrayOf(2, 1, 0, 3, 4, 5) else intArrayOf(1, 2, 0, 3, 4, 5)

    val switch: List<String>
        get() = if (isFrench) {
            listOf("French", "CanadianFrench", "BritishEnglish", "AmericanEnglish", "Spanish", "German", "Italian", "Japanese")
        } else {
            listOf("AmericanEnglish", "BritishEnglish", "French", "CanadianFrench", "Spanish", "German", "Italian", "Japanese")
        }

}
