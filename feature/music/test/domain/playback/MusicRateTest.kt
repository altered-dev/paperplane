package tv.airplay.music.domain.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import tv.airplay.domain.MusicCommand

class MusicRateTest {
    @Test
    fun desiredRateUsesToggleOnToggleOnlySourcesAndPrefersExplicitCommands() {
        assertEquals(MusicCommand.TOGGLE, musicRateCommand(true) { it == MusicCommand.TOGGLE })
        assertEquals(MusicCommand.TOGGLE, musicRateCommand(false) { it == MusicCommand.TOGGLE })
        assertEquals(MusicCommand.PLAY, musicRateCommand(true) { it != MusicCommand.PAUSE })
        assertEquals(MusicCommand.PAUSE, musicRateCommand(false) { it != MusicCommand.PLAY })
        assertNull(musicRateCommand(false) { it == MusicCommand.PLAY })
    }
}
