package tv.airplay.domain.media

import android.os.Handler
import tv.airplay.domain.*
import tv.airplay.receiver.ReceiverBinding
import tv.airplay.receiver.session.SessionSnapshot

interface PlaybackAudioState {
    val interrupted: Boolean
    val running: Boolean
    val failure: String?
}

interface DirectVideoOutput {
    val hasDirectVideo: Boolean
    val wantsPlayback: Boolean
    val knownVideoTitle: String
    fun offerFallbackTitle(value: String)
    fun setSenderTitle(value: String)
    fun setGain(gain: Float)
    fun allowPlaybackForFocus(allowed: Boolean)
    fun setWindowActive(active: Boolean)
    fun seek(position: Int)
    fun seekBy(milliseconds: Long): Int?
    fun rate(playing: Boolean)
    fun playback(): Playback
    fun endVideo()
}

fun interface MirrorFrames {
    fun frame(data: ByteArray, time: Long, hevc: Boolean)
}

interface MirrorVideoOutput : AutoCloseable {
    val frameCount: Long
    val frameSize: FrameSize?
    fun size(width: Int, height: Int)
    fun input(open: () -> Boolean): MirrorFrames
    fun setWindowActive(active: Boolean)
    fun stop()
}

interface SurfaceConnections : SurfaceOutput, AutoCloseable

interface VideoPlaybackSession {
    val videoResult: VideoResult?
    fun snapshot(base: SessionSnapshot): SessionSnapshot
    fun switchEpisode(next: Boolean, completed: (Boolean) -> Unit = {})
    fun clear()
    fun retry(replay: Boolean)
    fun play(location: String, position: Int)
    fun capabilities(playback: Playback): VideoCapabilities
}

fun interface VideoPlaybackFactory {
    fun create(
        main: Handler,
        binding: ReceiverBinding,
        remote: SenderPlaybackControl,
        requestFocus: () -> Boolean,
        reportEnded: () -> Unit,
        ended: () -> Unit,
        updateSession: () -> Unit,
    ): VideoPlaybackSession
}

interface MusicPlaybackSession {
    val senderApp: String?
    val musicPlaying: Boolean
    val musicWantsPlayback: Boolean
    fun audioChanged()
    fun reset()
    fun clearSender()
    fun sourceChanged(application: SenderApplication?)
    fun trackChanged(track: Track)
    fun remoteChanged(available: Boolean)
    fun streamStarting(newItem: Boolean): Boolean
    fun flushed()
    fun tick(verified: Boolean, connections: Int): Boolean
    fun step(steps: Int, feedback: (MusicSeekResult) -> Unit)
    fun progress(start: Long, curr: Long, end: Long)
    fun musicCommand(command: MusicCommand, completed: (Boolean) -> Unit = {})
    fun musicStreamStopped()
    fun musicPosition(): MusicPosition
    fun snapshot(base: SessionSnapshot, track: Track): SessionSnapshot
    fun checkMusicStatus(force: Boolean = false)
    fun seekMusic(ms: Int, feedback: (MusicSeekResult) -> Unit = {})
}

fun interface MusicPlaybackFactory {
    fun create(
        binding: ReceiverBinding,
        remote: SenderPlaybackControl,
        audio: PlaybackAudioState,
        reprime: () -> Unit,
        reportBuffer: () -> Unit,
        updateSession: () -> Unit,
    ): MusicPlaybackSession
}

interface PlaybackCommandAvailability {
    fun supports(action: Long): Boolean
    fun commands(): Commands
}

data class DirectVideoState(
    val playback: Playback,
    val capabilities: VideoCapabilities,
    val wantsPlayback: Boolean,
)

data class MirrorOutputState(val playback: MirrorPlayback, val frameSize: FrameSize?, val waitingForFrame: Boolean)
