package eu.emufii.app.ui.screens.library

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.library.Rom

internal object PageSpines {
    private val strips = object : LruCache<Key, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap) = value.allocationByteCount
    }

    data class Key(val game: String, val title: String, val model: String, val revision: Int)

    fun known(key: Key): Bitmap? = strips.get(key)

    suspend fun of(context: Context, rom: Rom, key: Key): Bitmap? {
        known(key)?.let { return it }
        return artworkResult { shelfSpineThumbnail(context, rom, 512) }.getOrNull()?.also { strips.put(key, it) }
    }
}
