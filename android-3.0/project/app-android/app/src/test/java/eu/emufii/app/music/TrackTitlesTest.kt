package eu.emufii.app.music

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackTitlesTest {
    private fun track(name: String, seconds: Int) = MusicTrack(name, 0, name, 1_000, seconds * 1_000L, -1, -1)
    private fun titles(track: MusicTrack, vararg listed: Pair<String, Double>) = TrackTitles.pair(listOf(track), listed.toList()).values.toList()

    @Test fun scatteredLettersAreNoMatch() {
        assertEquals(emptyList<String>(), titles(track("SEQ_BGM_FIELD", 66), "File Select" to 66.0))
        assertEquals(emptyList<String>(), titles(track("BGM_TOWN", 82), "Linebeck's Theme (No Intro)" to 82.0))
        assertEquals(emptyList<String>(), titles(track("BGM_TITLE", 118), "Littleroot Town" to 118.0))
    }

    @Test fun wordsAndTheirShortFormsMatch() {
        assertEquals(listOf("Rainbow Cruise"), titles(track("rcruise", 120), "Peach's Castle" to 118.0, "Rainbow Cruise" to 125.0))
        assertEquals(listOf("Bowser's Castle"), titles(track("BGM_BOWSERS_CASTLE", 90), "Bowser's Castle" to 95.0))
    }

    @Test fun lengthRulesOutAWrongTrack() {
        assertEquals(emptyList<String>(), titles(track("BGM_BOSS", 90), "Boss Defeated" to 4.0))
        assertEquals(listOf("Boss Defeated"), titles(track("BGM_BOSS", 90), "Boss Defeated" to 0.0))
    }

    @Test fun aNameSharedByTitlesNeedsACloseLength() {
        val battles = arrayOf("Battle! (Wild)" to 100.0, "Battle! (Trainer)" to 130.0)
        assertEquals(listOf("Battle! (Trainer)"), titles(track("BGM_BATTLE", 128), *battles))
        assertEquals(emptyList<String>(), titles(track("BGM_BATTLE", 115), *battles))
    }
}
