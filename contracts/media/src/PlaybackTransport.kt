package tv.airplay.domain.media

import tv.airplay.domain.TransportCommand

enum class TransportAction {
    PLAY, PAUSE, SEEK_BACKWARD, SEEK_FORWARD, PREVIOUS, NEXT
}

data class Feedback(val action: TransportAction, val deltaMs: Int? = null)

fun interface PlaybackTransport {
    fun execute(item: MediaItem, command: TransportCommand, completed: (Feedback?) -> Unit)
}
