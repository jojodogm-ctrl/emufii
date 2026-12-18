package com.mpds.online

/** Monotonic schedule for a local DS owner. Elapsed slots never request extra game steps. */
internal class RoomFramePacer(startNs: Long) {
    private var deadline = startNs

    fun afterFrame(frameStartNs: Long, frameEndNs: Long): Long {
        // A paused or newly resumed owner starts a fresh schedule.
        if (frameStartNs - deadline >= PERIOD_NS) deadline = frameStartNs
        deadline += PERIOD_NS
        // An over-budget frame may finish after several radio/OS deadlines.
        if (frameEndNs - deadline >= PERIOD_NS) deadline = frameEndNs
        return deadline
    }

    private companion object {
        // 60.000 Hz, not the DS's 59.83 Hz: the native in-frame pacers (MPDS rooms, Download Play) run on
        // 16,667 us frames, and a 60 or 120 Hz display then shows every frame for the same number of vsyncs.
        const val PERIOD_NS = 1_000_000_000L / 60
    }
}
