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
    @Test fun roomSetupDelaysTheFadeButNeverExtendsTheWatchdog() {
        val mask = LaunchMaskTiming(1, 0)
        assertTrue(mask.starting(1, 0))
        assertTrue(mask.launched(1, 10))
        assertFalse(mask.frame(1, 3_000, joining = true)!!.finished)
        assertFalse(mask.frame(1, 3_050)!!.finished)
        assertTrue(mask.frame(1, 4_000)!!.finished)

        val stuck = LaunchMaskTiming(2, 0)
        assertTrue(stuck.starting(2, 0))
        assertTrue(stuck.launched(2, 10))
        assertTrue(stuck.frame(2, LaunchMaskTiming.WATCHDOG_MILLIS, joining = true)!!.finished)
    }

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
