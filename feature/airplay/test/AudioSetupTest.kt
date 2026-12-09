package tv.airplay.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AudioSetupTest {
    @Test fun firstFormatBuildsExactlyOneTimelineBeforePacketsForMusicAndScreen() {
        for (initial in AudioProfile.entries) {
            val calls = mutableListOf<String>()
            val setup = AudioSetup { calls.add(it.name) }
            assertFalse(setup.prepareOutput(initial))
            assertEquals(AudioSetup.Announcement.READY, setup.announce(initial) { calls.add("format") })
            assertTrue(setup.prepareOutput(initial))
            val other = AudioProfile.entries.single { it != initial }
            setup.announce(other) { error("initial timeline already exists") }
            assertEquals(listOf(initial.name, "format"), calls)
            assertTrue(setup.prepareOutput(other))
            assertEquals(listOf(initial.name, "format", other.name), calls)
        }
    }

    @Test fun failedOrClosedGenerationCannotCreateALateTimeline() {
        var attempts = 0
        val failed = AudioSetup { attempts++; false }
        assertEquals(AudioSetup.Announcement.FAILED, failed.announce(AudioProfile.SCREEN) { error("failed") })
        assertEquals(AudioSetup.Announcement.CLOSED, failed.announce(AudioProfile.MUSIC) { error("closed") })
        assertFalse(failed.prepareOutput(AudioProfile.MUSIC))
        assertEquals(1, attempts)
        val closed = AudioSetup { error("closed") }
        closed.close()
        assertEquals(AudioSetup.Announcement.CLOSED, closed.announce(AudioProfile.SCREEN) { error("closed") })
    }
}
