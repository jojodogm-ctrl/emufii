package eu.emufii.app.update

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal fun copyUpdateBody(
    input: InputStream,
    output: OutputStream,
    expected: Long,
    maxBytes: Long,
    onProgress: (Long, Long) -> Unit = { _, _ -> },
    checkRead: () -> Unit
): ByteArray {
    if (expected > maxBytes) throw IOException("APK exceeds its size limit")
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var written = 0L
    var lastPercent = 0L
    while (true) {
        checkRead()
        val count = input.read(buffer)
        if (count < 0) break
        written += count
        if (written > maxBytes) throw IOException("APK exceeds its size limit")
        if (expected >= 0 && written > expected) throw IOException("APK download does not match its declared size")
        output.write(buffer, 0, count)
        digest.update(buffer, 0, count)
        if (expected > 0) {
            val percent = written * 100 / expected
            if (percent > lastPercent) {
                lastPercent = percent
                onProgress(written, expected)
            }
        }
    }
    if (written == 0L || expected >= 0 && written != expected) throw IOException("APK download is incomplete")
    return digest.digest()
}
