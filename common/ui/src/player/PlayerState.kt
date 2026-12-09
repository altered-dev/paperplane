package tv.airplay.player

// Keep the preview in step with the receiver's 10-second remote step and command batching.
internal const val SEEK_STEP_MS = 10_000
internal const val SEEK_BURST_WINDOW_MS = 340L

data class PlayerButtons(
    val playPause: Boolean = false,
    val previous: Boolean = false,
    val next: Boolean = false,
    val rewind: Boolean = false,
    val forward: Boolean = false,
    val seek: Boolean = false,
    val play: Boolean = playPause,
    val pause: Boolean = playPause,
) {
    val scan get() = rewind || forward
}

data class PlayerTimeline(
    val positionMs: Int?,
    val durationMs: Int?,
    val interactive: Boolean,
    val accumulatesForward: Boolean = true,
    val accumulatesBackward: Boolean = accumulatesForward,
)

data class PlayerState(
    val item: Long,
    val playing: Boolean?,
    val timeline: PlayerTimeline,
    val commands: PlayerButtons,
    val buffering: Boolean = false,
    val live: Boolean = false,
) {
    fun supports(command: PlayerCommand): Boolean = when (command) {
        is PlayerCommand.Step -> if (command.forward) commands.forward else commands.rewind
        is PlayerCommand.Seek -> commands.seek && !buffering
        is PlayerCommand.Skip -> if (command.next) commands.next else commands.previous
        PlayerCommand.TogglePlayback -> commands.playPause
        is PlayerCommand.SetPlaying -> if (command.playing) commands.play else commands.pause
    }
}

sealed interface PlayerCommand {
    data object TogglePlayback : PlayerCommand
    data class SetPlaying(val playing: Boolean) : PlayerCommand
    data class Step(val forward: Boolean) : PlayerCommand
    data class Seek(val positionMs: Int) : PlayerCommand
    data class Skip(val next: Boolean) : PlayerCommand
}

enum class PlayerAction {
    PLAY, PAUSE, SEEK_BACKWARD, SEEK_FORWARD, PREVIOUS, NEXT;

    companion object {
        internal fun seek(forward: Boolean): PlayerAction = if (forward) SEEK_FORWARD else SEEK_BACKWARD
    }
}

data class PlayerFeedback(val action: PlayerAction, val deltaMs: Int? = null)
