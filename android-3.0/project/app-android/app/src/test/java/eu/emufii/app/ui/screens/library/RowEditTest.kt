package eu.emufii.app.ui.screens.library

import eu.emufii.app.settings.SettingsStore
import eu.emufii.app.ui.nav.NavDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RowEditTest {
    private class Measures(override var places: Int = 2, override var size: Int = 100) : RowMeasures

    private val measures = Measures()
    private val stored = ArrayList<String>()
    private val edit = RowEdit<String>(measures) { row, opening, at -> stored += "${row.joinToString("")} $opening $at" }
    private val shown = listOf("a", "b", "c", "d", "e")

    private fun press(dir: NavDir, at: Int, home: Boolean = true): Boolean {
        val held = edit.step(dir, home, shown.size, at)
        if (!held) edit.carry(at + if (dir == NavDir.Left) -1 else 1)
        return held
    }

    @Test fun aCaseIsStoredWhereItIsSetDown() {
        edit.start()
        edit.grab(Hold.Move, shown, opening = 0, at = 1)
        assertFalse(press(NavDir.Right, 1))
        assertFalse(press(NavDir.Right, 2))
        assertEquals("acdbe", edit.row?.joinToString(""))
        assertEquals(emptyList<String>(), stored)
        edit.drop()
        assertEquals(listOf("acdbe 0 3"), stored)
        assertNull(edit.hold)
        assertTrue(edit.on)
        // Shown so until the library shows it itself.
        assertEquals("acdbe", edit.row?.joinToString(""))
        edit.settled()
        assertNull(edit.row)
    }

    @Test fun itStaysAmongTheOnesItCameFrom() {
        edit.start()
        edit.grab(Hold.Move, shown, opening = 2, at = 1)
        assertTrue(press(NavDir.Right, 1))
        assertTrue(press(NavDir.Up, 1))
        edit.carry(4)
        assertNull(edit.row)
        edit.back()
        edit.grab(Hold.Move, shown, opening = 2, at = 2)
        assertTrue(press(NavDir.Left, 2))
        edit.carry(0)
        assertNull(edit.row)
        edit.carry(9)
        assertEquals("abdec", edit.row?.joinToString(""))
    }

    @Test fun givenUpItGoesBackWhereItWas() {
        edit.start()
        edit.grab(Hold.Move, shown, opening = 0, at = 0)
        edit.carry(3)
        edit.back()
        assertNull(edit.row)
        assertNull(edit.hold)
        assertTrue(edit.on)
        edit.back()
        assertFalse(edit.on)
        assertEquals(emptyList<String>(), stored)
    }

    @Test fun setDownWhereItWasNothingChanges() {
        edit.start()
        edit.grab(Hold.Move, shown, opening = 0, at = 0)
        edit.carry(2)
        edit.carry(0)
        edit.drop()
        assertNull(edit.row)
        assertEquals(emptyList<String>(), stored)
    }

    @Test fun oneGameToMoveClosesTheEditorOnceSetDown() {
        edit.moveOne(shown, opening = 0, at = 1)
        assertEquals(Hold.Move, edit.hold)
        edit.carry(0)
        edit.drop()
        assertFalse(edit.on)
        assertEquals(listOf("bacde 0 0"), stored)
        assertEquals("bacde", edit.row?.joinToString(""))
        edit.moveOne(shown, opening = 0, at = 1)
        edit.back()
        assertFalse(edit.on)
        assertNull(edit.row)
    }

    @Test fun theArrowsTurnThePlacesAndTheSizeAndBPutsThemBack() {
        edit.start()
        edit.grab(Hold.Size, shown, opening = 2, at = 0)
        assertTrue(press(NavDir.Right, 1))
        assertTrue(press(NavDir.Up, 1))
        assertEquals(3 to 110, measures.places to measures.size)
        edit.back()
        assertEquals(2 to 100, measures.places to measures.size)
        edit.grab(Hold.Size, shown, opening = 2, at = 0)
        repeat(40) { press(NavDir.Right, 1); press(NavDir.Down, 1) }
        edit.drop()
        assertEquals(SettingsStore.RECENT_FIRST_MAX to SettingsStore.ROW_SIZES.first(), measures.places to measures.size)
    }

    @Test fun aPilesRowHasNoPlacesToTurn() {
        edit.start()
        edit.grab(Hold.Size, shown, opening = 0, at = 0)
        assertTrue(press(NavDir.Right, 1, home = false))
        assertEquals(2, measures.places)
    }

    @Test fun browsingStopsAtTheRowsEnds() {
        edit.start()
        assertTrue(edit.step(NavDir.Left, true, shown.size, 0))
        assertFalse(edit.step(NavDir.Right, true, shown.size, 0))
        assertTrue(edit.step(NavDir.Down, true, shown.size, 0))
        assertTrue(edit.step(NavDir.Right, true, shown.size, shown.size))
    }

    @Test fun aPanelClosesOneAtATime() {
        edit.start()
        edit.open(RowPanel.Look)
        edit.open(RowPanel.Rest)
        edit.grab(Hold.Move, shown, opening = 0, at = 0)
        assertNull(edit.hold)
        assertNull(edit.left)
        edit.back()
        assertEquals(RowPanel.Look, edit.panel)
        assertEquals(RowPanel.Rest, edit.left)
        edit.back()
        assertNull(edit.panel)
        assertTrue(edit.on)
    }
}
