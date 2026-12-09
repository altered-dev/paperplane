package tv.airplay.devices.domain

import java.util.UUID
import tv.airplay.browser.BrowserPairing
import tv.airplay.browser.BrowserPairingRejected
import tv.airplay.browser.PairingFailure
import tv.airplay.browser.PairingRequest

internal class BrowserPinPairing(private val now: () -> Long, private val newPin: () -> String) : BrowserPairing {
    private var current: PairingRequest? = null
    private var currentFromQr = false
    private var invitation: String? = null
    private var invitationExpires = 0L
    private val cancelled = linkedMapOf<Pair<String,String>,Long>()
    private val failures = ArrayDeque<Pair<String, Long>>()
    private val openings = ArrayDeque<Pair<String, Long>>()

    override fun pending(): PairingRequest? {
        if (current?.let { now() >= it.expires } == true) current = null
        return current
    }

    private fun checkCancellation(id: String, peer: String) {
        cancelled.entries.removeAll { it.value <= now() }
        requirePairing((id to peer) !in cancelled, PairingFailure.CANCELLED)
    }

    override fun checkPending(id: String, peer: String): PairingRequest {
        checkCancellation(id,peer)
        return pending()?.takeIf { it.id == id && it.peer == peer } ?: throw BrowserPairingRejected(PairingFailure.EXPIRED)
    }

    override fun address(origin: String, requirePin: Boolean): String {
        if (origin.isEmpty()) return origin
        if (invitation == null || now() >= invitationExpires) {
            invitation = UUID.randomUUID().toString()
            invitationExpires = now() + 120_000L
        }
        return "$origin#invite=$invitation"
    }

    override fun authorize(id: String, peer: String, code: String?, required: Boolean, invite: String?,
                           trusted: Boolean): Boolean {
        requirePairing(ID.matches(id), PairingFailure.INVALID_ID)
        checkCancellation(id,peer)
        if (trusted) {
            if (pending()?.let { it.id == id && it.peer == peer } == true) current = null
            return true
        }
        val time = now()
        while (failures.firstOrNull()?.let { time - it.second >= 60000 } == true) failures.removeFirst()
        val fromQr = invite != null && invite == invitation && time < invitationExpires
        if (!required && fromQr) {
            clear()
            return true
        }
        requirePairing(failures.size < 30 && failures.count { it.first == peer } < 5, PairingFailure.RATE_LIMITED)
        if (code == null) {
            val active = pending()
            if (active?.id == id && active.peer == peer) return false
            // A scan of the current TV QR can take over a slot opened by typing the address.
            requirePairing(active == null || (fromQr && !currentFromQr), PairingFailure.BUSY)
            if (!fromQr) {
                while (openings.firstOrNull()?.let { time - it.second >= OPENING_WINDOW } == true) openings.removeFirst()
                requirePairing(openings.size < 8 && openings.count { it.first == peer } < 2, PairingFailure.RATE_LIMITED)
                openings.addLast(peer to time)
            }
            currentFromQr = fromQr
            current = PairingRequest(id, peer, newPin(), time + if (fromQr) 120_000L else 45_000L)
            return false
        }
        val active = checkPending(id, peer)
        if (code != active.pin) {
            failures.add(peer to time)
            throw BrowserPairingRejected(PairingFailure.WRONG_PIN)
        }
        clear()
        return true
    }

    override fun cancel(id: String) {
        val request = pending()?.takeIf { it.id == id } ?: return
        if (cancelled.size >= 32) cancelled.remove(cancelled.keys.first())
        cancelled[id to request.peer] = now() + 120000
        current = null
    }

    override fun clear() {
        current = null
        invitation = null
    }

    private fun requirePairing(condition: Boolean, failure: PairingFailure) {
        if (!condition) throw BrowserPairingRejected(failure)
    }

    private companion object {
        const val OPENING_WINDOW = 120_000L
        val ID = Regex("[a-fA-F0-9]{32}")
    }
}
