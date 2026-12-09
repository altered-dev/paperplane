package tv.airplay.domain.media

import tv.airplay.domain.MusicCommand
import tv.airplay.domain.SenderPlayback

data class SenderStatus(
    val title: String,
    val artist: String,
    val duration: Int,
    val remaining: Int,
    val playback: SenderPlayback?,
    val itemIdentity: String? = null,
)

enum class SenderSeekResult { ACCEPTED, UNSUPPORTED, FAILED }

data class SenderApplication(val bundleId: String, val displayName: String?)

interface SenderPlaybackControl {
    val available: Boolean
    val scanning: Boolean
    fun supports(command: MusicCommand): Boolean
    fun submit(command: MusicCommand, scanMillis: Long = 750L, completed: (Boolean) -> Unit)
    fun readStatus(completed: (SenderStatus?) -> Unit)
    fun seekTo(positionMs: Int, completed: (SenderSeekResult) -> Unit)
    fun resetItemCapabilities()
    fun cancelSeek()
    fun refreshDiscovery()
}
