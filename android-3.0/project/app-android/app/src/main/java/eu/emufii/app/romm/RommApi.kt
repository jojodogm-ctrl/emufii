package eu.emufii.app.romm

import eu.emufii.app.library.Console
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal enum class RommIssue { ADDRESS, ACCESS, SERVER, FORMAT, INCOMPLETE, EXISTS, FOLDER, UNSUPPORTED, SECRET, CONFLICT, SAVE }
internal class RommFailure(val issue: RommIssue) : IOException(issue.name)
internal data class RommSave(val id: Long, val name: String, val date: String, val size: Long, val slot: String?)
internal data class RommPlatform(val id: Long, val name: String)
internal data class RommGame(
    val id: Long,
    val title: String,
    val filename: String,
    val platform: String,
    val console: Console?,
    val bytes: Long,
    val cover: String?,
    val thumb: String?,
)

internal data class RommPage(val games: List<RommGame>, val offset: Int, val total: Int) {
    val hasNext get() = games.isNotEmpty() && offset + games.size < total
}

private fun JSONObject.text(key: String) = (opt(key) as? String)?.trim()?.takeIf { it.isNotBlank() }

private fun JSONObject.game(): RommGame {
    val filename = opt("fs_name") as? String ?: ""
    val ext = filename.substringAfterLast('.', "").lowercase()
    val platform = text("platform_slug").orEmpty()
    val folder = listOfNotNull(platform, text("platform_fs_slug"), text("platform_display_name"))
        .firstNotNullOfOrNull { Console.forFolder(it) }
    val console = when {
        filename.isBlank() || filename.length > 240 || filename.startsWith(".") || filename != filename.trim() ||
            filename.any { it.isISOControl() || it in "/\\:*?\"<>|" } -> null
        optBoolean("missing_from_fs") || optBoolean("is_physical") || !optBoolean("has_file_on_disk", true) ||
            optBoolean("has_multiple_files") || optBoolean("has_nested_single_file") ||
            !optBoolean("has_simple_single_file", true) || optBoolean("multi") -> null
        folder == Console.DS && ext == "zip" -> folder
        folder != null -> Console.forFolder(folder.wireName, ext)
        ext in setOf("iso", "chd", "pbp") -> null
        else -> Console.forExtension(ext)
    }
    return RommGame(
        getLong("id"), text("name") ?: text("fs_name_no_ext") ?: filename, filename,
        console?.shortLabel ?: text("platform_display_name") ?: platform, console,
        optLong("fs_size_bytes").coerceAtLeast(0), text("path_cover_large"), text("path_cover_small")
    )
}

internal class RommApi(address: String, private val token: String, private val http: OkHttpClient = client) {
    private val base = address.trim().trimEnd('/').removeSuffix("/api").toHttpUrlOrNull()
        ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null }
        ?: throw RommFailure(RommIssue.ADDRESS)
    val server = base.toString().trimEnd('/')

    val accountId = MessageDigest.getInstance("SHA-256").digest("$server\n$token".toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun api(path: String) = base.newBuilder().addPathSegments("api/$path")

    suspend fun platforms(): List<RommPlatform> = request(api("platforms").build()) { body ->
        val array = JSONArray(body.limited(MAX_JSON).toString(Charsets.UTF_8))
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            RommPlatform(item.getLong("id"), item.text("display_name") ?: item.text("name") ?: item.getString("slug"))
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun games(search: String = "", platform: Long? = null, offset: Int = 0): RommPage {
        val url = api("roms").addQueryParameter("limit", PAGE.toString()).addQueryParameter("offset", offset.toString())
            .addQueryParameter("with_total", "true").addQueryParameter("with_char_index", "false")
            .addQueryParameter("with_filter_values", "false").addQueryParameter("with_rom_id_index", "false")
        if (search.isNotBlank()) url.addQueryParameter("search_term", search.trim())
        if (platform != null) url.addQueryParameter("platform_ids", platform.toString())
        return request(url.build()) { body ->
            val page = JSONObject(body.limited(MAX_JSON).toString(Charsets.UTF_8))
            val items = page.getJSONArray("items")
            if (items.length() > PAGE || page.getInt("offset") != offset) throw RommFailure(RommIssue.FORMAT)
            RommPage(List(items.length()) { items.getJSONObject(it).game() }, offset, page.getInt("total"))
        }
    }

    suspend fun image(path: String): ByteArray {
        val relative = path.substringBefore('?').removePrefix("/")
        if (!relative.startsWith("assets/romm/resources/") || relative.split('/').any {
                it.isEmpty() || it == "." || it == ".." || '\\' in it || '%' in it
            }) throw RommFailure(RommIssue.FORMAT)
        val url = base.newBuilder().addPathSegments(relative).build()
        return request(url) { it.limited(MAX_COVER) }
    }

    suspend fun download(game: RommGame, out: OutputStream, progress: (Long) -> Unit) {
        if (game.console == null || game.id <= 0) throw RommFailure(RommIssue.UNSUPPORTED)
        val url = api("roms/${game.id}/content").addPathSegment(game.filename).build()
        request(url, streaming = true) { body ->
            val type = body.contentType()
            if (type?.type == "text" || type?.subtype == "json") throw RommFailure(RommIssue.FORMAT)
            val length = body.contentLength()
            if (game.bytes > 0 && length >= 0 && game.bytes != length) throw RommFailure(RommIssue.INCOMPLETE)
            val expected = game.bytes.takeIf { it > 0 } ?: length
            if (expected <= 0) throw RommFailure(RommIssue.INCOMPLETE)
            val input = body.byteStream()
            val buffer = ByteArray(64 * 1024)
            var copied = 0L
            var last = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                copied += count
                if (copied > expected) throw RommFailure(RommIssue.INCOMPLETE)
                out.write(buffer, 0, count)
                val now = System.nanoTime()
                if (now - last >= 150_000_000L) {
                    progress(copied)
                    last = now
                }
            }
            if (copied != expected) throw RommFailure(RommIssue.INCOMPLETE)
            progress(copied)
        }
    }

    suspend fun saves(rom: Long): List<RommSave> {
        val url = api("saves").addQueryParameter("rom_id", rom.toString()).build()
        return request(url) { body ->
            val list = JSONArray(body.limited(MAX_JSON).toString(Charsets.UTF_8))
            (0 until list.length()).mapNotNull { i ->
                val save = list.getJSONObject(i)
                if (save.getLong("rom_id") != rom || save.optBoolean("missing_from_fs")) return@mapNotNull null
                RommSave(save.getLong("id"), save.getString("file_name").substringAfterLast('/').substringAfterLast('\\'),
                    save.getString("updated_at"), save.getLong("file_size_bytes"), save.text("slot"))
            }.sortedByDescending { it.date }
        }
    }

    suspend fun saveBytes(save: RommSave): ByteArray = request(api("saves/${save.id}/content").build()) { body ->
        if (body.contentType()?.type == "text" || body.contentType()?.subtype == "json") throw RommFailure(RommIssue.SAVE)
        body.limited(MAX_SAVE).also {
            if (it.isEmpty() || it.size.toLong() != save.size) throw RommFailure(RommIssue.INCOMPLETE)
        }
    }

    suspend fun upload(rom: Long, filename: String, bytes: ByteArray, slot: String? = null) {
        if (bytes.isEmpty() || bytes.size > MAX_SAVE) throw RommFailure(RommIssue.SAVE)
        val url = api("saves").addQueryParameter("rom_id", rom.toString())
            .addQueryParameter("overwrite", "false")
        if (slot != null) url.addQueryParameter("slot", slot).addQueryParameter("emulator", "Emufii")
        val name = filename.substringAfterLast('/').substringAfterLast('\\').filterNot(Char::isISOControl)
        val data = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("saveFile", name.ifBlank { "game.sav" }, bytes.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        request(url.build(), post = data) { body ->
            val saved = JSONObject(body.limited(MAX_JSON).toString(Charsets.UTF_8))
            if (saved.getLong("rom_id") != rom || slot != null && saved.text("slot") != slot) throw RommFailure(RommIssue.SAVE)
        }
    }

    private suspend fun <T> request(url: HttpUrl, streaming: Boolean = false, post: RequestBody? = null, read: (ResponseBody) -> T): T = coroutineScope {
        val request = Request.Builder().url(url)
        if (post != null) request.post(post)
        if (token.isNotEmpty()) {
            if (token.any { it !in '!'..'~' }) throw RommFailure(RommIssue.ACCESS)
            request.header("Authorization", "Bearer $token")
        }
        val call = http.newCall(request.build())
        if (!streaming) call.timeout().timeout(20, TimeUnit.SECONDS)
        val result = async(Dispatchers.IO) {
            call.execute().use { response ->
                when (response.code) {
                    200, 201 -> read(response.body ?: throw RommFailure(RommIssue.FORMAT))
                    409 -> throw RommFailure(RommIssue.CONFLICT)
                    401, 403 -> throw RommFailure(RommIssue.ACCESS)
                    else -> throw RommFailure(RommIssue.SERVER)
                }
            }
        }
        try {
            result.await()
        } finally {
            call.cancel()
        }
    }

    private fun ResponseBody.limited(max: Long): ByteArray {
        if (contentLength() > max || source().request(max + 1)) throw RommFailure(RommIssue.FORMAT)
        return bytes()
    }

    companion object {
        const val MAX_SAVE = 32L * 1024 * 1024
        const val PAGE = 12
        private const val MAX_JSON = 6L * 1024 * 1024
        private const val MAX_COVER = 8L * 1024 * 1024
        private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .readTimeout(45, TimeUnit.SECONDS).build()
    }
}
