package eu.emufii.app.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetroCoreSettingsTest {
    @Test
    fun keepsOnlyUserSelectableOptions() {
        val options = decodeCoreOptions(
            listOf(
                "fceumm_region", "Region", "Auto|NTSC|PAL",
                "emufii_link_seat", "Link seat", "1|2",
                "supafaust_multitap", "Multitap", "disabled|port2",
                "new_option", "", "off|on|on",
                "truncated",
            ),
        )

        assertEquals(
            listOf(
                RetroCoreOption("fceumm_region", "Region", listOf("Auto", "NTSC", "PAL")),
                RetroCoreOption("new_option", "new_option", listOf("off", "on")),
            ),
            options,
        )
    }

    @Test
    fun ignoresValuesRemovedFromTheCore() {
        val option = RetroCoreOption("fceumm_region", "Region", listOf("Auto", "NTSC"))
        assertEquals("NTSC", option.selection("NTSC"))
        assertNull(option.selection("PAL"))
        assertNull(option.selection(null))
    }
}
