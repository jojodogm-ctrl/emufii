package eu.emufii.app.audio

import android.content.Context
import android.net.Uri
import android.system.ErrnoException
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

internal object JingleLoudness {
    /** GameJingles publishes immutable local files with an atomic rename when a track is replaced. */
    suspend fun gain(context: Context, uri: Uri, durationLimitMs: Long): Float = withContext(Dispatchers.IO) {
        if (uri.scheme != "file") return@withContext 1f
        val file = File(uri.path ?: return@withContext 1f)
        val stamp = stamp(file, durationLimitMs) ?: return@withContext 1f
        val cache = context.getSharedPreferences("jingle_loudness_v2", Context.MODE_PRIVATE)
        val key = file.absolutePath
        val entry = cache.getString(key, null)
        if (entry != null && entry.startsWith(stamp)) {
            entry.substring(stamp.length).toFloatOrNull()?.takeIf { it > 0f && it <= 4f }?.let {
                return@withContext it
            }
        }

        val measured = JingleLevelDecoder.measure(file, durationLimitMs) ?: return@withContext 1f
        currentCoroutineContext().ensureActive()
        if (stamp != stamp(file, durationLimitMs)) return@withContext 1f
        cache.edit().putString(key, stamp + measured).apply()
        measured
    }

    private fun stamp(file: File, durationLimitMs: Long): String? = try {
        val stat = Os.stat(file.path)
        "${stat.st_dev}:${stat.st_ino}:${stat.st_size}:${stat.st_mtim.tv_sec}:${stat.st_mtim.tv_nsec}:$durationLimitMs/"
    } catch (_: ErrnoException) {
        null
    }
}
