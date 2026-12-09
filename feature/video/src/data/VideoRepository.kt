package tv.airplay.video.data

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import tv.airplay.domain.Mode
import tv.airplay.domain.TransportCommand
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.video.domain.VideoSession
import tv.airplay.video.domain.toVideoSession
import tv.airplay.video.domain.VideoStatus
import tv.airplay.video.domain.controller.VideoController

internal class VideoRepository(val route: SessionRoute, private val controller: VideoController) {
    private val sessions = controller.playback.map { value ->
        value?.takeIf { route == SessionRoute(it.sessionId, it.mode) }?.toVideoSession()
    }.distinctUntilChanged()

    val playback = if (route.mode != Mode.MIRROR) sessions else channelFlow {
        var current: VideoSession? = null
        var deadline: Job? = null
        sessions.collect { session ->
            val waiting = session?.status == VideoStatus.Loading
            val sameItem = session != null && session.transport.item == current?.transport?.item
            if (!waiting || !sameItem) {
                deadline?.cancel()
                deadline = null
            }
            current = if (waiting && sameItem && current?.status == VideoStatus.MirrorTimeout) {
                session?.copy(status = VideoStatus.MirrorTimeout)
            } else session
            send(current)
            if (waiting && deadline == null) {
                deadline = launch {
                    delay(25_000)
                    current = current?.copy(status = VideoStatus.MirrorTimeout)
                    send(current)
                }
            }
        }
    }

    fun execute(itemId: Long, command: TransportCommand, completed: (Feedback?) -> Unit) =
        controller.execute(MediaItem(route, itemId), command, completed)

    fun retry(session: VideoSession) {
        if (session.status is VideoStatus.Failed || session.status == VideoStatus.MirrorTimeout)
            controller.retry(MediaItem(route, session.transport.item))
    }

    fun replay(session: VideoSession) {
        if (session.status == VideoStatus.Finished) controller.replay(MediaItem(route, session.transport.item))
    }

    fun disconnect(session: VideoSession) = controller.disconnect(MediaItem(route, session.transport.item))
}
