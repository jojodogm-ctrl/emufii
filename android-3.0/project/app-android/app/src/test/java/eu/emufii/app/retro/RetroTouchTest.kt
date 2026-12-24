package eu.emufii.app.retro

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import eu.emufii.app.ds.DsTouchLayout
import eu.emufii.app.ds.TouchControl
import eu.emufii.app.ds.TouchControl.*
import eu.emufii.app.ds.stickPosition
import eu.emufii.app.ds.touchPad
import eu.emufii.app.ds.viewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RetroTouchTest {
    private fun checkPad(system: RetroSystem, vararg buttons: Pair<TouchControl, Int>) {
        val expected = buttons.toMap()
        assertEquals(expected.keys, requireNotNull(system.console.touchPad).buttons.toSet())
        val bits = expected + mapOf(Up to 4, Down to 5, Left to 6, Right to 7)
        for (key in TouchControl.entries) {
            assertEquals("$system $key", bits[key]?.let { 1 shl it } ?: 0, system.touchMask(key))
        }
    }

    @Test fun nintendoButtonsMatchTheCoreInputMaps() {
        checkPad(RetroSystem.NES, A to 0, B to 1, Select to 2, Start to 3)
        checkPad(RetroSystem.SNES, B to 0, Y to 1, Select to 2, Start to 3, A to 8, X to 9, L to 10, R to 11)
        checkPad(RetroSystem.N64, A to 0, B to 1, Z to 2, Start to 3, L to 8, R to 9,
            CUp to 10, CDown to 11, CLeft to 12, CRight to 13)
    }

    @Test fun segaLabelsFollowTheTwoAndSixButtonBlastEmPads() {
        checkPad(RetroSystem.MASTER_SYSTEM, One to 8, Two to 11)
        checkPad(RetroSystem.MEGA_DRIVE, A to 0, B to 8, C to 11, X to 1, Y to 9, Z to 10, Mode to 2, Start to 3)
    }

    @Test fun theTouchStickOwnsBothSignedAxesUntilReleaseAndKeepsPhysicalButtons() {
        val n64 = RetroSystem.N64
        val physical = n64.stickBytes(1f, 1f) or n64.cButtons(1f, -1f) or n64.triggerBits(1f, 0f)
        val buttons = n64.touchMask(A) or n64.touchMask(R)
        assertEquals(0x28D82605, n64.mergePad(physical, buttons, Offset(-.5f, -.5f)))
        assertEquals(0x2605, n64.mergePad(physical, buttons, Offset.Zero))
        assertEquals(0xB0502605.toInt(), n64.mergePad(physical, buttons, null))
        assertEquals(physical, n64.mergePad(physical, 0, null))
        assertEquals(0x2605, n64.mergePad(0x2605, buttons, null))
    }

    @Test fun stickHasANeutralCenterAndScalesRadiallyUpToFullDeflection() {
        assertEquals(Offset.Zero, stickPosition(Offset(3f, 4f), 50f))
        assertEquals(Offset.Zero, stickPosition(Offset(1f, 1f), 0f))
        val half = stickPosition(Offset(0f, -55f), 100f)
        assertEquals(-.5f, half.y, .0001f)
        assertEquals(0x28000000, RetroSystem.N64.stickBytes(half.x, half.y))
        val diagonal = stickPosition(Offset(-300f, 400f), 50f)
        assertEquals(-.6f, diagonal.x, .0001f)
        assertEquals(.8f, diagonal.y, .0001f)
        assertEquals(Offset(1f, 0f), stickPosition(Offset(250f, 0f), 100f))
        assertEquals(Offset(-1f, 0f), stickPosition(Offset(-80f, .5f), 50f))
        assertEquals(Offset(0f, -1f), stickPosition(Offset(.5f, -80f), 50f))
    }

    @Test fun dolphinKeepsItsOwnInputPath() {
        for (system in listOf(RetroSystem.GAMECUBE, RetroSystem.WII)) {
            assertNull(system.console.touchPad)
            assertEquals(0, system.touchMask(A))
        }
    }

    @Test fun gameFitsBetweenControlsWithOrWithoutACutout() {
        val sizes = listOf(320 to 480, 360 to 780, 480 to 480, 640 to 320, 780 to 360, 1024 to 768, 2160 to 900)
        for (system in RetroSystem.entries) {
            val pad = system.console.touchPad ?: continue
            for ((w, h) in sizes) for (cutout in listOf(0, 68)) for (scale in listOf(75, 115, 125)) {
                val width = w.dp
                val height = (h - cutout).dp
                val safe = (h - cutout * 2).dp
                val layout = DsTouchLayout(scale = scale)
                val frame = layout.viewport(pad, width, height, system.aspect, false, cutout.dp)
                val hidden = layout.copy(visible = false)
                val full = hidden.viewport(pad, width, height, system.aspect, false, cutout.dp)
                assertEquals(frame, hidden.viewport(pad, width, height, system.aspect, true, cutout.dp))
                assertTrue(frame.gameWidth > 0.dp && frame.gameWidth <= full.gameWidth)
                assertTrue(full.gameWidth <= width && full.gameWidth / system.aspect <= safe + .01.dp)
                assertTrue(frame.padScale > 0f && frame.padScale <= 1f)
                if (height > width) {
                    val bottom = (safe - frame.gameWidth / system.aspect) / 2 + cutout.dp
                    assertTrue(frame.padHeight <= bottom + .01.dp)
                } else {
                    val side = (width - frame.gameWidth) / 2
                    assertTrue(layout.railWidth(pad) * frame.padScale <= side + .01.dp)
                }
            }
        }
    }
}
