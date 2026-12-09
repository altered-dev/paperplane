package tv.airplay.airplay.session

import tv.airplay.domain.Mode
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.receiver.ReceiverIdentity
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MediaItemTest {
    @Test
    fun matchingNumbersCannotAuthorizeAnOldMode() {
        val item = MediaItem(SessionRoute(21, Mode.VIDEO), 5)
        val receiver = object : ReceiverIdentity {
            override val sessionId = 21L
            override var state = ReceiverState.Active(Mode.VIDEO)
            override var itemId = 5L
        }
        assertTrue(receiver.isCurrent(item))
        receiver.state = ReceiverState.Active(Mode.MIRROR)
        assertFalse(receiver.isCurrent(item))
        assertFalse(receiver.isCurrent(item.copy(id = 6)))
        receiver.state = ReceiverState.Active(Mode.VIDEO)
        receiver.itemId = 6
        assertFalse(receiver.isCurrent(item))
    }
}
