package eu.emufii.app.ui.screens.library

import eu.emufii.app.library.Console
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTabTest {
    @Test
    fun aPileOpensThroughTheTabThatAlreadyShowsIt() {
        assertEquals(LibraryTab.Favorites, LibraryTab.of(PileId.Favorites))
        assertEquals(LibraryTab(Console.WII), LibraryTab.of(PileId.OfConsole(Console.WII)))
    }

    @Test
    fun everyPileComesBackFromItsTab() {
        val piles = listOf(PileId.Favorites, PileId.Online, PileId.OfConsole(Console.DS), PileId.Folder("a1b2c3d4"))
        for (pile in piles) assertEquals(pile, LibraryTab.of(pile).pile)
        assertNull(LibraryTab.All.pile)
    }

    @Test
    fun aShelvedPileKeepsItsOwnTokenAndStandsAfterTheStripsTabs() {
        val folder = LibraryTab.of(PileId.Folder("a1b2c3d4"))
        assertEquals(PileId.Folder("a1b2c3d4").token, folder.token)
        assertEquals(folder, LibraryTab.of(PileId.of(folder.token)!!))
        val order = listOf(Console.DS.name)
        assertTrue(Console.entries.all { LibraryTab(it).rankIn(order) < folder.rankIn(order) })
        assertTrue(LibraryTab.Favorites.rankIn(order) < folder.rankIn(order))
    }
}
