package tv.airplay.setup.data

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import tv.airplay.receiver.session.ReceiverSessions
import tv.airplay.receiver.session.SessionSnapshot
import tv.airplay.setup.domain.controller.SetupController
import tv.airplay.setup.domain.controller.SetupStatus

class HomeReceiverStatus(private val sessions: ReceiverSessions) : SetupController {
    private fun SessionSnapshot.status() = SetupStatus(receiver, advertisedNames)
    override fun current() = sessions.state.value.status()
    override val changes = sessions.state.map { it.status() }.distinctUntilChanged()
    override fun start() = sessions.start()
    override fun disconnect() = sessions.disconnect()
}
