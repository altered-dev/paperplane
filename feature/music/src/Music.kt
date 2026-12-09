package tv.airplay.music

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data class Music(val sessionId: Long) : NavKey
