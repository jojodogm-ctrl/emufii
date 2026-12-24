package eu.emufii.app.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ArtSequenceTest {
    private val layer = ThemeArtLayer("Badge", "night", motion = ArtMotion.Jump)
    private val steps = listOf(listOf(ArtMotion.Jump, ArtMotion.Spin), listOf(ArtMotion.Hide))

    @Test fun oldLayerIsASingleAction() {
        assertEquals(listOf(listOf(ArtMotion.Jump)), layer.sequence())
        assertEquals(emptyList<List<ArtMotion>>(), decodeSteps(""))
    }

    @Test fun simultaneousActionsStayInTheSameStep() {
        assertEquals(steps, decodeSteps(steps.encodeSteps()))
        assertEquals(steps, decodeSteps("Jump,Unknown,Spin,Jump||Hide"))
        assertFalse(layer.withSteps(steps.reversed()).loops)
    }

    @Test fun editingTheFirstMotionKeepsItsCompanionsAndLaterSteps() {
        val edited = layer.withSteps(steps).replaceMotion(ArtMotion.Fly)
        assertEquals(listOf(listOf(ArtMotion.Fly, ArtMotion.Spin), listOf(ArtMotion.Hide)), edited.steps)
    }

    @Test fun presetKeepsDestinationAndDropsDeletedSounds() {
        val source = layer.withSteps(steps).copy(trigger = ArtTrigger.Change, duration = 450, sound = "clip")
        val other = ThemeArtLayer("Badge 2", "day", x = 0.1f, surface = ArtSurface.Page)
        val result = other.applyPreset(source.toPreset(), ThemeArtProject(emptyList(), emptyList()))
        assertEquals(other.withSteps(steps).copy(trigger = ArtTrigger.Change, duration = 450), result)
    }
}
