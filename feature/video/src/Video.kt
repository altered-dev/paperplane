package tv.airplay.video

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import tv.airplay.domain.Mode
import tv.airplay.domain.media.SessionRoute

@Serializable
data class Video(val sessionId: Long, val mode: Mode = Mode.VIDEO) : NavKey {
    internal val route get() = SessionRoute(sessionId, mode)
}
