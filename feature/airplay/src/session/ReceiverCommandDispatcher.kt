package tv.airplay.airplay.session

import tv.airplay.receiver.session.*

import tv.airplay.diagnostics.PlaybackTrace

import tv.airplay.airplay.data.ReceiverAudio

import android.media.session.PlaybackState
import tv.airplay.domain.media.MusicSeekResult
import tv.airplay.domain.media.PlaybackCommandAvailability
import tv.airplay.domain.media.VideoPlaybackSession
import tv.airplay.domain.media.MusicPlaybackSession
import tv.airplay.receiver.ReceiverIdentity
import tv.airplay.domain.Mode
import tv.airplay.domain.MusicCommand
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.DirectVideoOutput
import tv.airplay.domain.media.TransportAction

internal class ReceiverCommandDispatcher(
    private val controller: ReceiverIdentity,
    private val transport: PlaybackCommandAvailability,
    private val output: DirectVideoOutput,
    private val music: MusicPlaybackSession,
    private val mirror: MirrorTransport,
    private val video: VideoPlaybackSession,
    private val audio: ReceiverAudio,
    private val seek: ReceiverSeek,
    private val disconnect: () -> Unit,
) : SessionCommands {
    override fun execute(item: MediaItem, command: SessionCommand, completed: (Feedback?) -> Unit) {
        if (!PlaybackTrace.enabled) return dispatch(item, command, completed)
        PlaybackTrace.event("command.request") { "item=$item action=$command" }
        dispatch(item, command) { feedback ->
            PlaybackTrace.event("command.feedback") { "item=$item action=$command feedback=$feedback" }
            completed(feedback)
        }
    }

    private fun dispatch(item: MediaItem, command: SessionCommand, completed: (Feedback?) -> Unit) {
        fun reject(reason: String) {
            PlaybackTrace.event("command.gate") { "action=$command requested=$item current=${controller.sessionId}/${controller.itemId} mode=${(controller.state as? ReceiverState.Active)?.mode} result=$reason" }
            completed(null)
        }
        val active = controller.state as? ReceiverState.Active ?: return reject("inactive")
        if (!controller.isCurrent(item)) return reject("item or route mismatch")
        if (active.mode == Mode.MIRROR && command !in setOf(SessionCommand.Disconnect, SessionCommand.Retry)) {
            if (command is SessionCommand.Step) seek.stepTransport(command.forward, completed)
            else mirror.execute(item, command, completed)
            return
        }
        val commands = transport.commands()
        fun feedback(action: TransportAction, delta: Int? = null) {
            val current = (controller.state as? ReceiverState.Active)?.mode
            val valid = controller.isCurrent(item)
            completed(Feedback(action, delta).takeIf { valid })
        }
        fun musicSeekFeedback(action: TransportAction, result: MusicSeekResult) {
            when (result) {
                MusicSeekResult.Failed -> completed(null)
                MusicSeekResult.Acknowledged -> feedback(action)
                is MusicSeekResult.Confirmed -> feedback(action, result.deltaMs)
            }
        }
        when (command) {
            SessionCommand.Disconnect -> { disconnect(); completed(null) }
            SessionCommand.Retry -> {
                when (active.mode) {
                    Mode.VIDEO -> video.retry(false)
                    Mode.MUSIC -> audio.start()
                    Mode.MIRROR -> disconnect()
                }
                completed(null)
            }
            SessionCommand.Replay -> {
                if (active.mode == Mode.VIDEO) video.retry(true)
                completed(null)
            }
            SessionCommand.TogglePlayback, is SessionCommand.SetPlaying -> {
                val enabled = when (command) {
                    is SessionCommand.SetPlaying -> transport.supports(
                        if (command.playing) PlaybackState.ACTION_PLAY else PlaybackState.ACTION_PAUSE)
                    else -> commands.playPause
                }
                if (!enabled) return reject("play/pause disabled")
                val current = if (active.mode == Mode.VIDEO) output.wantsPlayback else music.musicWantsPlayback
                val playing = (command as? SessionCommand.SetPlaying)?.playing ?: !current
                if (playing == current && command is SessionCommand.SetPlaying) return reject("already in requested state")
                val action = if (playing) TransportAction.PLAY else TransportAction.PAUSE
                if (active.mode == Mode.VIDEO) {
                    output.rate(playing)
                    feedback(action)
                } else {
                    val musicCommand = if (command == SessionCommand.TogglePlayback) MusicCommand.TOGGLE
                        else if (playing) MusicCommand.PLAY else MusicCommand.PAUSE
                    music.musicCommand(musicCommand) { accepted -> if (accepted) feedback(action) else completed(null) }
                }
            }
            is SessionCommand.Step -> {
                if (!(if (command.forward) commands.forward else commands.rewind)) return reject("step disabled")
                seek.stepTransport(command.forward) { result ->
                    if (result == null) completed(null) else feedback(result.action, result.deltaMs)
                }
            }
            is SessionCommand.Seek -> {
                if (!commands.seek) return reject("seek disabled")
                if (active.mode == Mode.VIDEO) {
                    val playback = output.playback()
                    val target = command.positionMs.coerceIn(0, playback.duration)
                    val delta = target - playback.position
                    if (delta == 0) return completed(null)
                    output.seek(target)
                    feedback(seekAction(delta > 0), delta)
                } else {
                    val current = music.musicPosition().position
                    val action = seekAction(command.positionMs >= current)
                    music.seekMusic(command.positionMs) { result -> musicSeekFeedback(action, result) }
                }
            }
            is SessionCommand.Skip -> {
                if (!(if (command.next) commands.next else commands.previous)) return reject("skip disabled")
                val action = if (command.next) TransportAction.NEXT else TransportAction.PREVIOUS
                if (active.mode == Mode.VIDEO) video.switchEpisode(command.next) { accepted ->
                    if (accepted) feedback(action) else completed(null)
                } else music.musicCommand(if (command.next) MusicCommand.NEXT else MusicCommand.PREVIOUS) { accepted ->
                    if (accepted) feedback(action) else completed(null)
                }
            }
        }
    }
}
