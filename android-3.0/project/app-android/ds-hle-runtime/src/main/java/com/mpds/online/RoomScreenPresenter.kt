package com.mpds.online

import java.io.Closeable
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Presentation only: this timer must never call JNI, run a frame or feed input. */
internal class RoomScreenPresenter(
    private val active: () -> Boolean,
    private val present: () -> Unit,
    intervalNs: Long = 1_000_000_000L / 60
) : Closeable {
    private val closed = AtomicBoolean(false)
    private val wakePending = AtomicBoolean(false)
    private val worker = ScheduledThreadPoolExecutor(1) {
        Thread(it, "ds-present").apply { isDaemon = true }
    }

    init {
        require(intervalNs > 0)
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
        worker.setContinueExistingPeriodicTasksAfterShutdownPolicy(false)
        worker.removeOnCancelPolicy = true
        worker.scheduleAtFixedRate(::tick, 0, intervalNs, TimeUnit.NANOSECONDS)
    }

    private fun tick() {
        if (closed.get() || !active()) return
        runCatching { present() }
    }

    /** Queue one early presentation of the latest frame, ahead of the periodic tick. */
    fun wake() {
        if (closed.get() || !wakePending.compareAndSet(false, true)) return
        try {
            worker.execute {
                wakePending.set(false)
                tick()
            }
        } catch (_: RejectedExecutionException) {
            wakePending.set(false)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        worker.shutdownNow()
    }
}
