package tv.airplay.domain.media

import tv.airplay.domain.Mode

data class SessionRoute(val id: Long, val mode: Mode)

data class MediaItem(val route: SessionRoute, val id: Long)

interface SessionControl {
    fun retry(item: MediaItem)
    fun disconnect(item: MediaItem)
}
