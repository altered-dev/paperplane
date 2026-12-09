package tv.airplay.domain.media

import tv.airplay.domain.SenderPlayback

data class MusicPosition(
    val position: Int = 0,
    val duration: Int = 0,
    val seekable: Boolean = false,
    val relative: Boolean = false,
    val confirmed: Boolean = false,
    val positionKnown: Boolean = duration > 0,
    val accumulatesSteps: Boolean = seekable,
    val trackStepForward: Boolean = false,
    val trackStepBackward: Boolean = false,
)

sealed interface MusicSeekResult {
    data object Acknowledged : MusicSeekResult
    data object Failed : MusicSeekResult
    data class Confirmed(val deltaMs: Int) : MusicSeekResult
}

data class MirrorPlayback(
    val playback: SenderPlayback? = null,
    val timeline: Timeline = Timeline(null, null, false),
    val commands: Commands = Commands(),
    val title: String = "",
)

data class VideoCapabilities(val playPause: Boolean, val scan: Boolean, val exactSeek: Boolean)
