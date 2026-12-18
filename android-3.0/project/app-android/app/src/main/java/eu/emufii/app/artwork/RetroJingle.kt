package eu.emufii.app.artwork

import android.content.Context
import android.net.Uri
import eu.emufii.app.library.Console
import eu.emufii.app.retro.RetroEngine
import eu.emufii.app.retro.RetroSystem
import java.io.File

/** Called serially in the jingle worker process, away from the player's libretro core and saves. */
internal object RetroJingle {
    private fun workDirectory(context: Context) = File(context.cacheDir, "retro-jingle-work")

    fun clearInterruptedWork(context: Context) {
        workDirectory(context).deleteRecursively()
    }

    const val N64_JINGLE_CORE = "libmupen64plus_jingle_libretro.so"

    fun capture(context: Context, console: Console, uri: Uri, filename: String, fastN64: Boolean = false): ByteArray? {
        val system = RetroSystem.of(console)
        val library = when (console) {
            Console.N64 -> if (fastN64) N64_JINGLE_CORE else requireNotNull(system).coreLibrary
            Console.NES, Console.SNES -> requireNotNull(system).coreLibrary
            Console.GB, Console.GBC, Console.GBA -> "libmgba_libretro.so"
            Console.MASTER_SYSTEM, Console.MEGA_DRIVE -> "libblastem_libretro.so"
            else -> return null
        }

        // The worker may have been killed halfway through a previous boot.
        val work = workDirectory(context)
        if (work.exists() && !work.deleteRecursively()) return null
        if (!work.mkdir()) return null
        try {
            val rom = JingleCartridge.stage(context, console, uri, filename, work) ?: return null
            val corePath = File(context.applicationInfo.nativeLibraryDir, library).path
            val inputMap = if (fastN64 && console == Console.N64) "n64-jingle" else system?.inputMap ?: "joypad16"
            val engine = RetroEngine.open(
                corePath, inputMap, rom.path, work.path, work.path,
                system?.options(1).orEmpty(), seats = 1,
            ).getOrNull() ?: return null
            return try {
                // The Master System's Start is on controller button 1 (libretro A in BlastEm).
                if (console == Console.MASTER_SYSTEM) engine.captureBootJingle(startMask = 1 shl 8)
                else engine.captureBootJingle()
            } finally {
                engine.close()
            }
        } finally {
            work.deleteRecursively()
        }
    }
}
