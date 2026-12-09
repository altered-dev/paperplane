package tv.airplay.video.domain.controller

import kotlinx.coroutines.flow.Flow
import tv.airplay.domain.FrameSize
import tv.airplay.domain.Mode
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.PlaybackTransport
import tv.airplay.domain.media.SessionControl
import tv.airplay.domain.media.TransportState
import tv.airplay.domain.media.VideoResult

data class VideoPlayback(
    val sessionId: Long, val transport: TransportState, val title: String, val sender: String, val senderApp: String?,
    val frameSize: FrameSize?, val loading: Boolean, val result: VideoResult?,
    val mode: Mode = Mode.VIDEO,
)

interface VideoController : SessionControl, PlaybackTransport {
    val playback: Flow<VideoPlayback?>
    fun replay(item: MediaItem)
}
