package tv.airplay.video.domain.playback

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import tv.airplay.domain.Playback

class VideoTimelineTest {
    @Test
    fun liveAndDurationOnlyDoNotExposeAnUnconfirmedTransport() {
        val durationOnly = Playback(duration = 90_000, ready = true, firstFrame = false, positionKnown = false)
        assertFalse(durationOnly.videoCapabilities().exactSeek)
        assertFalse(durationOnly.videoCapabilities().playPause)
        val firstFrame = durationOnly.copy(firstFrame = true, positionKnown = true)
        assertTrue(firstFrame.videoCapabilities().exactSeek)
        assertTrue(firstFrame.videoCapabilities().playPause)
        val live = firstFrame.copy(live = true).videoCapabilities()
        assertFalse(live.playPause)
        assertFalse(live.scan)
        assertFalse(live.exactSeek)
    }

    @Test
    fun aKnownTimelineSurvivesSeekBufferingUntilTheNextFirstFrame() {
        val movie = Playback(duration = 120_000, position = 35_000, ready = true)
        val fetching = Playback(firstFrame = true, buffering = true)
        check(fetching.videoTimeline(movie).let {
            it.duration == 120_000 && it.seekable && it.positionKnown && it.position == 35_000
        })
        check(!fetching.copy(firstFrame = false).videoTimeline(movie).seekable)
        check(!fetching.copy(live = true).videoTimeline(movie).seekable)
    }
}
