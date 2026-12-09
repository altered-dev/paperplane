package tv.airplay.music.domain.controller

import kotlinx.coroutines.flow.Flow
import tv.airplay.domain.media.PlaybackTransport
import tv.airplay.domain.media.SessionControl
import tv.airplay.domain.media.TransportState

data class MusicPlayback(
    val sessionId: Long, val transport: TransportState, val title: String, val artist: String, val artwork: Long?,
    val sender: String, val senderApp: String?, val loading: Boolean, val error: String?,
)

interface MusicController : SessionControl, PlaybackTransport {
    val playback: Flow<MusicPlayback?>
}
