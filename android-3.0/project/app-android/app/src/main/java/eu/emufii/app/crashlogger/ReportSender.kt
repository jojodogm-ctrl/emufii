package eu.emufii.app.crashlogger

import eu.emufii.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.time.Instant
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal const val MAX_DESCRIPTION = 2000

internal fun reportId(): String = UUID.randomUUID().toString().replace("-", "")

private fun report(id: String, api: Int) = JSONObject()
    .put("event_id", id)
    .put("timestamp", Instant.now().toString())
    .put("platform", "java")
    .put("environment", BuildConfig.BUILD_TYPE)
    .put("release", "${BuildConfig.APPLICATION_ID}@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}")
    .put("tags", JSONObject().put("android_api", api.toString()))

internal fun issueReport(id: String, description: String, api: Int, screenshot: String?): JSONObject {
    val text = description.trim()
    require(text.length in 1..MAX_DESCRIPTION)
    return report(id, api)
        .put("level", "info")
        .put("logger", "user-report")
        .put("message", text.take(180))
        .put("extra", JSONObject().put("description", text).put("screenshot_base64", screenshot))
}

internal fun pendingCrash(error: Throwable, api: Int): JSONObject {
    val errors = JSONArray()
    val chain = generateSequence(error) { it.cause }.take(5).toList()
    for (cause in chain.asReversed()) {
        val frames = JSONArray()
        for (frame in cause.stackTrace.take(64).asReversed()) {
            frames.put(JSONObject()
                .put("module", frame.className)
                .put("function", frame.methodName)
                .put("lineno", frame.lineNumber.takeIf { it > 0 }))
        }
        val name = cause.javaClass.name
        val exception = JSONObject()
            .put("type", name.substringAfterLast('.'))
            .put("module", name.substringBeforeLast('.', ""))
            .put("stacktrace", JSONObject().put("frames", frames))
        if (cause === error) {
            exception.put("mechanism", JSONObject().put("type", "UncaughtExceptionHandler").put("handled", false))
        }
        errors.put(exception)
    }
    return report(reportId(), api)
        .put("level", "fatal")
        .put("exception", JSONObject().put("values", errors))
}

internal class PendingReport(private val file: File, private val destination: String) {
    fun save(log: String, event: JSONObject, automatic: Boolean = false) {
        val data = JSONObject().put("destination", destination).put("log", log).put("event", event)
        file.writeText(data.put("automatic", automatic).toString())
    }

    fun read(): JSONObject? {
        if (!file.isFile) return null
        val data = runCatching { JSONObject(file.readText()) }.getOrNull()
        val event = data?.optJSONObject("event")
        if (destination.isEmpty() || data?.optString("destination") != destination ||
            event == null || event.optString("event_id").isEmpty()
        ) {
            file.delete()
            return null
        }
        return data
    }

    fun forDelivery(automatic: Boolean): JSONObject? =
        read()?.takeIf { it.optBoolean("automatic") == automatic }

    fun discard(log: String? = null) {
        if (log == null || read()?.optString("log") == log) file.delete()
    }
}

internal suspend fun sendReport(event: JSONObject): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val dsn = URI(BuildConfig.GLITCHTIP_DSN)
        val url = URI("https", null, dsn.host, -1, "/api${dsn.path}/envelope/", null, null).toURL()
        val id = event.getString("event_id")
        val header = JSONObject().put("event_id", id)
        val body = "$header\n{\"type\":\"event\"}\n$event\n".toByteArray()
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5000
            connection.readTimeout = 10000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/x-sentry-envelope")
            connection.setRequestProperty("X-Sentry-Auth", "Sentry sentry_version=7, sentry_key=${dsn.userInfo}")
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            connection.responseCode in 200..299 &&
                connection.inputStream.bufferedReader().use { JSONObject(it.readText()).optString("id") == id }
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(false)
}
