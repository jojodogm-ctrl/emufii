package eu.emufii.app.handoff

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchMaskTest {
    private class Ticket(val waitForFrame: suspend () -> Boolean) : LaunchMaskTicket {
        override val displayId = 0
        var closed = false
        override suspend fun awaitVisible() = waitForFrame()
        override fun starting(packageName: String) = !closed
        override fun close() { closed = true }
    }

    @Test fun missingServiceOrRejectedWindowLeavesTheLaunchUnmasked() = runBlocking {
        assertNull(visibleLaunchMask { null })
        assertNull(visibleLaunchMask { throw SecurityException() })
    }

    @Test fun timeoutClosesTheOverlayBeforeFallingBack() = runBlocking {
        val ticket = Ticket { false }
        assertNull(visibleLaunchMask { ticket })
        assertTrue(ticket.closed)
    }

    @Test fun cancelledLaunchNeverFallsBack() {
        val ticket = Ticket { throw CancellationException() }
        assertThrows(CancellationException::class.java) { runBlocking { visibleLaunchMask { ticket } } }
        assertTrue(ticket.closed)
    }

    @Test fun visibleOverlaySurvivesUntilHandoff() = runBlocking {
        val ticket = Ticket { true }
        assertSame(ticket, visibleLaunchMask { ticket })
        assertFalse(ticket.closed)
    }

    @Test fun onlyADisabledServiceCanPromptAndNormalLaunchIsRemembered() {
        val disabled = LaunchServiceState(enabled = false, connected = false)
        assertFalse(disabled.ready)
        assertTrue(disabled.shouldPrompt(normalLaunchChosen = false))
        assertFalse(disabled.shouldPrompt(normalLaunchChosen = true))

        val disconnected = LaunchServiceState(enabled = true, connected = false)
        assertFalse(disconnected.ready)
        assertFalse(disconnected.shouldPrompt(normalLaunchChosen = false))

        val connected = LaunchServiceState(enabled = true, connected = true)
        assertTrue(connected.ready)
        assertFalse(connected.shouldPrompt(normalLaunchChosen = true))
    }
}
