package eu.emufii.app.crashlogger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReportSenderTest {
    @get:Rule val folder = TemporaryFolder()
    private val file get() = File(folder.root, "pending.json")
    private val crash = IllegalStateException("private-session", IllegalArgumentException("private-game"))

    @Test
    fun `a pending crash keeps locations and causes without messages or paths`() {
        crash.stackTrace = arrayOf(StackTraceElement("eu.emufii.Test", "load", "private-path", 18))
        val event = pendingCrash(crash, 34)
        val errors = event.getJSONObject("exception").getJSONArray("values")
        assertEquals("IllegalArgumentException", errors.getJSONObject(0).getString("type"))
        val outer = errors.getJSONObject(1)
        assertFalse(outer.getJSONObject("mechanism").getBoolean("handled"))
        val frame = outer.getJSONObject("stacktrace").getJSONArray("frames").getJSONObject(0)
        assertEquals("load", frame.getString("function"))
        assertEquals(18, frame.getInt("lineno"))
        assertFalse(event.toString().contains("private-"))
    }

    @Test
    fun `only the latest crash can be offered and retries keep its id`() {
        val pending = PendingReport(file, "beta")
        assertNull(pending.read())
        pending.save("first", pendingCrash(crash, 34))
        val second = pendingCrash(crash, 34)
        pending.save("second", second)
        pending.discard("first")
        repeat(2) {
            val saved = PendingReport(file, "beta").read()!!.getJSONObject("event")
            assertEquals(second.getString("event_id"), saved.getString("event_id"))
        }
        pending.discard("second")
        assertNull(pending.read())
    }

    @Test
    fun `declined damaged and other project reports are not offered again`() {
        val pending = PendingReport(file, "beta")
        pending.save("first", pendingCrash(crash, 34))
        pending.discard()
        assertNull(pending.read())
        file.writeText("{")
        assertNull(pending.read())
        pending.save("second", pendingCrash(crash, 34))
        assertNull(PendingReport(file, "prod").read())
        assertFalse(file.exists())
    }

    @Test
    fun `automatic delivery requires consent at the time of the crash and at restart`() {
        val pending = PendingReport(file, "beta")
        val event = pendingCrash(crash, 34)
        for (automatic in listOf(false, true)) {
            pending.save("latest", event, automatic)
            assertNull(pending.forDelivery(!automatic))
            assertEquals("latest", pending.forDelivery(automatic)!!.getString("log"))
        }
    }

    @Test
    fun `manual reports include the description and only the selected screenshot`() {
        val id = reportId()
        val description = "Game closes\n" + "x".repeat(300)
        val report = issueReport(id, description, 34, null)
        assertEquals(description, report.getJSONObject("extra").getString("description"))
        assertFalse(report.getJSONObject("extra").has("screenshot_base64"))
        assertFalse(report.has("exception"))
        assertTrue(runCatching { issueReport(id, "  ", 34, null) }.isFailure)
        val image = issueReport(id, description, 34, "image")
        assertEquals("image", image.getJSONObject("extra").getString("screenshot_base64"))
    }
}
