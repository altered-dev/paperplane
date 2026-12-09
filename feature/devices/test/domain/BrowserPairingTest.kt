package tv.airplay.devices.domain

import tv.airplay.browser.BrowserPairingRejected
import tv.airplay.browser.PairingFailure

import kotlin.test.*

class BrowserPairingTest {
    private var time = 0L
    private val gate = BrowserPinPairing({ time }) { "0042" }
    private val id = "1".repeat(32)
    private val peer = "192.168.3.8"
    private fun attempt(pin: String? = null, address: String = peer, required: Boolean = true) =
        gate.authorize(id,address,pin,required)

    @Test fun challengeIsPrivateToRequesterAndSingleUse() {
        assertFalse(attempt())
        assertFalse(attempt())
        assertEquals(PairingFailure.BUSY, assertFailsWith<BrowserPairingRejected> { attempt(address="192.168.3.9") }.reason)
        assertEquals(PairingFailure.EXPIRED, assertFailsWith<BrowserPairingRejected> { attempt("0042","192.168.3.9") }.reason)
        assertEquals(PairingFailure.WRONG_PIN, assertFailsWith<BrowserPairingRejected> { attempt("42") }.reason)
        assertTrue(attempt("0042"))
        assertEquals(PairingFailure.EXPIRED, assertFailsWith<BrowserPairingRejected> { attempt("0042") }.reason)
    }

    @Test fun cancellationExpiryAndOptionalPin() {
        val invite = gate.address("http://tv", false).substringAfter("#invite=")
        assertTrue(gate.authorize(id,peer,null,false,invite))
        assertNull(gate.pending())
        attempt()
        gate.cancel(id)
        assertEquals(PairingFailure.CANCELLED, assertFailsWith<BrowserPairingRejected> { attempt("0042") }.reason)
        assertEquals(PairingFailure.CANCELLED, assertFailsWith<BrowserPairingRejected> { attempt() }.reason)
        assertEquals(PairingFailure.CANCELLED, assertFailsWith<BrowserPairingRejected> { gate.checkPending(id,peer) }.reason)
        assertEquals(PairingFailure.EXPIRED, assertFailsWith<BrowserPairingRejected> { gate.checkPending(id,"192.168.3.9") }.reason)
        val fresh = "2".repeat(32)
        assertFalse(gate.authorize(fresh,peer,null,true))
        time = 120000
        assertNull(gate.pending())
        assertEquals(PairingFailure.EXPIRED, assertFailsWith<BrowserPairingRejected> { gate.checkPending(fresh,peer) }.reason)
    }

    @Test fun incorrectAttemptsAreThrottledAcrossChallenges() {
        attempt()
        repeat(5) { assertEquals(PairingFailure.WRONG_PIN, assertFailsWith<BrowserPairingRejected> { attempt("0000") }.reason) }
        gate.cancel(id)
        val fresh = "3".repeat(32)
        assertEquals(PairingFailure.RATE_LIMITED, assertFailsWith<BrowserPairingRejected> { gate.authorize(fresh,peer,null,true) }.reason)
        time = 60000
        assertFalse(gate.authorize(fresh,peer,null,true))
    }

    @Test fun invitationRequiresPossessionAndIsScopedExpiringAndSingleUse() {
        val origin = "http://tv"
        val invite = gate.address(origin, false).substringAfter("#invite=")
        val other = BrowserPinPairing({ time }) { "9999" }
        other.address(origin, false)
        assertFalse(other.authorize(id, peer, null, false, invite))
        assertFalse(attempt(required=false))
        assertTrue(gate.authorize(id, peer, null, false, invite))
        assertFalse(gate.authorize(id, peer, null, false, invite))
        val fresh = gate.address(origin, false).substringAfter("#invite=")
        time += 120_000L
        assertFalse(gate.authorize(id, peer, null, false, fresh))
        val rotated = gate.address(origin, false).substringAfter("#invite=")
        assertNotEquals(fresh, rotated)
        gate.clear()
        assertFalse(gate.authorize(id, peer, null, false, rotated))
    }

    @Test fun rememberedBrowserDoesNotConsumeAnotherBrowsersChallenge() {
        assertFalse(attempt())
        val saved = "2".repeat(32)
        assertTrue(gate.authorize(saved, peer, null, true, trusted = true))
        assertEquals(id, gate.pending()?.id)
        assertTrue(attempt("0042"))
    }

    @Test fun currentQrCanTakeOverAManualRequestButCannotInterruptAnotherScan() {
        val origin = "http://tv"
        val invite = gate.address(origin, true).substringAfter("#invite=")
        assertFalse(attempt())
        val scanner = "2".repeat(32)
        val scannerPeer = "192.168.3.9"
        assertFalse(gate.authorize(scanner, scannerPeer, null, true, invite))
        assertEquals(scanner, gate.pending()?.id)
        assertEquals(PairingFailure.BUSY,
            assertFailsWith<BrowserPairingRejected> { gate.authorize(id, peer, null, true, invite) }.reason)
        assertTrue(gate.authorize(scanner, scannerPeer, "0042", true))
    }

    @Test fun openingManualRequestsHasItsOwnRateLimit() {
        assertFalse(attempt())
        time = 45_000
        assertNull(gate.pending())
        val second = "2".repeat(32)
        assertFalse(gate.authorize(second, peer, null, true))
        time += 45_000
        val third = "3".repeat(32)
        assertEquals(PairingFailure.RATE_LIMITED, assertFailsWith<BrowserPairingRejected> {
            gate.authorize(third, peer, null, true)
        }.reason)
        time += 30_000
        assertFalse(gate.authorize(third, peer, null, true))
    }
}
