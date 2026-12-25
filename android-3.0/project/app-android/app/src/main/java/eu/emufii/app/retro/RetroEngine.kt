package eu.emufii.app.retro

import android.view.Surface
import java.io.File
import java.util.function.BooleanSupplier

/** One core and its session, owned by the native bridge (cpp/retro_jni.cpp); every call is from the UI thread. */
class RetroEngine private constructor(private var handle: Long) {
    private var temporaryRom: File? = null

    internal fun releaseRomOnClose(file: File) { temporaryRom = file }

    enum class Phase { LOBBY, RUNNING, STALLED, FAILED, SOLO, STOPPED, CONFIRM_FRESH }

    data class Status(
        val phase: Phase,
        val frame: Int,
        val delay: Int,
        val waitingOn: Int,
        val stalls: Int,
        val resyncs: Int,
        val rttMs: Int,
        val activeSeats: Int,
    )

    class Start(
        val sessionId: Int,
        val seat: Int,
        val isHost: Boolean,
        /** "10.66.1.1:7311" for a guest, null for the host and alone. */
        val hub: String?,
        val port: Int,
        val expectedSeats: Int,
        val savePath: String?,
        /** Keep this device's own progress. Classic online games use a separate room file. */
        val persistSave: Boolean,
        val frameGeneration: Boolean = false,
    )

    /** Null, or why the session could not start. */
    fun start(s: Start): String? = nativeStart(
        handle, s.sessionId, s.seat, s.isHost, s.hub, s.port, s.expectedSeats, 0, s.savePath, s.persistSave, s.frameGeneration,
    )

    fun voteForFreshStart(accept: Boolean) = nativeFreshStartVote(handle, accept)

    fun setSurface(surface: Surface?) = nativeSetSurface(handle, surface)

    fun setFrameGenerationPaused(paused: Boolean) = nativeSetFrameGenerationPaused(handle, paused)

    fun setPad(bits: Int) = nativeSetPad(handle, bits)

    internal fun coreOptions() = nativeCoreOptions(handle)

    /** Run the core without starting a player session, in the isolated library preview worker. */
    internal fun captureBootJingle(startMask: Int = 1 shl 3): ByteArray? = nativeCaptureBootJingle(handle, startMask)

    fun setPad(bytes: ByteArray) = nativeSetPadBytes(handle, bytes, Float.NaN, Float.NaN)

    internal fun setPad(bytes: ByteArray, pointer: WiiPointer.Position?) =
        nativeSetPadBytes(handle, bytes, pointer?.x ?: Float.NaN, pointer?.y ?: Float.NaN)

    internal fun viewport() = IntArray(6).also { nativeViewport(handle, it) }

    internal fun videoSize() = nativeVideoSize(handle)

    internal fun companion(): FloatArray? = if (handle != 0L) nativeCompanion(handle) else null

    internal fun companionWorld(knownMesh: Long): ByteArray? = if (handle != 0L) nativeCompanionWorld(handle, knownMesh) else null

    internal fun companionGalaxy(): ByteArray? = if (handle != 0L) nativeCompanionGalaxy(handle) else null
    internal fun companionGalaxyAssets(root: File) { if (handle != 0L) nativeCompanionGalaxyAssets(handle, root.path) }

    // Shared ownership boundary for asynchronous TEST capture calls and normal close().
    private val captureLifetime = Any()
    private var captureRequested = false
    internal fun galaxyStatusForTest(): IntArray? = synchronized(captureLifetime) {
        if (!eu.emufii.app.BuildConfig.DEBUG || handle == 0L) null else nativeGalaxyStatusForTest(handle)
    }
    internal fun requestOriginalCaptureForTest(token: Long, profile: Int, ttlXfb: Int): Boolean = synchronized(captureLifetime) {
        if (!eu.emufii.app.BuildConfig.DEBUG || handle == 0L || token <= 0 || profile !in 1..3 || ttlXfb !in 1..120) false
        else nativeRequestOriginalCaptureForTest(handle, token, profile, ttlXfb).also { if (it) captureRequested = true }
    }
    internal fun gpuCandidateForTest(knownSequence: Long): ByteArray? = synchronized(captureLifetime) {
        if (!eu.emufii.app.BuildConfig.DEBUG || handle == 0L || knownSequence < 0) null
        else nativeGpuCandidateForTest(handle, knownSequence)
    }
    internal fun captureGalaxyProofForTest(): ByteArray? = synchronized(captureLifetime) {
        if (!eu.emufii.app.BuildConfig.DEBUG || handle == 0L) null else nativeCompanionGalaxy(handle)
    }
    internal fun captureSunshineProofForTest(knownMesh: Long): ByteArray? = synchronized(captureLifetime) {
        if (!eu.emufii.app.BuildConfig.DEBUG || handle == 0L) null else nativeCompanionWorld(handle, knownMesh)
    }
    internal fun gpuCaptureOffForTest() = synchronized(captureLifetime) {
        if (eu.emufii.app.BuildConfig.DEBUG && handle != 0L && captureRequested) nativeGpuCaptureOffForTest(handle)
        captureRequested = false
    }

    fun status(): Status {
        val v = IntArray(8)
        nativeStatus(handle, v)
        return Status(Phase.entries[v[0]], v[1], v[2], v[3], v[4], v[5], v[6], v[7])
    }

    fun error(): String? = nativeError(handle)

    fun close() = synchronized(captureLifetime) {
        if (handle != 0L) {
            if (eu.emufii.app.BuildConfig.WIIDS_COMPANION && captureRequested) nativeGpuCaptureOffForTest(handle)
            nativeClose(handle)
        }
        captureRequested = false
        handle = 0L
        temporaryRom?.delete()
        temporaryRom = null
    }

    companion object {
        init {
            System.loadLibrary("emufii_retro")
        }

        /** The core loaded with the game, or the reason it was refused. */
        fun open(
            corePath: String, system: RetroSystem, romPath: String, systemDir: String, saveDir: String,
            seats: Int, checksum: Long = 0, surface: Surface? = null,
        ): Result<RetroEngine> = open(
            corePath, system.inputMap, romPath, systemDir, saveDir, system.options(seats), seats, checksum, surface
        )

        internal fun open(
            corePath: String, inputMap: String, romPath: String, systemDir: String, saveDir: String,
            options: List<String>, seats: Int, checksum: Long = 0, surface: Surface? = null,
            gbaBios: ByteArray? = null, soloOptions: List<String> = emptyList(),
        ): Result<RetroEngine> {
            val error = arrayOfNulls<String>(1)
            val h = nativeOpen(corePath, inputMap, romPath, systemDir, saveDir, options.toTypedArray(),
                seats, checksum, surface, gbaBios, soloOptions.toTypedArray(), error)
            return if (h != 0L) Result.success(RetroEngine(h))
            else Result.failure(IllegalStateException(error[0] ?: "core refused"))
        }

        @JvmStatic private external fun nativeOpen(
            corePath: String, system: String, romPath: String, systemDir: String, saveDir: String,
            options: Array<String>, seats: Int, checksum: Long, surface: Surface?, gbaBios: ByteArray?,
            soloOptions: Array<String>, error: Array<String?>,
        ): Long

        @JvmStatic private external fun nativeCoreOptions(handle: Long): Array<String>

        @JvmStatic private external fun nativeViewport(handle: Long, rectangle: IntArray)
        @JvmStatic private external fun nativeVideoSize(handle: Long): Long

        @JvmStatic private external fun nativeCaptureBootJingle(handle: Long, startMask: Int): ByteArray?

        internal fun prepareCompanion(game: File, output: File, cancelled: () -> Boolean = { false }): Result<Int> = runCatching {
            check(!cancelled()) { "Companion preparation cancelled" }
            if (eu.emufii.app.retro.companion.DoubleDashResources.matches(game)) {
                eu.emufii.app.retro.companion.DoubleDashResources.prepare(game, output, cancelled)
                return@runCatching 3
            }
            val errors = arrayOfNulls<String>(1)
            val profile = nativePrepareCompanion(game.path, output.path, errors, BooleanSupplier { cancelled() })
            check(!cancelled()) { "Companion preparation cancelled" }
            check(profile >= 0) { errors[0] ?: "Companion resources could not be prepared" }
            if (profile == 6) {
                check(!cancelled()) { "Companion preparation cancelled" }
                eu.emufii.app.retro.companion.brawl.BrawlResources.prepare(output, BooleanSupplier { cancelled() })
                check(!cancelled()) { "Companion preparation cancelled" }
            }
            profile
        }

        @JvmStatic private external fun nativeCompanion(handle: Long): FloatArray?
        @JvmStatic private external fun nativeCompanionWorld(handle: Long, knownMesh: Long): ByteArray?
        @JvmStatic private external fun nativeCompanionGalaxy(handle: Long): ByteArray?
        @JvmStatic private external fun nativeCompanionGalaxyAssets(handle: Long, root: String)
        @JvmStatic private external fun nativeRequestOriginalCaptureForTest(handle: Long, token: Long, profile: Int, ttlXfb: Int): Boolean
        @JvmStatic private external fun nativeGpuCandidateForTest(handle: Long, knownSequence: Long): ByteArray?
        @JvmStatic private external fun nativeGpuCaptureOffForTest(handle: Long)
        @JvmStatic private external fun nativeGalaxyStatusForTest(handle: Long): IntArray?
        @JvmStatic private external fun nativePrepareCompanion(game: String, output: String, errors: Array<String?>, cancelled: BooleanSupplier): Int

        @JvmStatic private external fun nativeStart(
            h: Long, sessionId: Int, seat: Int, isHost: Boolean, hub: String?, port: Int,
            expectedSeats: Int, fixedDelay: Int, savePath: String?, persistSave: Boolean, frameGeneration: Boolean,
        ): String?

        @JvmStatic private external fun nativeFreshStartVote(h: Long, accept: Boolean)
        @JvmStatic private external fun nativeSetSurface(h: Long, surface: Surface?)
        @JvmStatic private external fun nativeSetFrameGenerationPaused(h: Long, paused: Boolean)
        @JvmStatic private external fun nativeSetPad(h: Long, bits: Int)
        @JvmStatic private external fun nativeSetPadBytes(h: Long, bytes: ByteArray, pointerX: Float, pointerY: Float)
        @JvmStatic private external fun nativeStatus(h: Long, out: IntArray)
        @JvmStatic private external fun nativeError(h: Long): String?
        @JvmStatic private external fun nativeClose(h: Long)
    }
}
