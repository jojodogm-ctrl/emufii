package eu.emufii.app.ui.screens.library

import eu.emufii.app.library.Console
import eu.emufii.app.ui.nav.NavDir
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
            PageBlock.App("browser", "org.example/.Main"),
            PageBlock.Shortcuts("ways", listOf("Friends", "Music"), span = 1),
            PageBlock.Picture("sprite", "game-1a2b", game = "NTR-ADAE", look = BlockLook(size = 0.8f, plate = false, names = false)),
            PageBlock.Picture("photo", "import-3c4d", span = 3),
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
            {"id":"g","kind":"app"},
            {"id":"h","kind":"picture","game":"NTR-ADAE"},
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

    @Test fun aDeletedFolderTakesTheBlocksThatStoodNothingElse() {
        val left = page.without(PileId.Folder("a1b2c3d4"))
        assertEquals(page.blocks.map { it.id } - "classics", left.blocks.map { it.id })
        assertEquals(PageBlock.Piles("folders", listOf(PileId.Favorites, PileId.OfConsole(Console.DS), PileId.Online)), left.blocks[0])
        assertEquals(page.blocks.drop(3), left.blocks.drop(2))
        // Not emptied: a block of folders that names none stands every one of them.
        assertEquals(HomePage(emptyList()), HomePage(listOf(PageBlock.Piles("alone", listOf(PileId.Online)))).without(PileId.Online))
    }

    @Test fun aKeyIsPutInOrTakenOutOfTheShortcuts() {
        val all = listOf("Sessions", "Friends", "Music")
        val every = PageBlock.Shortcuts("ways")
        val two = every.toggled("Sessions", all)
        assertEquals(listOf("Friends", "Music"), two.pages)
        assertEquals(every, two.toggled("Sessions", all))
        val one = two.toggled("Friends", all)
        assertEquals(listOf("Music"), one.pages)
        assertEquals(one, one.toggled("Music", all))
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

    private fun shelf(id: String, span: Int) = PageBlock.Shelf(id, span = span)

    private fun page(vararg blocks: Pair<String, Int>) = HomePage(blocks.map { (id, span) -> shelf(id, span) })

    private fun HomePage.told() = lines().joinToString(" | ") { line -> line.joinToString(" ") { it.id } }

    @Test fun aBlockLeftOutGivesItsColumnsToItsNeighboursOnly() {
        val page = page("a" to 3, "b" to 3, "c" to 3, "d" to 3, "e" to 6, "f" to 2)
        assertEquals(
            listOf(PageSlot(shelf("a", 3), 0, 0f, 6f), PageSlot(shelf("c", 3), 1, 0f, 3f), PageSlot(shelf("d", 3), 1, 3f, 3f), PageSlot(shelf("f", 2), 2, 0f, 2f)),
            page.slots { it.id != "b" && it.id != "e" },
        )
        assertEquals(emptyList<PageSlot>(), page.slots { false })
        assertEquals(emptyList<PageSlot>(), HomePage(emptyList()).slots())
    }

    @Test fun blocksFillTheirLineUntilItsColumnsAreTaken() {
        assertEquals("a b | c | d | e | f", page("a" to 3, "b" to 2, "c" to 3, "d" to 6, "e" to 1, "f" to 9).told())
        assertEquals(emptyList<List<PageBlock>>(), HomePage(emptyList()).lines())
        assertEquals("piles | recent all | online apps", HomePage.Shipped.told())
    }

    @Test fun aBlockGoesWhereTheArrowsPoint() {
        val page = page("top" to 6, "a" to 3, "b" to 3, "c" to 3, "d" to 3)
        assertEquals("top | b a | c d", page.moved("a", NavDir.Right)?.told())
        assertEquals("a | top | b c | d", page.moved("a", NavDir.Left)?.told())
        assertEquals("top | b c | a d", page.moved("a", NavDir.Down)?.told())
        assertEquals("top | a d | b c", page.moved("d", NavDir.Up)?.told())
        assertEquals("a b | top | c d", page.moved("top", NavDir.Down)?.told())
        assertNull(page.moved("top", NavDir.Up))
        assertNull(page.moved("top", NavDir.Left))
        assertNull(page.moved("d", NavDir.Down))
        assertNull(page.moved("d", NavDir.Right))
        assertNull(page.moved("nowhere", NavDir.Up))
    }

    @Test fun aBlockPastALineItWouldFitOnGoesToThatLine() {
        assertEquals("c a | b", page("a" to 1, "b" to 6, "c" to 1).moved("c", NavDir.Up)?.told())
        assertEquals("b | a", page("a" to 1, "b" to 6).moved("a", NavDir.Down)?.told())
    }

    @Test fun aNewBlockStandsBehindTheOneInHandAndAFullPageTakesNone() {
        val page = page("a" to 6, "b" to 6)
        assertEquals("a | n | b", page.plus(shelf("n", 6), after = "a")?.told())
        assertEquals("a | b | n", page.plus(shelf("n", 6))?.told())
        assertEquals("a | b | n", page.plus(shelf("n", 6), after = "gone")?.told())
        assertEquals("b", page.without("a").told())
        assertEquals("b | a", page.movedTo("a", "b")?.told())
        val full = HomePage(List(HomePage.BLOCKS_MAX) { shelf("block-$it", 6) })
        assertNull(full.plus(shelf("n", 6)))
        assertEquals(full, HomePages.decode(HomePages.encode(full)))
        assertEquals("block-3", HomePage(listOf(shelf("block-2", 1), shelf("a", 1))).newId())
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
