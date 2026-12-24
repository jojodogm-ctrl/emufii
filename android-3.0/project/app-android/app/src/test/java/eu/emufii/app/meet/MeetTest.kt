package eu.emufii.app.meet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class MeetTest {
    private val id = "a951f23e71f95316d42e"

    @Test fun matchByPlatformAndSessionIdBeforeDisplayName() {
        val game = JSONObject().put("platform", "ds").put("title", "Test Run").put("titleId", "DEMO")
        assertTrue(matchesGame("ds", "demo", "Local name", game))
        assertFalse(matchesGame("psp", "DEMO", "Test Run", game))
        assertFalse(matchesGame("ds", "OTHER", "Test Run", game))
        game.remove("titleId")
        assertTrue(matchesGame("ds", null, "TEST RUN", game))
        assertFalse(matchesGame("ds", "OTHER", "Test Run", game))
    }

    @Test fun linksSelectBoardItemsWithoutAcceptingRoomCodes() {
        val event = JSONObject().put("event", id)
        val path = noticePath(event).split("/")
        assertEquals(MeetTarget(type = "ticket", ref = id), meetTarget("emufii-test", "meet", path))
        assertEquals("room/$id", noticePath(event.put("room", id)))
        assertEquals(MeetTarget(type = "room", ref = id), meetTarget("emufii-test", "meet", listOf("room", id)))
        assertEquals("slots/all", noticePath(JSONObject().put("pair", JSONArray())))
        assertEquals(MeetTarget(type = "ticket", ref = id), meetTarget("emufii", "meet", path))
        assertNull(meetTarget("https", "meet", path))
        assertNull(meetTarget(null, null, emptyList()))
        assertNull(meetTarget("emufii-test", "other", path))
        assertNull(meetTarget("emufii-test", "meet", listOf("room", "ABC-123")))
        assertNull(meetTarget("emufii-test", "meet", listOf("join", id)))
    }

    @Test fun foregroundAndBackgroundCannotRepeatNotices() {
        val live = JSONObject().put("key", "live:$id")
        val plan = JSONObject().put("key", "planned:$id")
        assertEquals(listOf(live), pendingNotices(listOf(plan, live, live), setOf("planned:$id")))
        assertTrue(pendingNotices(listOf(live), setOf("live:$id")).isEmpty())
    }

    @Test fun scheduledTicketsExcludeOpenRoomsAndOnlyExposeCounts() {
        val game = JSONObject().put("platform", "ds").put("title", "Test Run").put("titleId", "DEMO")
        val upcoming = JSONObject().put("game", game).put("id", id).put("host", "Robin")
            .put("start", 12000).put("size", 4).put("going", JSONArray().put("Robin").put("Sam"))
            .put("interested", JSONArray().put("Iris"))
        val open = JSONObject(upcoming.toString()).put("id", "b951f23e71f95316d42e").put("opening", true)
        upcoming.put("opening", false)
        val data = JSONObject().put("events", JSONArray().put(open).put(upcoming))
        assertEquals(listOf(MeetEvent(id, "ds", "DEMO", "Test Run", "Robin", 12000L, 4, 2, 1)), scheduledEvents(data))
        upcoming.put("mine", true).put("answer", "going")
        assertEquals(listOf(MeetEvent(id, "ds", "DEMO", "Test Run", "Robin", 12000L, 4, 2, 1, true, "going")), scheduledEvents(data))
        assertTrue(scheduledEvents(JSONObject()).isEmpty())
    }

    @Test fun seatsFollowWhatThePlatformCanHost() {
        assertEquals(8, meetSeats("ds"))
        assertEquals(8, meetSeats("psp"))
        assertEquals(4, meetSeats("gamecube"))
        assertEquals(4, meetSeats("n64"))
    }

    @Test fun eveningDefaultFollowsLocalTimeAcrossClockChanges() {
        val today = ZonedDateTime.parse("2026-03-28T20:45:13+01:00[Europe/Paris]")
        val tonight = ZonedDateTime.parse("2026-03-28T21:00:00+01:00[Europe/Paris]")
        val tomorrow = ZonedDateTime.parse("2026-03-29T21:00:00+02:00[Europe/Paris]")
        assertEquals(tonight, nextMeetEvening(today))
        assertEquals(tomorrow, nextMeetEvening(tonight))
        assertEquals(tomorrow, nextMeetEvening(tonight.plusHours(1)))
    }

    @Test fun timeAdjustmentCrossesMidnightAndSkipsMissingLocalTimes() {
        val now = ZonedDateTime.parse("2026-03-28T13:00:00+01:00[Europe/Paris]")
        val late = now.withHour(23).withMinute(45)
        val midnight = late.plusDays(1).withHour(0).withMinute(0)
        assertEquals(midnight, stepMeetTime(late, 1, now))
        assertEquals(late, stepMeetTime(midnight, -1, now))
        assertEquals(midnight.withHour(3), stepMeetTime(midnight.withHour(1).withMinute(45), 1, now))
        val first = now.withHour(0)
        assertEquals(first, stepMeetTime(first, -1, now))
        val last = late.plusDays(90)
        assertEquals(last, stepMeetTime(last, 1, now))
    }

    @Test fun cannotPublishPastTimesOrMoreThanNinetyDaysAhead() {
        val now = 123456L
        val last = now + 90 * 86_400_000L
        assertFalse(validMeetTime(now - 1, now))
        assertFalse(validMeetTime(now, now))
        assertTrue(validMeetTime(now + 1, now))
        assertTrue(validMeetTime(last, now))
        assertFalse(validMeetTime(last + 1, now))
    }

    @Test fun publicationPicksMyFirstOccurrenceAtTheRequestedTime() {
        fun event(ref: String, start: Long, mine: Boolean) = JSONObject()
            .put("id", ref).put("start", start).put("mine", mine)
        val data = JSONObject().put("events", JSONArray()
            .put(event("guest", 12000L, false)).put(event("later", 24000L, true))
            .put(event(id, 12000L, true)))
        assertEquals(id, data.publishedEvent(12000L))
        assertNull(data.publishedEvent(15000L))
    }

    @Test fun earliestFutureReminderOnlyForParticipatingPlayers() {
        val entries = JSONArray()
        fun entry(start: Long, answer: String) {
            entries.put(JSONObject().put("start", start).put("answer", answer))
        }
        entry(1_000_000L, "going")
        entry(1_900_000L, "hide")
        entry(4_000_000L, "going")
        entry(3_000_000L, "interested")
        assertEquals(1_200_000L, nextReminder(JSONObject().put("events", entries).put("now", 10_000L)))
    }
}
