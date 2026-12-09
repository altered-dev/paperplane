package tv.airplay.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DacpPeerHandoffTest {
    @Test
    fun earlyHeadersAreDeliveredOnceToTheirVerifiedPeer() {
        val handoff = DacpPeerHandoff { 0L }
        handoff.offer("192.0.2.10", "A1", "1234")
        assertNull(handoff.take("192.0.2.11"))
        assertEquals("A1", handoff.take("192.0.2.10")?.id)
        assertNull(handoff.take("192.0.2.10"))
    }

    @Test
    fun reconnectCannotTakeAnExpiredOffer() {
        var time = 0L
        val handoff = DacpPeerHandoff { time }
        handoff.offer("192.0.2.10", "A1", "1234")
        time = 90_000L
        assertNull(handoff.take("192.0.2.10"))
    }

    @Test
    fun dualStackEndpointRequiresTheCredentialsOfferedByTheAuthenticatedPeer() {
        val handoff = DacpPeerHandoff { 0L }
        val peer = "2001:db8::1"
        handoff.offer(peer, "AB", "42")
        handoff.selectVerified(peer, handoff.take(peer))
        val resolved: (DacpPeerHandoff.Credentials) -> Boolean = { it.id == "AB" && it.token == "42" }
        assertTrue(handoff.route(addressMatches = false, resolved).allowed)
        assertFalse(handoff.route(addressMatches = true) { false }.allowed)
        assertFalse(handoff.acceptsUnscoped("AB", "41"))
        assertTrue(handoff.acceptsUnscoped("ab", "42"))
        handoff.forget()
        assertFalse(handoff.route(addressMatches = true, resolved).allowed)
        handoff.selectVerified("2001:db8::2", null)
        assertFalse(handoff.route(addressMatches = false, resolved).allowed)
        assertTrue(handoff.route(addressMatches = true, resolved).allowed)
        handoff.offer(peer, "AB", "42")
        assertFalse(handoff.route(addressMatches = false, resolved).allowed)
    }
}
