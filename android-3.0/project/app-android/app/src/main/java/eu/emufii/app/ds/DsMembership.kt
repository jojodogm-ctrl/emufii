package eu.emufii.app.ds

import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class Renewal { NORMAL, RETRY, STOP }

internal suspend fun maintainMembership(
    tier: DsTier,
    renew: suspend () -> Renewal,
    refresh: suspend () -> Boolean,
    wait: suspend (Long) -> Unit = { delay(it) },
) = coroutineScope {
    // A slow presence update and lobby read must not consume the 25-second relay lease.
    val updates = if (tier == DsTier.SILVER) launch {
        while (refresh()) wait(10_000)
        this@coroutineScope.cancel()
    } else null
    try {
        while (true) {
            val result = renew()
            if (result == Renewal.STOP) break
            if (updates == null && !refresh()) break
            wait(when {
                updates == null -> 10_000
                result == Renewal.RETRY -> 1_000
                else -> 5_000
            })
        }
    } finally {
        updates?.cancel()
    }
}
