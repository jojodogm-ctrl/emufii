package eu.emufii.app.artwork

import eu.emufii.app.wg.WgState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal class ArtworkPause(
    private val shown: StateFlow<Boolean>,
    private val tunnel: StateFlow<WgState>,
    private val display: Flow<Boolean>,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ArtworkPause>

    suspend fun await() {
        if (shown.value || tunnel.value !is WgState.Online) return
        combine(shown, tunnel, display) { visible, state, needsArtwork ->
            visible || state !is WgState.Online || needsArtwork
        }.first { it }
    }
}

internal suspend fun <T> List<T>.forEachArtwork(parallelism: Int, work: suspend (T) -> Unit) = coroutineScope {
    val pause = coroutineContext[ArtworkPause]
    val next = AtomicInteger()
    repeat(minOf(size, parallelism)) {
        launch {
            while (true) {
                ensureActive()
                val index = next.getAndIncrement()
                if (index >= size) break
                pause?.await()
                work(this@forEachArtwork[index])
            }
        }
    }
}

internal inline fun <T> artworkResult(work: () -> T): Result<T> =
    runCatching(work).onFailure { if (it is CancellationException) throw it }
