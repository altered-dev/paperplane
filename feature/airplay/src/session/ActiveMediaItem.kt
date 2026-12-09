package tv.airplay.airplay.session

import tv.airplay.domain.ReceiverState
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.domain.media.TransportAction
import tv.airplay.receiver.ReceiverIdentity

internal fun ReceiverIdentity.isCurrent(item: MediaItem): Boolean {
    val active = state as? ReceiverState.Active ?: return false
    return item == MediaItem(SessionRoute(sessionId, active.mode), itemId)
}

internal fun seekAction(forward: Boolean): TransportAction =
    if (forward) TransportAction.SEEK_FORWARD else TransportAction.SEEK_BACKWARD
