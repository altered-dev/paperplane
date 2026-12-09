package tv.airplay.music.domain.playback

import kotlin.test.Test
import tv.airplay.domain.SenderPlayback

class MusicSuspensionTest {
    @Test
    fun musicSuspension() {
        var now=0L
        val stream=MusicSuspension { now }
        stream.reported(SenderPlayback.PAUSED)
        stream.streamStopped()
        now=60_000
        check(!stream.shouldEnd(true,1)) // Pausing audio does not discard an active AirPlay route.
        check(!stream.shouldEnd(false,0))
        now+=3_000
        check(!stream.shouldEnd(true,1)) // Replacement verified socket.
        stream.streamStarted()
        now+=120_000
        check(!stream.shouldEnd(false,0) && !stream.suspended)
        stream.streamStopped()
        check(!stream.shouldEnd(false,0))
        now+=6_001
        check(stream.shouldEnd(false,0))
        stream.streamStarted()
        stream.streamStopped()
        stream.reported(SenderPlayback.PLAYING) // Stale response while iPhone tears down audio.
        now+=10_000
        check(!stream.shouldEnd(true,1))
        stream.reported(SenderPlayback.PAUSED)
        check(!stream.shouldEnd(true,1))
        stream.reported(SenderPlayback.STOPPED)
        now+=10_000
        stream.reported(SenderPlayback.STOPPED)
        check(stream.shouldEnd(true,1)) // Repeated stopped status without any new audio.
        stream.streamStarted()
        stream.streamStopped()
        now+=90_001
        check(stream.shouldEnd(false,1)) // An unverified auxiliary connection cannot retain a stale session.
    }
}
