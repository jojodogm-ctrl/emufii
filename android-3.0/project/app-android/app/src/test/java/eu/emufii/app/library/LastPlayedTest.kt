package eu.emufii.app.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LastPlayedTest {
    private val opened = mapOf("old" to 10L, "new" to 30L, "mid" to 20L, "never" to 0L, "tie" to 20L)

    private fun LastPlayedHand.over(at: Map<String, Long>) = sorted(at.keys.toList(), { it }) { at.getValue(it) }

    @Test fun theLastOneOpenedComesFirst() {
        assertEquals(listOf("new", "mid", "tie", "old"), LastPlayedHand().over(opened))
        assertFalse(LastPlayedHand().touched)
    }

    @Test fun placedByHandTheyStayPutAndOneOpenedSinceComesFirst() {
        val hand = LastPlayedHand(places = listOf("old", "new"), placedAt = 50L)
        assertEquals(listOf("old", "new", "mid", "tie"), hand.over(opened))
        assertEquals(listOf("mid", "old", "new", "tie"), hand.over(opened + ("mid" to 60L)))
        assertEquals(listOf("new", "mid", "old", "tie"), hand.over(opened + ("mid" to 60L) + ("new" to 70L)))
        assertTrue(hand.placed("new", 30L))
        assertFalse(hand.placed("new", 70L))
        assertFalse(hand.placed("mid", 20L))
    }

    @Test fun sentOffItComesBackOnceItIsOpenedAgain() {
        val hand = LastPlayedHand(gone = mapOf("new" to 30L))
        assertEquals(listOf("mid", "tie", "old"), hand.over(opened))
        assertEquals(listOf("new", "mid", "tie", "old"), hand.over(opened + ("new" to 31L)))
        assertTrue(hand.touched)
    }

    @Test fun aGamesOtherCopyTakesItsPlace() {
        val hand = LastPlayedHand(places = listOf("a", "b"), placedAt = 5L, gone = mapOf("c" to 3L))
        assertEquals(listOf("a", "a2", "b"), hand.adopting("a", "a2").places)
        assertEquals(listOf("a", "b"), hand.adopting("a", "b").places)
        assertEquals(mapOf("c" to 3L, "c2" to 3L), hand.adopting("c", "c2").gone)
        assertEquals(hand, hand.adopting("x", "y"))
    }

    @Test fun aGameSetDownTakesItsPlaceInThePlayersOrder() {
        val shown = listOf("a", "b", "c", "d")
        assertEquals(listOf("a", "c", "b", "d"), placedOrder(shown, emptyList(), "b", after = "c", before = "d"))
        assertEquals(listOf("d", "a", "b", "c"), placedOrder(shown, emptyList(), "d", after = null, before = "a"))
        assertEquals(listOf("b", "c", "d", "a"), placedOrder(shown, emptyList(), "a", after = "d", before = null))
        // The ones the filters hide keep their place in the order, after those on show.
        assertEquals(listOf("b", "a", "c", "d", "hidden"), placedOrder(shown, listOf("hidden", "c", "a"), "a", after = "b", before = "c"))
    }
}
