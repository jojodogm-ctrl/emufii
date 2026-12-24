package eu.emufii.app.ui.screens.library

import eu.emufii.app.compat.CompatEntry
import eu.emufii.app.compat.CompatRating
import eu.emufii.app.library.Console
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PilesTest {
    private fun stand(
        vararg lists: List<String>,
        depth: Int = 3,
        behind: (String) -> Boolean = { true },
        chosen: (Int) -> String? = { null },
    ) = standCases(lists.toList(), depth, { it }, behind, chosen)

    @Test fun eachListStandsItsFirstEntriesFrontFirst() {
        assertEquals(
            listOf(listOf("a", "b", "c"), listOf("x", "y")),
            stand(listOf("a", "b", "c", "d"), listOf("x", "y")),
        )
    }

    @Test fun anEntryOfTwoListsStandsForOneOnly() {
        val favorites = listOf("zelda", "mario")
        val console = listOf("mario", "zelda", "kirby", "metroid")
        // Every list has its front before any fills up behind it.
        assertEquals(listOf(listOf("zelda"), listOf("mario", "kirby", "metroid")), stand(favorites, console))
        assertEquals(listOf(listOf("mario", "kirby", "metroid"), listOf("zelda")), stand(console, favorites))
    }

    @Test fun aListLeftWithNoneTakesItsEntryFromOneThatCanStandAnother() {
        val console = listOf("mario", "kirby")
        assertEquals(listOf(listOf("kirby"), listOf("mario")), stand(console, listOf("mario")))
        // Through two lists: the first gives its entry to the second, which gives its own to the third.
        assertEquals(
            listOf(listOf("c"), listOf("a"), listOf("b")),
            stand(listOf("a", "c"), listOf("b", "a"), listOf("b"), depth = 1),
        )
    }

    @Test fun twoListsOfTheSameSingleEntryShareIt() {
        assertEquals(listOf(listOf("only"), listOf("only")), stand(listOf("only"), listOf("only")))
        // The first gives "a" to the list that has nothing else, and the last, left with none, shares "b".
        assertEquals(listOf(listOf("b"), listOf("a"), listOf("b")), stand(listOf("a", "b"), listOf("a"), listOf("b"), depth = 2))
    }

    @Test fun whatCannotStandBehindStillFronts() {
        val flat: (String) -> Boolean = { !it.startsWith("icon") }
        assertEquals(listOf(listOf("icon1")), stand(listOf("icon1", "case1", "case2"), behind = flat))
        assertEquals(listOf(listOf("case1", "case2")), stand(listOf("case1", "icon1", "case2"), behind = flat))
    }

    @Test fun depthOneKeepsTheFrontsOnly() {
        assertEquals(listOf(listOf("a"), listOf("b")), stand(listOf("a", "b"), listOf("a", "b"), depth = 1))
    }

    @Test fun anEmptyListStandsNothing() {
        assertEquals(listOf(emptyList(), listOf("a")), stand(emptyList(), listOf("a")))
    }

    @Test fun aChosenFrontStandsWhateverTheOthersHold() {
        val console = listOf("mario", "zelda", "kirby")
        val mine = listOf("kirby", "zelda", "mario")
        assertEquals(
            listOf(listOf("zelda", "kirby"), listOf("mario")),
            stand(console, mine, chosen = { if (it == 1) "mario" else null }),
        )
        // The only game of another list: that list shares it and the chosen front stays.
        assertEquals(
            listOf(listOf("mario"), listOf("mario", "kirby", "zelda")),
            stand(listOf("mario"), mine, chosen = { if (it == 1) "mario" else null }),
        )
    }

    @Test fun twoListsMayChooseTheSameFront() {
        assertEquals(
            listOf(listOf("b", "a"), listOf("b", "c")),
            stand(listOf("a", "b"), listOf("b", "c"), chosen = { "b" }),
        )
    }

    @Test fun aChosenFrontTheListNoLongerHoldsIsForgotten() {
        assertEquals(listOf(listOf("a", "b")), stand(listOf("a", "b"), chosen = { "gone" }))
    }

    private val shelf = listOf(PileId.Favorites, PileId.OfConsole(Console.DS), PileId.Folder("f1"))
    private val piles = shelf.map { Pile(it, 1, emptyList()) }

    @Test fun theBumpersGoRoundTheShelf() {
        assertEquals(PileId.Folder("f1"), neighbourPile(piles, PileId.OfConsole(Console.DS), 1))
        assertEquals(PileId.Favorites, neighbourPile(piles, PileId.Folder("f1"), 1))
        assertEquals(PileId.Folder("f1"), neighbourPile(piles, PileId.Favorites, -1))
        assertEquals(PileId.Favorites, neighbourPile(piles, PileId.Online, 1))
        assertNull(neighbourPile(piles.take(1), PileId.Favorites, 1))
    }

    @Test fun onlyAFolderOfThePlayersStandsWithNoGame() {
        val stood = shelfPiles(shelf.map { PileGames(it, emptyList()) })
        assertEquals(listOf(Pile(PileId.Folder("f1"), 0, emptyList())), stood)
        assertNull(stood.single().front)
    }

    private fun listed(rating: CompatRating, online: CompatRating? = null, wireless: CompatRating? = null) =
        CompatEntry("game", rating, keys = emptyList(), online = online, wireless = wireless)

    @Test fun theOnlinePileHoldsWhatTheCatalogueHasSeenPlayed() {
        assertTrue(listedOnline(listed(CompatRating.PERFECT), served = true))
        assertTrue(listedOnline(listed(CompatRating.PARTIAL), served = true))
        assertFalse(listedOnline(listed(CompatRating.UNTESTED), served = true))
        assertFalse(listedOnline(listed(CompatRating.UNTESTED, online = CompatRating.UNTESTED), served = true))
        assertFalse(listedOnline(listed(CompatRating.BROKEN), served = true))
    }

    @Test fun aGamesServersCountOnlyWhenThisBuildReachesThem() {
        assertTrue(listedOnline(listed(CompatRating.UNTESTED, online = CompatRating.PERFECT), served = true))
        assertFalse(listedOnline(listed(CompatRating.BROKEN, online = CompatRating.PERFECT), served = true))
        assertFalse(listedOnline(listed(CompatRating.PERFECT, online = CompatRating.PERFECT), served = false))
        assertTrue(listedOnline(listed(CompatRating.BROKEN, online = CompatRating.PERFECT, wireless = CompatRating.PARTIAL), served = false))
    }

    @Test fun aTabOpensItsPileAndAllGamesNone() {
        assertEquals(PileId.Favorites, LibraryTab.Favorites.pile)
        assertEquals(PileId.OfConsole(Console.NES), LibraryTab(Console.NES).pile)
        assertNull(LibraryTab.All.pile)
    }

    @Test fun theGamesPlayedLastComeMostRecentFirst() {
        val played = mapOf("old" to 10L, "new" to 30L, "mid" to 20L, "never" to 0L, "tie" to 20L)
        val games = listOf("never", "old", "mid", "tie", "new")
        assertEquals(listOf("new", "mid", "tie"), lastPlayed(games, 3) { played.getValue(it) })
        assertEquals(listOf("new", "mid", "tie", "old"), lastPlayed(games, 12) { played.getValue(it) })
        assertEquals(emptyList<String>(), lastPlayed(games, 0) { played.getValue(it) })
        assertEquals(emptyList<String>(), lastPlayed(listOf("never"), 4) { 0L })
    }

    @Test fun theHomeRowOpensOnTheGamesPlayedLastThenKeepsItsOrder() {
        val played = mapOf("a" to 0L, "b" to 30L, "c" to 0L, "d" to 50L, "e" to 40L)
        val games = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("d", "e", "a", "b", "c"), homeRow(games, 2) { played.getValue(it) })
        assertEquals(listOf("d", "e", "b", "a", "c"), homeRow(games, 8) { played.getValue(it) })
        assertEquals(games, homeRow(games, 0) { played.getValue(it) })
        assertEquals(games, homeRow(games, 4) { 0L })
    }

    @Test fun twoEntriesThatLookAlikeBothStayInTheHomeRow() {
        assertEquals(listOf("x", "x", "y"), homeRow(listOf("x", "x", "y"), 1) { 5L })
        assertEquals(listOf("y", "x", "x"), homeRow(listOf("x", "x", "y"), 1) { if (it == "y") 9L else 5L })
    }

    @Test fun anAppStandsAtItsTimeAmongTheGamesPlayedLast() {
        val at = mapOf("a" to 50L, "b" to 40L, "c" to 30L, "never" to 0L, "web" to 45L, "chat" to 60L, "older" to 10L, "same" to 40L)
        val row = listOf("a", "b", "c", "never")
        fun with(opening: Int, vararg apps: String) = amongLastPlayed(row, opening, apps.toList()) { at.getValue(it) }
        assertEquals(listOf("a", "web", "b", "c", "never"), with(3, "web"))
        assertEquals(listOf("chat", "a", "web", "b", "c", "never"), with(3, "web", "chat"))
        assertEquals(listOf("a", "b", "same", "c", "never"), with(3, "same"))
        assertEquals(row, with(3, "older"))
        assertEquals(row, with(1, "web"))
        assertEquals(row, with(0, "web", "chat"))
        assertEquals(row, with(3))
    }

    @Test fun theGamesKeepTheirOrderAroundTheApps() {
        val at = mapOf("x" to 5L, "y" to 5L, "z" to 0L, "app" to 9L)
        assertEquals(listOf("app", "x", "y", "z"), amongLastPlayed(listOf("x", "y", "z"), 2, listOf("app")) { at.getValue(it) })
        assertEquals(emptyList<String>(), amongLastPlayed(emptyList(), 0, listOf("app")) { at.getValue(it) })
    }

    @Test fun theWayBackLandsOnThePileLeft() {
        assertEquals(2, pileOf(piles, PileId.Folder("f1")))
        assertEquals(0, pileOf(piles, PileId.Online))
    }
}
