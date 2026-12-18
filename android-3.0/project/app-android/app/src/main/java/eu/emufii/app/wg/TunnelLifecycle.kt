package eu.emufii.app.wg

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

internal class TunnelLifecycle(private var sequence: Long = 0L) {
    private data class Event(val attempt: Long, val state: WgState)

    private val current = MutableStateFlow(Event(0, WgState.Idle))
    private val publicState = MutableStateFlow<WgState>(WgState.Idle)
    val state = publicState.asStateFlow()
    val onlineAttempt: Long? get() = current.value.takeIf { it.state is WgState.Online }?.attempt

    @Synchronized fun reserve(): Long {
        do {
            sequence = if (sequence == Long.MAX_VALUE) 1 else sequence + 1
        } while (sequence == current.value.attempt)
        return sequence
    }

    @Synchronized fun starting(attempt: Long, code: String) {
        require(attempt > 0)
        emit(attempt, WgState.Starting(code))
    }

    fun active(attempt: Long): Boolean {
        val event = current.value
        return event.attempt == attempt && when (event.state) {
            is WgState.Starting, is WgState.Online, is WgState.Offline -> true
            else -> false
        }
    }

    @Synchronized fun report(attempt: Long, next: WgState): Boolean {
        if (!active(attempt)) return false
        emit(attempt, next)
        return true
    }

    @Synchronized fun stop(attempt: Long): Boolean {
        val event = current.value
        if (event.attempt != attempt || event.state == WgState.Idle || event.state == WgState.Stopping) return false
        emit(attempt, WgState.Stopping)
        return true
    }

    fun stopping(attempt: Long) = current.value == Event(attempt, WgState.Stopping)

    @Synchronized fun destroyed(attempt: Long) {
        if (current.value.attempt == attempt) emit(attempt, WgState.Idle)
    }

    suspend fun await(attempt: Long, code: String, address: String): WgState.Online? {
        val result = current.first { event ->
            event.attempt == attempt && event.state !is WgState.Starting
        }
        return (result.state as? WgState.Online)?.takeIf { it.code == code && it.ip == address }
    }

    private fun emit(attempt: Long, state: WgState) {
        publicState.value = state
        current.value = Event(attempt, state)
    }
}
