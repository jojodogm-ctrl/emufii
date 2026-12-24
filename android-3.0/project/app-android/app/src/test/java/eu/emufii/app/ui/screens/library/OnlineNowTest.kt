package eu.emufii.app.ui.screens.library

import eu.emufii.app.network.OpenSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineNowTest {
    private fun room(code: String, title: String?, players: Int) =
        OpenSession(code, title, romTitleId = null, hostName = null, players = players, ready = true, ageSeconds = 0)

    private fun busiest(vararg rooms: OpenSession) = busiest(rooms.toList()) { room -> room.romTitle?.takeIf { it != "Not mine" } }

    @Test fun roomsOfOneGameAddUp() {
        assertEquals("Tetris" to 5, busiest(room("A", "Karts", 4), room("B", "Tetris", 2), room("C", "Tetris", 3)))
    }

    @Test fun aGameThePlayerDoesNotOwnIsLeftOut() {
        assertEquals("Karts" to 1, busiest(room("A", "Not mine", 8), room("B", null, 6), room("C", "Karts", 1)))
    }

    @Test fun betweenEqualsTheFirstListedStays() {
        assertEquals("Karts" to 2, busiest(room("A", "Karts", 2), room("B", "Tetris", 2)))
    }

    @Test fun anEmptyRoomSaysNothing() {
        assertNull(busiest())
        assertNull(busiest(room("A", "Tetris", 0)))
    }
}
