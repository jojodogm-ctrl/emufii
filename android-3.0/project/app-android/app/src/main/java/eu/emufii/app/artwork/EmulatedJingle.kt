package eu.emufii.app.artwork

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.Process
import android.os.RemoteException
import androidx.core.os.BundleCompat
import eu.emufii.app.ui.FrameBoost
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

private const val CAPTURE = 1
private const val CANCEL = 2
private const val RESULT = 3
private const val BIND_GRACE_MS = 5_000L

// The 3D cores may advance at close to the game's real frame rate, including the silent boot.
private fun captureTimeoutMs(console: Console) = when (console) {
    Console.N64, Console.GAMECUBE -> 180_000L
    else -> 60_000L
}

internal object EmulatedJingle {
    private val captureLock = Mutex()

    fun supports(console: Console): Boolean = when (console) {
        Console.NES, Console.SNES, Console.DS, Console.N64, Console.GAMECUBE,
        Console.MASTER_SYSTEM, Console.MEGA_DRIVE, Console.GB, Console.GBC, Console.GBA -> true
        else -> false
    }

    suspend fun extract(context: Context, rom: Rom, outputFile: File): Boolean {
        if (!supports(rom.console)) return false
        return captureLock.withLock {
            withContext(Dispatchers.IO) {
                val fastN64 = rom.console == Console.N64 &&
                    File(context.applicationInfo.nativeLibraryDir, RetroJingle.N64_JINGLE_CORE).isFile
                if (fastN64) {
                    withTimeoutOrNull(captureTimeoutMs(rom.console) + BIND_GRACE_MS) {
                        attempt(context, rom, outputFile, true) || attempt(context, rom, outputFile, false)
                    } ?: false
                } else attempt(context, rom, outputFile, false)
            }
        }
    }

    private suspend fun attempt(context: Context, rom: Rom, file: File, fastN64: Boolean): Boolean {
        val mode = ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or
            ParcelFileDescriptor.MODE_WRITE_ONLY
        return try {
            ParcelFileDescriptor.open(file, mode).use { output ->
                withContext(Dispatchers.Main.immediate) { capture(context.applicationContext, rom, output, fastN64) }
            }
        } catch (_: IOException) {
            false
        }
    }

    private suspend fun capture(context: Context, rom: Rom, output: ParcelFileDescriptor, fastN64: Boolean): Boolean {
        val result = CompletableDeferred<Boolean>()
        val disconnected = CompletableDeferred<Unit>()
        val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (message.what == RESULT) result.complete(message.arg1 == 1)
            true
        })
        var remote: Messenger? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (result.isCompleted || remote != null) return
                val target = Messenger(binder)
                remote = target
                val request = Message.obtain(null, CAPTURE).apply {
                    replyTo = reply
                    data = Bundle().apply {
                        putString("console", rom.console.name)
                        putString("filename", rom.filename)
                        putBoolean("fastN64", fastN64)
                        putString("uri", rom.uri.toString())
                        putParcelable("output", output)
                    }
                }
                try {
                    target.send(request)
                } catch (_: RemoteException) {
                    result.complete(false)
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                disconnected.complete(Unit)
                result.complete(false)
            }
            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
            override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)
        }
        val intent = Intent(context, JingleCaptureService::class.java)
        val bound = try {
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            false
        }
        try {
            if (!bound) return false
            return withTimeoutOrNull(captureTimeoutMs(rom.console) + BIND_GRACE_MS) { result.await() } ?: false
        } finally {
            if (!result.isCompleted || rom.console == Console.N64 && !disconnected.isCompleted) {
                remote?.let { target ->
                    try {
                        target.send(Message.obtain(null, CANCEL).apply { replyTo = reply })
                        // A completed N64 capture also retires its process. Wait for actual binder death
                        // before releasing the mutex so a subsequent game cannot reopen the old core.
                        withContext(NonCancellable) {
                            withTimeoutOrNull(BIND_GRACE_MS) {
                                if (rom.console == Console.N64) disconnected.await() else result.await()
                            }
                        }
                    } catch (_: RemoteException) {
                        // The capture process already exited.
                    }
                }
                result.cancel()
            }
            try {
                context.unbindService(connection)
            } catch (_: IllegalArgumentException) {
                // Android did not register the connection when binding failed.
            }
            if (remote?.binder?.isBinderAlive == false) {
                // SIGKILL interrupts the worker's finally. The capture mutex is still held, and
                // the dead process no longer has an open archive or cartridge in its staging dir.
                withContext(Dispatchers.IO + NonCancellable) {
                    RetroJingle.clearInterruptedWork(context)
                    if (rom.console == Console.GAMECUBE) clearGameCubeJingleWork(context)
                }
            }
        }
    }
}

/** A native core can crash or block during boot. Its only process state belongs to the current preview. */
class JingleCaptureService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper(), ::receive)
    private val messenger = Messenger(main)
    private val terminate = Runnable { Process.killProcess(Process.myPid()) }
    private var active: Messenger? = null

    override fun onBind(intent: Intent): IBinder = messenger.binder

    private fun receive(message: Message): Boolean {
        val reply = message.replyTo ?: return false
        when (message.what) {
            CANCEL -> if (active == reply) terminate.run()
            CAPTURE -> start(reply, message.data)
            else -> return false
        }
        return true
    }

    private fun start(reply: Messenger, args: Bundle) {
        val output = BundleCompat.getParcelable(args, "output", ParcelFileDescriptor::class.java)
        val console = Console.entries.firstOrNull { it.name == args.getString("console") }
        val uri = args.getString("uri")?.let(Uri::parse)
        val filename = args.getString("filename")
        if (active != null || output == null || console == null || uri == null || filename == null) {
            output?.close()
            reply.finish(false)
            return
        }
        active = reply
        main.postDelayed(terminate, captureTimeoutMs(console))
        worker.execute {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val success = try {
                ParcelFileDescriptor.AutoCloseOutputStream(output).use { stream ->
                    val wav = when (console) {
                        Console.DS -> DsJingle.capture(this, uri, filename)
                        Console.GAMECUBE -> onWorkerCores { GameCubeJingle.capture(this, uri) }
                        Console.N64 -> onWorkerCores { RetroJingle.capture(this, console, uri, filename, args.getBoolean("fastN64")) }
                        else -> RetroJingle.capture(this, console, uri, filename)
                    } ?: return@use false
                    stream.write(wav)
                    true
                }
            } catch (_: Exception) {
                false
            } catch (_: LinkageError) {
                false
            }
            main.post {
                main.removeCallbacks(terminate)
                // Mupen and paraLLEl retain Vulkan state in globals after deinit. Keep ownership
                // until the client has received the result and asks us to exit.
                if (console == Console.N64) main.postDelayed(terminate, BIND_GRACE_MS) else active = null
                reply.finish(success)
            }
        }
    }

    private fun onWorkerCores(capture: () -> ByteArray?): ByteArray? {
        val power = getSystemService(PowerManager::class.java)
        return if (!power.isPowerSaveMode && power.currentThermalStatus < PowerManager.THERMAL_STATUS_MODERATE)
            FrameBoost.onMiddleCores(capture) else capture()
    }

    private fun Messenger.finish(success: Boolean) {
        try {
            send(Message.obtain(null, RESULT, if (success) 1 else 0, 0))
        } catch (_: RemoteException) {
            // The library process no longer needs the result.
        }
    }

    override fun onDestroy() {
        if (active != null) terminate.run()
        worker.shutdownNow()
        super.onDestroy()
    }
}
