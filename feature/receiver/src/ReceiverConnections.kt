package tv.airplay.receiver

import tv.airplay.domain.Mode
import tv.airplay.domain.ReceiverState

/** Pairing and socket handover for one engine generation. */
internal class ReceiverConnections(
    private val controller: ReceiverController,
    private val lifecycle: ReceptionLifecycle,
    private val schedule: (Long, () -> Unit) -> Unit,
    private val streamLost: (Mode) -> Unit,
    private val peerLost: () -> Unit,
    private val pairingExpired: () -> Unit,
    private val pairingRequested: () -> Unit = {},
    private val current: () -> Boolean = { true },
) : ReceiverLinkInput {
    override var verified = false
        private set
    private var sockets = 0
    private var verification = 0L
    private var pairing = 0L
    private var transport = 0L

    override fun opened() {
        if (!current()) return
        ++transport
        lifecycle.connectionOpened()
    }

    override fun closed() {
        if (!current()) return
        lifecycle.connectionClosed()
        if (lifecycle.connections != 0) return
        val epoch = ++transport
        schedule(1_500) {
            val mode = (controller.state as? ReceiverState.Active)?.mode
            if (transport == epoch && lifecycle.connections == 0 && mode != null && mode != Mode.VIDEO) streamLost(mode)
        }
    }

    override fun verifiedSocket() {
        if (!current()) return
        ++sockets
        ++verification
        ++pairing
        verified = true
        controller.connection(true)
    }

    override fun lostVerifiedSocket() {
        if (!current()) return
        sockets = (sockets - 1).coerceAtLeast(0)
        if (sockets != 0) return
        val epoch = ++verification
        schedule(4_000) {
            if (verification == epoch) {
                verified = false
                peerLost()
                if (!current()) return@schedule
                controller.connection(false)
                if (current() && controller.state == ReceiverState.Ready) lifecycle.leaveSender()
            }
        }
    }

    override fun pairing(pin: String): Boolean {
        if (!current()) return false
        controller.pairing(pin)
        if (!current() || controller.state !is ReceiverState.Pairing) return false
        pairingRequested()
        val request = ++pairing
        schedule(90_000) {
            if (request == pairing && controller.state is ReceiverState.Pairing) pairingExpired()
        }
        return true
    }
}
