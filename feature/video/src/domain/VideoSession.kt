package tv.airplay.video.domain

import tv.airplay.domain.FrameSize
import tv.airplay.domain.media.TransportState
import tv.airplay.video.domain.controller.VideoPlayback
import tv.airplay.domain.media.VideoResult

internal sealed interface VideoStatus {
    data object Loading : VideoStatus
    data object Ready : VideoStatus
    data object MirrorTimeout : VideoStatus
    data object Finished : VideoStatus
    data class Failed(val message: String) : VideoStatus
}

internal data class VideoSession(
    val transport: TransportState, val title: String, val sender: String, val senderApp: String?,
    val frameSize: FrameSize?, val status: VideoStatus,
)

internal fun VideoPlayback.toVideoSession(): VideoSession {
    val status = when (val outcome = result) {
        is VideoResult.Failed -> VideoStatus.Failed(outcome.message)
        VideoResult.Finished -> VideoStatus.Finished
        null -> if (loading) VideoStatus.Loading else VideoStatus.Ready
    }
    return VideoSession(transport, title, sender, senderApp, frameSize, status)
}
