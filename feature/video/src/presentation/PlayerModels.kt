package tv.airplay.video.presentation

import tv.airplay.domain.TransportCommand
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.TransportAction
import tv.airplay.domain.media.TransportState
import tv.airplay.player.PlayerAction
import tv.airplay.player.PlayerButtons
import tv.airplay.player.PlayerCommand
import tv.airplay.player.PlayerFeedback
import tv.airplay.player.PlayerState
import tv.airplay.player.PlayerTimeline

internal fun TransportState.playerState(): PlayerState = PlayerState(
    item, playing,
    PlayerTimeline(timeline.positionMs, timeline.durationMs, timeline.interactive, timeline.accumulatesForward, timeline.accumulatesBackward),
    PlayerButtons(commands.playPause, commands.previous, commands.next, commands.rewind, commands.forward, commands.seek, commands.play, commands.pause),
    buffering, live,
)

internal fun PlayerCommand.mediaCommand(): TransportCommand = when (this) {
    PlayerCommand.TogglePlayback -> TransportCommand.TogglePlayback
    is PlayerCommand.SetPlaying -> TransportCommand.SetPlaying(playing)
    is PlayerCommand.Step -> TransportCommand.Step(forward)
    is PlayerCommand.Seek -> TransportCommand.Seek(positionMs)
    is PlayerCommand.Skip -> TransportCommand.Skip(next)
}

internal fun Feedback.playerFeedback() = PlayerFeedback(
    when (action) {
        TransportAction.PLAY -> PlayerAction.PLAY
        TransportAction.PAUSE -> PlayerAction.PAUSE
        TransportAction.SEEK_BACKWARD -> PlayerAction.SEEK_BACKWARD
        TransportAction.SEEK_FORWARD -> PlayerAction.SEEK_FORWARD
        TransportAction.PREVIOUS -> PlayerAction.PREVIOUS
        TransportAction.NEXT -> PlayerAction.NEXT
    },
    deltaMs,
)
