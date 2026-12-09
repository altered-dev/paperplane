package tv.airplay.domain

sealed interface TransportCommand {
    data object TogglePlayback : TransportCommand
    data class SetPlaying(val playing: Boolean) : TransportCommand
    data class Step(val forward: Boolean) : TransportCommand
    data class Seek(val positionMs: Int) : TransportCommand
    data class Skip(val next: Boolean) : TransportCommand
}
