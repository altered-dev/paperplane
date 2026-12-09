package tv.airplay.receiver.session

import kotlinx.coroutines.flow.StateFlow
import tv.airplay.domain.AdvertisedNames
import tv.airplay.domain.FrameSize
import tv.airplay.domain.Mode
import tv.airplay.domain.MusicCommand
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.Track
import tv.airplay.domain.media.Commands
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.DirectVideoState
import tv.airplay.domain.media.MirrorOutputState
import tv.airplay.domain.media.MusicPosition
import tv.airplay.domain.media.Timeline

import tv.airplay.domain.media.VideoResult
import tv.airplay.domain.media.SurfaceOutput
import tv.airplay.receiver.ReceiverMedia
import tv.airplay.receiver.ReceiverPlayback

data class SessionSnapshot(
    val receiver: ReceiverState,
    val id: Long = 0,
    val item: Long = 0,
    val mode: Mode? = null,
    val sender: String = "",
    val title: String = "",
    val artist: String = "",
    val artwork: Long? = null,
    val size: FrameSize? = null,
    val playing: Boolean? = false,
    val loading: Boolean = true,
    val buffering: Boolean = false,
    val live: Boolean = false,
    val timeline: Timeline = Timeline(null, null, false),
    val commands: Commands = Commands(),
    val videoResult: VideoResult? = null,
    val senderApp: String? = null,
    val musicFailure: String? = null,
    val advertisedNames: AdvertisedNames? = null,
)

sealed interface SessionCommand {
    data object Disconnect : SessionCommand
    data object Retry : SessionCommand
    data object Replay : SessionCommand
    data object TogglePlayback : SessionCommand
    data class SetPlaying(val playing: Boolean) : SessionCommand
    data class Step(val forward: Boolean) : SessionCommand
    data class Seek(val positionMs: Int) : SessionCommand
    data class Skip(val next: Boolean) : SessionCommand
}

interface SessionReader {
    val state: StateFlow<SessionSnapshot>
}

interface ReceiverSessions : SessionReader {
    fun start()
    fun disconnect()
}

fun interface SessionCommands {
    fun execute(item: MediaItem, command: SessionCommand, completed: (Feedback?) -> Unit)
}

interface ReceiverPlaybackSession : SessionCommands, SurfaceOutput, ReceiverMedia, ReceiverPlayback {
    fun setVideoWindowActive(active: Boolean)
    fun listenForPlaybackChanges(onChange: () -> Unit)
    fun musicSnapshot(base: SessionSnapshot, track: Track): SessionSnapshot
    fun videoSnapshot(base: SessionSnapshot): SessionSnapshot
    fun directVideoState(): DirectVideoState?
    fun mirrorState(): MirrorOutputState
    fun musicPosition(): MusicPosition
    val musicPlaying: Boolean
    fun supportsRemoteCommand(command: MusicCommand): Boolean
    fun forgetDevice(identity: String)
}
