package tv.airplay.music.data

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import tv.airplay.domain.Mode
import tv.airplay.music.domain.controller.MusicController
import tv.airplay.music.domain.controller.MusicPlayback
import tv.airplay.domain.TransportCommand
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.music.platform.MusicDiagnostics

internal class MusicRepository(sessionId: Long, private val controller: MusicController, diagnostics: MusicDiagnostics? = null) {
    private val route = SessionRoute(sessionId, Mode.MUSIC)
    val playback = controller.playback.map { sample ->
        val accepted = sample?.takeIf { it.sessionId == sessionId }
        diagnostics?.changed("music.entry") {
            val selection = when { sample == null -> "no music snapshot"; accepted == null -> "session mismatch"; else -> "accepted" }
            "expected=$sessionId received=${sample?.sessionId} item=${sample?.transport?.item} $selection"
        }
        accepted
    }.distinctUntilChanged()

    fun execute(itemId: Long, command: TransportCommand, completed: (Feedback?) -> Unit) =
        controller.execute(MediaItem(route, itemId), command, completed)

    fun retry(sample: MusicPlayback) {
        if (sample.error != null) controller.retry(MediaItem(route, sample.transport.item))
    }

    fun disconnect(sample: MusicPlayback) = controller.disconnect(MediaItem(route, sample.transport.item))
}
