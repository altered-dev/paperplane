package tv.airplay.domain.media

data class Commands(
    val playPause: Boolean = false,
    val previous: Boolean = false,
    val next: Boolean = false,
    val rewind: Boolean = false,
    val forward: Boolean = false,
    val seek: Boolean = false,
    val play: Boolean = playPause,
    val pause: Boolean = playPause,
)

data class Timeline(
    val positionMs: Int?,
    val durationMs: Int?,
    val interactive: Boolean,
    val accumulatesForward: Boolean = true,
    val accumulatesBackward: Boolean = accumulatesForward,
)

data class TransportState(
    val item: Long,
    val playing: Boolean?,
    val timeline: Timeline,
    val commands: Commands,
    val buffering: Boolean = false,
    val live: Boolean = false,
)
