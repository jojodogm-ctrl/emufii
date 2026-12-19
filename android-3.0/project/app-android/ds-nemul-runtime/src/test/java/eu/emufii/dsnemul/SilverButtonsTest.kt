package eu.emufii.dsnemul

import org.junit.Assert.*
import org.junit.Test

class SilverButtonsTest {
    @Test fun releasingTouchKeepsPhysicalButtonsAndOtherFingers() {
        val buttons = SilverButtons()
        assertTrue(buttons.touch(1, true))
        assertTrue(buttons.touch(2, true))
        assertFalse(buttons.key(1, true))
        assertFalse(buttons.touch(1, false))
        assertEquals(3, buttons.mask)
        assertTrue(buttons.key(1, false))
        assertEquals(2, buttons.mask)
        assertTrue(buttons.touch(2, false))
        assertEquals(0, buttons.mask)
    }

    @Test fun aNeutralStickDoesNotReleaseOtherDirections() {
        val buttons = SilverButtons()
        buttons.touch(PadAxes.RIGHT, true)
        buttons.key(PadAxes.UP, true)
        buttons.axes(PadAxes.UP or PadAxes.LEFT)
        assertTrue(buttons.axes(0))
        assertEquals(PadAxes.RIGHT or PadAxes.UP, buttons.mask)
        buttons.axes(PadAxes.DOWN)
        buttons.clear()
        assertEquals(0, buttons.mask)
        assertTrue(buttons.touch(1, true))
        assertEquals(1, buttons.mask)
    }
}
