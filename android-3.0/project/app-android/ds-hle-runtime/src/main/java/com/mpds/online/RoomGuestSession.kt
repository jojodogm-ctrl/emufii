package com.mpds.online

import java.io.Closeable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Outer room lifecycle, independent of both displays and the emulator thread.
 * Polls continue while a round downloads/boots. One serial round executor retires
 * its old owner before starting another; late completions cannot regain control.
 */
internal class RoomGuestSession(
    private val directory: RoomDirectory = RoomDirectory(),
    private val startRound: (Round) -> Closeable,
    private val onSnapshot: (RoomDirectory.Snapshot) -> Unit,
    private val onDisconnected: (RoomDirectory.Player) -> Unit,
    private val onError: (String) -> Unit
) : Closeable {
    internal class Round internal constructor(
        val snapshot: RoomDirectory.Snapshot,
        internal val launch: RoomDirectory.Launch,
        private val directory: RoomDirectory?,
        private val hostCurrent: (() -> Boolean)? = null,
        private val hostTicket: ((String, Int, String, Long) -> String)? = null,
        internal val onLostSave: (() -> Unit)? = null,
        private val onLocalFailure: ((Round) -> CompletableFuture<Unit>)? = null
    ) {
        private val cancelled = AtomicBoolean(false)
        @Volatile private var nativeOwner:RoomNativeGame?=null
        internal fun bindNativeOwner(owner:RoomNativeGame) = synchronized(this) {
            check(nativeOwner==null||nativeOwner===owner||nativeOwner!!.fullyRetired()) { "round-native-owner-held" }
            nativeOwner=owner
        }
        internal fun requestLocalStop():Boolean=nativeOwner?.requestLocalStop()==true
        internal fun retainsLocalStop():Boolean=nativeOwner?.retainsLocalStop()==true
        internal fun nativeOwnerHeld():Boolean=nativeOwner?.fullyRetired()==false
        internal fun hasLocalFailureOwner():Boolean=onLocalFailure!=null
        internal fun retireLocalFailure():CompletableFuture<Unit> =
            checkNotNull(onLocalFailure) { "round-local-failure-owner" }.invoke(this)
        val isCancelled: Boolean get() = cancelled.get()
        fun checkCurrent() { check(!isCancelled && hostCurrent?.invoke() != false) { "round-retired" } }
        internal fun cancel() { cancelled.set(true) }
        internal fun ticket(room: String, seat: Int, role: String, expiresAt: Long): RoomDirectory.GatewayTicket {
            checkCurrent()
            val result = if (hostTicket != null) RoomDirectory.GatewayTicket(hostTicket.invoke(room, seat, role, expiresAt))
                else requireNotNull(directory).gatewayTicket(snapshot.generation, room, seat, role, expiresAt)
            checkCurrent(); return result
        }
        override fun toString() = "Round(generation=${snapshot.generation}, capabilities=redacted)"
    }

    private val roomWorker = Executors.newSingleThreadScheduledExecutor { Thread(it, "emufii-room") }
    private val roundWorker = Executors.newSingleThreadExecutor { Thread(it, "emufii-round") }
    private val closed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val termination = CompletableFuture<Unit>()
    private val lostSave = CompletableFuture<Unit>()
    internal fun afterLostSave(action: () -> Unit) { lostSave.thenRun(action) }
    private val lock = Any()
    private var current: Round? = null
    // A new directory generation may arrive while its predecessor still owns
    // native routes. The serial worker must retire that owner before replacement.
    private var retainedRound:Round?=null
    private var previous: RoomDirectory.Snapshot? = null
    private var waitingPollFailures = 0
    // Only roundWorker accesses this handle.
    private var handle: Closeable? = null

    fun join(code: String, name: String) {
        check(started.compareAndSet(false, true) && !closed.get()) { "room-already-started" }
        roomWorker.execute {
            try {
                if (!closed.get()) adopt(directory.join(code, name))
                if (!closed.get()) roomWorker.scheduleWithFixedDelay({
                    if (!closed.get()) try {
                        val snapshot = directory.poll(name)
                        waitingPollFailures = 0
                        adopt(snapshot)
                    } catch (e: Exception) {
                        val code = errorCode(e)
                        // Waiting has no game owner or startup side effects. A
                        // temporary lost HTTP response must not kick the player.
                        // Never retry revoked credentials, invalid JSON, TLS
                        // failures, or a live round using stale directory state.
                        val transient = code in setOf("directory_timeout", "directory_connection")
                        if (previous?.phase != RoomDirectory.Phase.WAITING || !transient ||
                            ++waitingPollFailures >= 3) fail(code)
                    }
                }, 2, 2, TimeUnit.SECONDS)
            } catch (e: Exception) { fail(errorCode(e)) }
        }
    }

    private fun adopt(snapshot: RoomDirectory.Snapshot) {
        synchronized(lock) {
            if (closed.get()) return
            val old = previous
            if (old?.phase == RoomDirectory.Phase.RUNNING) {
                for (member in old.roster) {
                    if (member.connected && snapshot.roster.none { it.seat == member.seat && it.connected })
                        observe { onDisconnected(member) }
                    if (closed.get()) return
                }
            }
            previous = snapshot
            observe { onSnapshot(snapshot) }
            // An observer may synchronously leave the room. Its close has
            // already shut down the round queue; never enqueue another start.
            if (closed.get()) return
            val nextGeneration = snapshot.takeIf { it.phase == RoomDirectory.Phase.RUNNING }?.generation
            if (current?.snapshot?.generation == nextGeneration) return
            val retiringRound=current
            val local=retiringRound?.requestLocalStop()==true
            if(local||retiringRound?.retainsLocalStop()==true)retainedRound=retiringRound
            else retiringRound?.cancel()
            current = nextGeneration?.let {
                Round(snapshot, directory.launchForRunner(it), directory,
                    onLostSave={ lostSave.complete(Unit) }, onLocalFailure=::retireLocalFailure)
            }
            val next = current
            roundWorker.execute {
                try {
                    handle?.close(); handle = null
                    if(retiringRound?.retainsLocalStop()!=true) {
                        retiringRound?.cancel()
                        synchronized(lock) { if(retainedRound===retiringRound)retainedRound=null }
                    }
                    if (next != null && !closed.get() && !next.isCancelled) {
                        next.checkCurrent()
                        val opened = startRound(next)
                        if (closed.get() || next.isCancelled) opened.close() else handle = opened
                    }
                } catch (e: Exception) {
                    // A failed retirement is terminal; do not launch a second
                    // emulator alongside an owner whose cleanup is uncertain.
                    observe { onError("round_failed") }
                    if (!closed.get()) try {
                        roomWorker.execute {
                            try {
                                val actual = directory.snapshot
                                if (retiringRound?.retainsLocalStop()!=true&&next != null && actual?.phase == RoomDirectory.Phase.RUNNING &&
                                    actual.generation == next.snapshot.generation)
                                    directory.failed(actual.generation)
                            } catch (_: Exception) { /* leave still revokes our local capability */ }
                            closeAsync()
                        }
                    } catch (_: RejectedExecutionException) { /* closing */ }
                }
            }
        }
    }

    private fun fail(code: String) {
        if (!closed.get()) observe { onError(code) }
        closeAsync()
    }

    private fun retireLocalFailure(owner:Round):CompletableFuture<Unit> {
        var notify=false
        val result=synchronized(lock) {
            if(closed.get())termination
            else if(current!==owner&&retainedRound!==owner)CompletableFuture<Unit>().also {
                it.completeExceptionally(IllegalStateException("round-local-failure-owner"))
            }
            else { notify=true;closeAsync() }
        }
        // The close has already captured this exact Round. UI observers can only
        // join that same result; they cannot retarget another round or process.
        if(notify)observe { onError("game-local-failure") }
        return result
    }

    fun closeAsync(): CompletableFuture<Unit> {
        if (!closed.compareAndSet(false, true)) return termination
        val closing=synchronized(lock) { Pair(current,retainedRound).also { current=null } }
        val closingRound=closing.first
        val retained=closing.second
        val local=closingRound?.requestLocalStop()==true
        val retain=local||closingRound?.retainsLocalStop()==true||retained?.retainsLocalStop()==true
        var earlyFailure:Exception?=null
        if(!retain)try{synchronized(lock) {
            closingRound?.cancel()
        }}catch(e:Exception){earlyFailure=e}
        // Already queued starts observe cancellation. Retirement precedes
        // capability deletion. UI callers never wait on either network or NDS.
        roundWorker.execute {
            var failure: Exception? = earlyFailure
            try { handle?.close(); handle = null } catch(e:Exception) { if(failure==null)failure=e else if(failure!==e)failure!!.addSuppressed(e) }
            if(closingRound?.nativeOwnerHeld()==true&&failure==null)failure=IllegalStateException("round-native-owner-held")
            if(retained?.nativeOwnerHeld()==true&&failure==null)failure=IllegalStateException("round-native-owner-held")
            if(closingRound?.retainsLocalStop()!=true&&retained?.retainsLocalStop()!=true)try{synchronized(lock) {
                closingRound?.cancel();retained?.cancel()
                if(retainedRound===retained)retainedRound=null
            }}catch(e:Exception){if(failure==null)failure=e else if(failure!==e)failure!!.addSuppressed(e)}
            roomWorker.execute {
                if(closingRound?.retainsLocalStop()!=true&&retained?.retainsLocalStop()!=true)try { directory.leave() } catch (_: Exception) { /* remote lease expires */ }
                roomWorker.shutdownNow()
                if (failure == null) termination.complete(Unit)
                else termination.completeExceptionally(IllegalStateException("round-retirement-failed", failure))
            }
        }
        roundWorker.shutdown()
        return termination
    }
    override fun close() { closeAsync() }
    private fun observe(callback: () -> Unit) { try { callback() } catch (_: Exception) { /* UI observer */ } }
    private fun errorCode(error: Exception): String =
        (error as? RoomDirectory.DirectoryError)?.code ?: "room_connection_failed"
}
