package tv.airplay.airplay.data

import android.os.SystemClock
import tv.airplay.protocol.DacpController
import tv.airplay.protocol.DacpPeerHandoff
import tv.airplay.protocol.SenderDiscovery
import tv.airplay.protocol.numericPeerAddress
import java.net.InetAddress

/** Binds DACP credentials and asynchronously resolved names to the current sender. */
class AirPlayPeer(
    private val discovery: SenderDiscovery,
    private val dacp: DacpController,
    private val updateMetadataSender: (String?) -> Unit,
    private val current: () -> Boolean,
    private val senderChanged: (replacing: Boolean) -> Unit,
    private val senderName: (String) -> Unit,
    private val device: AirPlayDevice,
) {
    private val handoff = DacpPeerHandoff(SystemClock::elapsedRealtime)
    private var address = ""
    private var numericAddress: InetAddress? = null
    val remoteRoute get() = if (current()) handoff.route(dacp.targetsPeer(numericAddress), dacp::targetsCredentials) else null
    private var nameRank = 0

    fun name(value: String, rank: Int) {
        if (value.isBlank() || rank < nameRank) return
        nameRank = rank
        senderName(value)
        device.named(value)
        if (rank == 3) discovery.cancel()
    }

    fun select(next: String) {
        val early = handoff.take(next)
        if (next != address) {
            nameRank = 0
            senderChanged(address.isNotEmpty())
            address = next
            device.select(next)
            numericAddress = numericPeerAddress(next)
            updateMetadataSender(next)
            discovery.lookup(next) { value ->
                if (current() && address == next) name(value, 2)
            }
        }
        handoff.selectVerified(next, early)
        early?.let { dacp.update(it.id, it.token) }
    }

    fun remote(peer: String, id: String, token: String) {
        handoff.offer(peer, id, token)?.let { dacp.update(it.id, it.token) }
    }

    fun unscopedRemote(id: String, token: String, mirroring: Boolean) {
        if (!mirroring || handoff.acceptsUnscoped(id, token)) dacp.update(id, token)
    }

    fun forget() {
        device.end()
        handoff.forget()
        address = ""
        numericAddress = null
        nameRank = 0
        discovery.cancel()
        updateMetadataSender(null)
        dacp.reset()
    }
}
