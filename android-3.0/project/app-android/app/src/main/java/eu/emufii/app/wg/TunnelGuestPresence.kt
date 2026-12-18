package eu.emufii.app.wg

import eu.emufii.app.network.AzaharGuestMembership
import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.Heartbeat
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom

internal class GuestReceipt {
    val bearer = ByteArray(32).also { SecureRandom().nextBytes(it) }.toHexString()
    val commitment = MessageDigest.getInstance("SHA-256").digest(bearer.toByteArray()).toHexString()
}

internal class TunnelGuestPresence(
    private val current: () -> Long?,
    private val heartbeat: suspend (String, String, String, Int?, Boolean?, GuestReceipt?) -> Result<Heartbeat>,
    private val remove: suspend (String, String, String) -> Result<Unit>,
    private val device: () -> String?,
    private val retryDelay: suspend () -> Unit = { delay(1000) },
) {
    private val lock = Mutex()
    private val guest = AzaharGuestMembership()
    private var owner: Long? = null
    private var enrolled: String? = null
    private var pending: GuestReceipt? = null

    private fun inactive() = Result.failure<Heartbeat>(IllegalStateException("Guest tunnel is inactive"))

    suspend fun join(attempt: Long, code: String, id: String, name: String): Result<Heartbeat> = lock.withLock {
        currentCoroutineContext().ensureActive()
        if (attempt != current()) return@withLock inactive()
        val selected = device()
        if (enrolled != selected) guest.clear(code, id)
        enrolled = selected
        pending = selected?.let { GuestReceipt() }
        owner = attempt
        guest.join(code, id)
        announce(code, id, name, null, null)
    }

    suspend fun pulse(
        attempt: Long, code: String, id: String, name: String, rttMs: Int? = null, setup: Boolean? = null,
    ): Result<Heartbeat> = lock.withLock {
        currentCoroutineContext().ensureActive()
        if (attempt != owner || attempt != current() || enrolled != device() || !guest.active(code, id)) return@withLock inactive()
        announce(code, id, name, rttMs, setup)
    }

    // Legacy coordinators only return the receipt once, even if the caller leaves during the POST.
    private suspend fun announce(
        code: String, id: String, name: String, rttMs: Int?, setup: Boolean?,
    ) = withContext(NonCancellable) {
        heartbeat(code, id, name, rttMs, setup, pending).onSuccess {
            guest.heartbeat(it)
            pending = null
        }
    }

    suspend fun leave(attempt: Long, code: String, id: String) {
        val token = lock.withLock {
            if (owner != attempt || enrolled != device() || !guest.active(code, id)) return
            val saved = guest.leave(code, id)
            val receipt = pending?.bearer ?: saved ?: return
            if (depart(code, id, receipt) !is CoordinatorError.Unreachable) return
            receipt
        }
        // A rejoin during the retry delay can reuse the same receipt.
        retryDelay()
        lock.withLock {
            if (owner == attempt && enrolled == device() && !guest.active(code, id)) depart(code, id, token)
        }
    }

    private suspend fun depart(code: String, id: String, token: String): Throwable? {
        val error = remove(code, id, token).exceptionOrNull()
        if (error == null || error is CoordinatorError.NotFound) {
            guest.clear(code, id)
            owner = null
            pending = null
            enrolled = null
        }
        return error
    }

    suspend fun forget(attempt: Long, code: String, id: String) = lock.withLock {
        if (owner == attempt && guest.active(code, id)) {
            guest.clear(code, id)
            owner = null
            pending = null
            enrolled = null
        }
    }
}
