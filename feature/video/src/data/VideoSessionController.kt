package tv.airplay.video.data

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import tv.airplay.domain.Mode
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.PlaybackTransport
import tv.airplay.domain.media.SessionControl
import tv.airplay.domain.media.TransportState
import tv.airplay.receiver.session.*
import tv.airplay.video.domain.controller.VideoController
import tv.airplay.video.domain.controller.VideoPlayback

private fun SessionSnapshot.transport() = TransportState(item, playing, timeline, commands, buffering, live)

class VideoSessionController(sessions: SessionReader, control: SessionControl, transport: PlaybackTransport,
                                  private val commands: SessionCommands) :
    VideoController, SessionControl by control, PlaybackTransport by transport {
    override val playback = sessions.state.map {
        when (val mode = it.mode) {
            Mode.VIDEO, Mode.MIRROR -> VideoPlayback(it.id, it.transport(), it.title, it.sender, it.senderApp,
                it.size, it.loading, it.videoResult, mode)
            Mode.MUSIC, null -> null
        }
    }.distinctUntilChanged()

    override fun replay(item: MediaItem) = commands.execute(item, SessionCommand.Replay) {}
}
