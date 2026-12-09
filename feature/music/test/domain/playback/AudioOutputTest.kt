package tv.airplay.music.domain.playback

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AudioOutputTest {
    @Test
    fun audioIsPausedWhileOutputOrFocusIsMissingAndUserPauseSurvivesGain() {
        assertFalse(audiblyPlaying(intendsPlayback = true, outputStarted = false, focusInterrupted = false))
        assertFalse(audiblyPlaying(intendsPlayback = true, outputStarted = true, focusInterrupted = true))
        assertFalse(audiblyPlaying(intendsPlayback = false, outputStarted = true, focusInterrupted = false))
        assertTrue(audiblyPlaying(intendsPlayback = true, outputStarted = true, focusInterrupted = false))
    }
}
