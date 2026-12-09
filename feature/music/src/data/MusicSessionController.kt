package tv.airplay.music.data

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import tv.airplay.domain.Mode
import tv.airplay.domain.media.PlaybackTransport
import tv.airplay.domain.media.SessionControl
import tv.airplay.domain.media.TransportState
import tv.airplay.receiver.session.*
import tv.airplay.diagnostics.PlaybackTrace
import tv.airplay.music.domain.controller.MusicController
import tv.airplay.music.domain.controller.MusicPlayback

private fun SessionSnapshot.transport() = TransportState(item, playing, timeline, commands, buffering, live)

class MusicSessionController(sessions: SessionReader, control: SessionControl, transport: PlaybackTransport) :
    MusicController, SessionControl by control, PlaybackTransport by transport {
    override val playback = sessions.state.map {
        val mapped = if (it.mode == Mode.MUSIC) MusicPlayback(it.id, it.transport(), it.title, it.artist, it.artwork,
            it.sender, it.senderApp, it.loading, it.musicFailure) else null
        PlaybackTrace.changed("music.mapper") {
            if (mapped == null) "filtered mode=${it.mode} session=${it.id} item=${it.item}"
            else "mapped session=${mapped.sessionId} item=${mapped.transport.item} title='${mapped.title}' artist='${mapped.artist}' " +
                "artKey=${mapped.artwork} sender='${mapped.sender}' app='${mapped.senderApp}' loading=${mapped.loading} " +
                "error='${mapped.error}' commands=${mapped.transport.commands}"
        }
        mapped
    }.distinctUntilChanged()
}
