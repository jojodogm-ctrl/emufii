package eu.emufii.app.music

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class MusicFavorites private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("music_favorites", Context.MODE_PRIVATE)
    private val stored = MutableStateFlow(prefs.getStringSet("tracks", null).orEmpty().toSet())
    val keys = stored.asStateFlow()

    @Synchronized
    fun toggle(key: String) {
        val current = stored.value
        val next = if (key in current) current - key else current + key
        prefs.edit().putStringSet("tracks", next).apply()
        stored.value = next
    }

    companion object {
        private var instance: MusicFavorites? = null

        @Synchronized
        fun get(context: Context): MusicFavorites =
            instance ?: MusicFavorites(context.applicationContext).also { instance = it }
    }
}
