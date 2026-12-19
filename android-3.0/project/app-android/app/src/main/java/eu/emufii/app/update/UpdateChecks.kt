package eu.emufii.app.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

internal const val UPDATE_INTERVAL = 30 * 60_000L

internal class UpdateChecks(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val lookup: () -> AndroidRelease?
) {
    private var request: Deferred<Result<AndroidRelease?>>? = null
    private var lastCheck: Long? = null

    suspend fun find(background: Boolean): Result<AndroidRelease?>? {
        request?.takeIf { it.isActive }?.let { return it.await() }
        val time = now()
        val last = lastCheck
        if (background && last != null && time - last < UPDATE_INTERVAL) return null
        lastCheck = time
        val next = scope.async(Dispatchers.IO) { runCatching(lookup) }
        request = next
        return next.await()
    }
}

internal fun shouldNotifyUpdate(version: Long, installed: Long, dismissed: Long, notified: Long): Boolean =
    version > maxOf(installed, dismissed, notified)
