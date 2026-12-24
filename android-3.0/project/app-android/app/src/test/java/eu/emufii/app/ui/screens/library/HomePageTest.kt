package eu.emufii.app.ui.screens.library

import eu.emufii.app.library.Console
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomePageTest {
    private val spinesTight = BlockLook(size = 0.66f, spacing = -0.4f, spines = true, plate = false, names = false)

    private val page = HomePage(
        listOf(
            PageBlock.Piles("folders", listOf(PileId.Favorites, PileId.OfConsole(Console.DS), PileId.Online, PileId.Folder("a1b2c3d4"))),
            PageBlock.Shelf("recent-ds", PileId.OfConsole(Console.DS), recent = true, span = 2),
            PageBlock.Shelf("classics", PileId.Folder("a1b2c3d4"), span = 2, look = spinesTight),
            PageBlock.Shelf("everything"),
            PageBlock.Game("pinned", "NTR-ADAE", look = BlockLook(size = 1.5f)),
            PageBlock.Apps("medals", span = 3, look = BlockLook(names = false)),
        )
    )

    @Test fun aPageComesBackAsItWasStored() {
        assertEquals(page, HomePages.decode(HomePages.encode(page)))
        assertEquals(HomePage(emptyList()), HomePages.decode(HomePages.encode(HomePage(emptyList()))))
    }

    @Test fun nothingStoredIsNotAnEmptyPage() {
        assertNull(HomePages.decode(null))
        assertNull(HomePages.decode("not json"))
        assertNull(HomePages.decode("{}"))
    }

    @Test fun aBlockThisVersionCannotReadCostsItselfOnly() {
        val stored = """{"v":7,"blocks":[
            {"id":"a","kind":"hologram","span":2},
            {"id":"b","kind":"piles","piles":["DS","*nowhere","+a1b2c3d4","DS","NOT_A_CONSOLE"],"span":9},
            {"id":"b","kind":"shelf"},
            {"id":"c","kind":"shelf","source":"*nowhere"},
            {"id":"d","kind":"game"},
            {"id":"e","kind":"shelf","span":0,"look":{"size":40,"spacing":-3,"spines":true}},
            "f"
        ]}"""
        assertEquals(
            HomePage(
                listOf(
                    PageBlock.Piles("b", listOf(PileId.OfConsole(Console.DS), PileId.Folder("a1b2c3d4"))),
                    PageBlock.Shelf("e", span = 1, look = BlockLook(BlockLook.SIZE_MAX, BlockLook.SPACING_MIN, spines = true)),
                )
            ),
            HomePages.decode(stored),
        )
    }

    @Test fun aPileIsStoredByATokenThatNamesItAgain() {
        for (pile in listOf(PileId.Favorites, PileId.Online, PileId.OfConsole(Console.NES), PileId.Folder("a1b2c3d4"))) {
            assertEquals(pile, PileId.of(pile.token))
        }
        assertNull(PileId.of("+"))
        assertNull(PileId.of("*all"))
        assertNull(PileId.of(""))
    }

    @Test fun aPinnedGameIsFoundAgainInItsGroup() {
        val entries = listOf("zelda" to emptyList(), "mario-eu" to listOf("mario-eu", "mario-us"), "kirby" to emptyList<String>())
        fun find(key: String) = pinned(entries, key, { it.first }, { it.second })?.first
        assertEquals("zelda", find("zelda"))
        assertEquals("mario-eu", find("mario-us"))
        assertNull(find("metroid"))
        // Its own entry again once it left the group.
        assertEquals("mario-us", pinned(entries + ("mario-us" to emptyList()), "mario-us", { it.first }, { it.second })?.first)
    }

    @Test fun aBlockLeftOutGivesItsColumnsToTheNext() {
        fun shelf(id: String, span: Int) = PageBlock.Shelf(id, span = span)
        val page = HomePage(listOf(shelf("a", 2), shelf("b", 2), shelf("c", 2), shelf("d", 2)))
        assertEquals(listOf(listOf("a", "c"), listOf("d")), page.lines { it.id != "b" }.map { line -> line.map { it.id } })
        assertEquals(emptyList<List<PageBlock>>(), page.lines { false })
    }

    @Test fun blocksFillTheirLineUntilItsColumnsAreTaken() {
        fun shelf(id: String, span: Int) = PageBlock.Shelf(id, span = span)
        val lines = HomePage(listOf(shelf("a", 2), shelf("b", 1), shelf("c", 2), shelf("d", 4), shelf("e", 1), shelf("f", 9))).lines()
        assertEquals(listOf(listOf("a", "b"), listOf("c"), listOf("d"), listOf("e"), listOf("f")), lines.map { line -> line.map { it.id } })
        assertEquals(emptyList<List<PageBlock>>(), HomePage(emptyList()).lines())
        assertEquals(listOf(listOf("piles"), listOf("recent", "all"), listOf("online", "apps")), HomePage.Shipped.lines().map { line -> line.map { it.id } })
    }

    @Test fun thePagePlayersFindFirstComesBackAsItShips() {
        assertEquals(HomePage.Shipped, HomePages.decode(HomePages.encode(HomePage.Shipped)))
    }

    @Test fun aLookMovesByThePadsStepsAndStopsAtItsEnds() {
        assertEquals(110, BlockLook().sized(1).sizePercent)
        assertEquals(1.1f, BlockLook().sized(1).size, 0.0001f)
        assertEquals(70, BlockLook(size = 0.66f).sizePercent)
        assertEquals(60, BlockLook(size = 0.66f).sized(-1).sizePercent)
        assertEquals(BlockLook.SIZE_MAX, BlockLook().sized(99).size, 0.0001f)
        assertEquals(BlockLook.SIZE_MIN, BlockLook().sized(-99).size, 0.0001f)
        // The shipped spacing sits between two steps: the first press takes the nearest one as its start.
        assertEquals(10, BlockLook().spacingPercent)
        assertEquals(15, BlockLook().spaced(1).spacingPercent)
        assertEquals(-45, BlockLook(spacing = -0.4f).spaced(-1).spacingPercent)
        assertEquals(BlockLook.SPACING_MIN, BlockLook().spaced(-99).spacing, 0.0001f)
        assertEquals(BlockLook.SPACING_MAX, BlockLook().spaced(99).spacing, 0.0001f)
        assertEquals(0f, BlockLook().spaced(-99, overlap = false).spacing, 0.0001f)
        assertEquals(13, BlockLook.SIZES)
        assertEquals(listOf(0, 6, 12), listOf(BlockLook.SIZE_MIN, 1f, BlockLook.SIZE_MAX).map { BlockLook(size = it).sizeAt })
        assertEquals(BlockLook(spines = true, plate = false), BlockLook(spines = true, plate = false).sized(1).sized(-1))
    }

    @Test fun aBlockTakesANewLookWithoutTouchingTheOthers() {
        val looked = page.changed("classics") { it.looking(BlockLook(size = 0.5f)) }
        assertEquals(BlockLook(size = 0.5f), looked.blocks[2].look)
        assertEquals(page.blocks - page.blocks[2], looked.blocks - looked.blocks[2])
        assertEquals(page, page.changed("nowhere") { it.looking(BlockLook(size = 0.5f)) })
    }

    @Test fun casesOverlapByTheShareTheirSpacingGives() {
        assertEquals(112f, BlockLook(spacing = 0.12f).step(100f), 0.001f)
        assertEquals(100f, BlockLook(spacing = 0f).step(100f), 0.001f)
        assertEquals(60f, BlockLook(spacing = -0.4f).step(100f), 0.001f)
        assertEquals(15f, BlockLook(spacing = -5f).step(100f), 0.001f)
        assertEquals(BlockLook(), BlockLook(size = Float.NaN, spacing = Float.POSITIVE_INFINITY).fitted())
    }
}
