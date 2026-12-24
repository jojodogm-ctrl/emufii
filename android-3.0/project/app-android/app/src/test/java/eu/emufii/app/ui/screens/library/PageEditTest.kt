package eu.emufii.app.ui.screens.library

import eu.emufii.app.ui.nav.NavDir
import eu.emufii.app.ui.nav.NavKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageEditTest {
    private val page = HomePage(listOf("a", "b", "c").map { PageBlock.Shelf(it, span = 3) })
    private val stored = ArrayList<HomePage>()
    private val edit = PageEdit { stored += it }

    private fun ids() = edit.page?.blocks?.map { it.id }

    @Test fun aBlockIsStoredWhereItIsSetDown() {
        edit.start(page)
        edit.over("a", true)
        assertFalse(edit.step(NavDir.Right))
        edit.activate()
        assertTrue(edit.step(NavDir.Right))
        assertTrue(edit.step(NavDir.Up))
        assertEquals(listOf("b", "a", "c"), ids())
        assertEquals(emptyList<HomePage>(), stored)
        edit.activate()
        assertEquals(listOf(edit.page), stored)
        assertNull(edit.hold)
        assertEquals("a", edit.at)
    }

    @Test fun aHeldBlockGivenUpGoesBackWhereItWas() {
        edit.start(page)
        edit.over("c", true)
        edit.press(NavKey.X)
        edit.step(NavDir.Right)
        edit.step(NavDir.Up)
        assertEquals(4, edit.block?.span)
        assertEquals(110, edit.block?.look?.sizePercent)
        edit.back()
        assertEquals(page, edit.page)
        assertTrue(edit.on)
        edit.back()
        assertFalse(edit.on)
        assertEquals(emptyList<HomePage>(), stored)
    }

    @Test fun setDownWhereItWasABlockChangesNothing() {
        edit.start(page)
        edit.over("a", true)
        edit.activate()
        edit.step(NavDir.Right)
        edit.step(NavDir.Left)
        edit.activate()
        assertEquals(emptyList<HomePage>(), stored)
    }

    @Test fun aBlockIsAskedAboutBeforeItGoes() {
        edit.start(page)
        edit.press(NavKey.Select)
        assertFalse(edit.parting)
        edit.over("b", true)
        edit.press(NavKey.Select)
        assertTrue(edit.parting)
        edit.over("b", false)
        edit.over("c", true)
        assertFalse(edit.parting)
        edit.press(NavKey.Select)
        edit.press(NavKey.Select)
        assertEquals(listOf("a", "b"), ids())
        assertEquals("b", edit.at)
        repeat(4) { edit.press(NavKey.Select) }
        assertEquals(emptyList<String>(), ids())
        assertNull(edit.at)
    }

    @Test fun aNewBlockComesInHandAndItsPanelsClose() {
        edit.start(page)
        edit.over("a", true)
        edit.press(NavKey.Y)
        edit.open(PagePanel.Shows(BlockKind.App, fresh = true))
        edit.over("a", false)
        assertEquals("a", edit.at)
        assertTrue(edit.add { PageBlock.Apps(it) })
        assertNull(edit.panel)
        assertEquals("a", ids()?.first())
        assertEquals(edit.at, ids()?.get(1))
    }

    @Test fun backLeavesThePanelsOneByOneThenTheArranging() {
        edit.start(page)
        edit.over("a", true)
        edit.press(NavKey.R3)
        edit.open(PagePanel.Shows(BlockKind.Shelf, fresh = false))
        edit.press(NavKey.X)
        assertNull(edit.hold)
        edit.show { PageBlock.Shelf(it.id, PileId.Online, span = it.span, look = it.look) }
        assertEquals(PagePanel.Look, edit.panel)
        assertEquals(PileId.Online, (stored.single().blocks[0] as PageBlock.Shelf).source)
        edit.back()
        assertTrue(edit.on)
        edit.back()
        assertFalse(edit.on)
    }

    @Test fun aFingerSendsAMovedBlockToThePlaceItTouches() {
        edit.start(page)
        edit.touch("a")
        edit.grab(Hold.Move)
        edit.touch("c")
        assertEquals(listOf("b", "c", "a"), ids())
        assertNull(edit.hold)
        assertEquals("a", edit.at)
        assertEquals(1, stored.size)
        edit.touch(null)
        assertNull(edit.at)
    }
}
