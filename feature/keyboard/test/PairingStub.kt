package tv.airplay.keyboard.android

import tv.airplay.browser.BrowserPairing
import tv.airplay.browser.BrowserPairingRejected
import tv.airplay.browser.PairingFailure
import tv.airplay.browser.PairingRequest

internal class PairingStub : BrowserPairing {
    private var request: PairingRequest? = null
    private var cancelled: String? = null

    override fun pending(): PairingRequest? = request

    override fun checkPending(id: String, peer: String): PairingRequest {
        if (cancelled == id) throw BrowserPairingRejected(PairingFailure.CANCELLED)
        return checkNotNull(request)
    }

    override fun address(origin: String, requirePin: Boolean): String =
        if (requirePin) origin else "$origin#invite=test-invitation"

    override fun authorize(id: String, peer: String, code: String?, required: Boolean, invite: String?, trusted: Boolean): Boolean {
        if (trusted || (!required && invite == "test-invitation")) return true
        if (code == null) {
            request = PairingRequest(id, peer, "0042", Long.MAX_VALUE)
            return false
        }
        if (code != "0042") throw BrowserPairingRejected(PairingFailure.WRONG_PIN)
        return true
    }

    override fun cancel(id: String) {
        cancelled = id
        request = null
    }

    override fun clear() {
        request = null
    }
}
