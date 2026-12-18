package eu.emufii.app.ui.screens.library

import androidx.compose.runtime.mutableStateMapOf

/** A nearby feed can finish before its texture is evicted. Retry only when the case is visible again. */
internal class ShelfCoverRequests {
    private val evicted = mutableSetOf<String>()
    private val retries = mutableStateMapOf<String, Int>()

    operator fun get(key: String) = retries[key] ?: 0

    fun evicted(key: String) {
        evicted.add(key)
    }

    fun visible(key: String, needsFront: Boolean) {
        if (evicted.remove(key) && needsFront) retries[key] = get(key) + 1
    }

    fun detach(key: String) {
        evicted.remove(key)
        retries.remove(key)
    }
}
