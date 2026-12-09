package tv.airplay.video.domain.playback

import tv.airplay.domain.Playback
import tv.airplay.domain.media.VideoCapabilities

fun Playback.videoCapabilities(): VideoCapabilities = VideoCapabilities(
    playPause = firstFrame && !live,
    scan = seekable && !live,
    exactSeek = seekable && !live && positionKnown && duration > 0,
)

/** Keep known timeline bounds while the current item fetches the target segment of a seek. */
fun Playback.videoTimeline(previous: Playback): Playback =
    if (firstFrame && buffering && !live && previous.firstFrame && previous.seekable && previous.duration > 0)
        copy(duration = duration.takeIf { it > 0 } ?: previous.duration, seekable = true,
            position = if (positionKnown) position else previous.position,
            positionKnown = positionKnown || previous.positionKnown)
    else this
