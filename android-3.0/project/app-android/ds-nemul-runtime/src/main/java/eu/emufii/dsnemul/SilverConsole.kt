package eu.emufii.dsnemul

import android.os.Debug
import java.nio.ByteBuffer

internal class SilverConsole(
    private val video: ByteBuffer,
    private val audio: SilverAudio,
    private val clock: () -> Long,
    val metrics: SilverMetrics?,
    private val controls: () -> Long,
) : SilverEmulator {
    private val samples = ShortArray(SilverCore.SAMPLE_SHORTS)
    private val receipt = LongArray(SilverCore.FINGERPRINT_LONGS)
    private var lastCost = Long.MAX_VALUE

    override fun sample(frame: Int) = controls()

    override fun advance(frame: Int, commands: LongArray) {
        val caller = if (metrics != null) Debug.threadCpuTimeNanos() else 0L
        val before = clock()
        val pairs = SilverCore.advance(frame, commands, video, samples)
        metrics?.costs?.record(clock() - before, Debug.threadCpuTimeNanos() - caller)
        check(pairs >= 0)
        audio.offer(samples, pairs)
        lastCost = clock() - before
    }

    override fun fingerprint(frame: Int): SilverFingerprint {
        check(SilverCore.fingerprint(frame, receipt) == 0 && receipt[SilverCore.FRAME] == frame.toLong())
        return SilverFingerprint(receipt[SilverCore.INPUTS], receipt[SilverCore.DIGEST])
    }

    override fun canDrain() = lastCost < SILVER_TICK_NS * 2 / 5 && audio.canDrain()
}
