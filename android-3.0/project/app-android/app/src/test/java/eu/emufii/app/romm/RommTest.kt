package eu.emufii.app.romm

import eu.emufii.app.library.Console
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class RommTest {
    private val requests = mutableListOf<Request>()
    private fun api(body: String, status: Int = 200, type: String = "application/json") =
        RommApi("https://example.org/home/romm/api/", "test-key", OkHttpClient.Builder().addInterceptor { call ->
            requests += call.request()
            Response.Builder().request(call.request()).message("fixture").code(status).protocol(Protocol.HTTP_1_1)
                .body(body.toResponseBody(type.toMediaType())).build()
        }.build())

    private fun game() = RommGame(42, "Demo", "Demo Game #1.nds", "DS", Console.DS, 4, null, null)

    private fun fails(issue: RommIssue, block: suspend () -> Unit) {
        val failure = assertThrows(RommFailure::class.java) { runBlocking { block() } }
        assertEquals(issue, failure.issue)
    }

    @Test fun pageUsesServerBasePathAndBearer() = runBlocking {
        val page = api("""{"items":[{"id":42,"platform_slug":"nds","fs_name":"Demo Game #1.nds","fs_size_bytes":4}],"offset":12,"total":30}""")
            .games("A&B", 7, 12)
        val request = requests.single()
        assertEquals("/home/romm/api/roms", request.url.encodedPath)
        assertEquals("Bearer test-key", request.header("Authorization"))
        assertEquals("A&B", request.url.queryParameter("search_term"))
        assertEquals("7", request.url.queryParameter("platform_ids"))
        assertEquals("12", request.url.queryParameter("offset"))
        assertTrue(page.hasNext)
        assertEquals(Console.DS, page.games.single().console)
    }

    @Test fun deniedOrUnexpectedResponseFailsClosed() {
        fails(RommIssue.ACCESS) { api("{}", 401).games() }
        fails(RommIssue.ACCESS) { api("{}", 403).saves(42) }
        fails(RommIssue.SERVER) { api("{}", 302).games() }
        fails(RommIssue.ADDRESS) { RommApi("http://example.org", "secret") }
        fails(RommIssue.ADDRESS) { RommApi("https://name:password@example.org/", "secret") }
        fails(RommIssue.ADDRESS) { RommApi("https://example.org/?token=test", "") }
        fails(RommIssue.FORMAT) { api("bad").image("https://other.example.org/image") }
        fails(RommIssue.FORMAT) { api("bad").image("/assets/romm/resources/../other") }
        assertEquals(3, requests.size)
    }

    @Test fun handlesAmbiguousAndUnsupportedFiles() = runBlocking {
        val games = api("""{"items":[
            {"id":1,"platform_slug":"psx","fs_name":"Demo.chd"},
            {"id":2,"platform_slug":"ps2","fs_name":"Demo.iso"},
            {"id":3,"platform_slug":"nds","fs_name":"../game.nds"},
            {"id":4,"fs_name":"a.zip","has_multiple_files":true},
            {"id":5,"fs_name":"a.nds","has_file_on_disk":false},
            {"id":6,"fs_name":"b.nds","is_physical":true},
            {"id":7,"fs_name":"Demo.iso"},
            {"id":8,"platform_slug":"gb","fs_name":"a.zip"},
            {"id":9,"platform_slug":"nds","fs_name":"a.zip"}
        ],"offset":0,"total":9}""").games()
        assertFalse(games.hasNext)
        assertEquals(listOf(Console.PS1, Console.PS2, null, null, null, null, null, Console.GB, Console.DS),
            games.games.map { it.console })
    }

    @Test fun downloadsOnlyCompleteGames() {
        val out = ByteArrayOutputStream()
        val type = "application/octet-stream"
        runBlocking { api("1234", type = type).download(game(), out) {} }
        assertEquals("1234", out.toString())
        assertEquals("/home/romm/api/roms/42/content/Demo%20Game%20%231.nds", requests.single().url.encodedPath)
        fails(RommIssue.INCOMPLETE) { api("123", type = type).download(game(), out) {} }
        fails(RommIssue.FORMAT) { api("html", type = "text/html").download(game(), out) {} }
        fails(RommIssue.UNSUPPORTED) { api("").download(game().copy(console = null), out) {} }
        assertEquals("1234", out.toString())
    }

    @Test fun savesStayWithinTheSelectedGame() = runBlocking {
        val list = api("""[
            {"id":1,"rom_id":42,"file_name":"A.srm","file_size_bytes":4,"updated_at":"2026-01-02","slot":"emufii"},
            {"id":2,"rom_id":77,"file_name":"B.srm","file_size_bytes":1,"updated_at":"2026-01-01"},
            {"id":3,"rom_id":42,"missing_from_fs":true}
        ]""").saves(42)
        assertEquals(1L, list.single().id)
        assertEquals("42", requests.single().url.queryParameter("rom_id"))
        val bytes = api("data", type = "application/octet-stream").saveBytes(list.single())
        assertArrayEquals("data".toByteArray(), bytes)
        assertTrue(requests.last().url.encodedPath.endsWith("/saves/1/content"))
    }

    @Test fun manualUploadDoesNotReplaceAutomaticSlot() {
        runBlocking { api("""{"rom_id":42}""").upload(42, "game.sav", byteArrayOf(1, 2)) }
        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("false", request.url.queryParameter("overwrite"))
        assertNull(request.url.queryParameter("slot"))
        val data = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
        assertTrue(data.contains("name=\"saveFile\""))
        fails(RommIssue.CONFLICT) { api("{}", 409).upload(42, "game.srm", byteArrayOf(1), "emufii") }
        assertEquals("emufii", requests.last().url.queryParameter("slot"))
    }

    @Test fun changesOnBothSidesPreserveBothCopies() {
        assertEquals(SaveAction.SAME, saveAction("a", "a", null))
        assertEquals(SaveAction.UPLOAD, saveAction("a", null, null))
        assertEquals(SaveAction.DOWNLOAD, saveAction(null, "b", null))
        assertEquals(SaveAction.DOWNLOAD, saveAction("a", "b", "a"))
        assertEquals(SaveAction.UPLOAD, saveAction("b", "a", "a"))
        assertEquals(SaveAction.CONFLICT, saveAction("a", "b", null))
        assertEquals(SaveAction.CONFLICT, saveAction("b", "c", "a"))
        assertEquals(SaveAction.CONFLICT, saveAction("b", null, "a"))
    }

    @Test fun automaticTransfersStopWhenAccessExpires() {
        for (limit in 0..2) {
            requests.clear()
            val client = api("[]")
            var calls = 0
            assertThrows(kotlinx.coroutines.CancellationException::class.java) {
                runBlocking {
                    syncRommSave(client, 42, "a.srm", byteArrayOf(1), null, false,
                        allowed = { calls++ < limit }, restore = { fail() }, record = { fail() })
                }
            }
            assertEquals(if (limit == 0) 0 else 1, requests.size)
            assertFalse(requests.any { it.method == "POST" })
        }
    }

    @Test fun automaticSyncOnlyRecordsSuccessfulTransfers() = runBlocking {
        var failUpload = true
        var remote: String? = null
        var recorded: String? = null
        var local = "1111"
        val client = RommApi("https://example.org/", "token", OkHttpClient.Builder().addInterceptor { call ->
            val request = call.request()
            requests += request
            val upload = request.method == "POST"
            val type = if (request.url.encodedPath.endsWith("/content")) "application/octet-stream" else "application/json"
            val body = when {
                upload -> """{"rom_id":42,"slot":"emufii"}"""
                request.url.encodedPath.endsWith("/content") -> remote!!
                remote == null -> "[]"
                else -> """[{"id":2,"rom_id":42,"file_name":"A.srm","file_size_bytes":4,"updated_at":"2026-01-03","slot":"emufii"}]"""
            }
            Response.Builder().request(request).message("fixture").code(if (upload && failUpload) 503 else 200)
                .protocol(Protocol.HTTP_1_1).body(body.toResponseBody(type.toMediaType())).build()
        }.build())
        suspend fun sync(before: Boolean) = syncRommSave(client, 42, "a.srm", local.toByteArray(), recorded, before,
            allowed = { true }, restore = { local = it.toString(Charsets.UTF_8) }, record = { recorded = it })
        assertEquals(RommIssue.SERVER, (runCatching { sync(false) }.exceptionOrNull() as RommFailure).issue)
        assertNull(recorded)
        failUpload = false
        sync(false)
        assertEquals(local.toByteArray().saveDigest(), recorded)
        remote = "2222"
        sync(false)
        assertEquals("1111", local)
        sync(true)
        assertEquals("2222", local)
        val uploads = requests.count { it.method == "POST" }
        sync(true)
        assertEquals(uploads, requests.count { it.method == "POST" })
        local = "3333"
        remote = "4444"
        assertEquals(RommIssue.CONFLICT, (runCatching { sync(true) }.exceptionOrNull() as RommFailure).issue)
        assertEquals("3333", local)
        assertEquals(uploads, requests.count { it.method == "POST" })
    }
}
