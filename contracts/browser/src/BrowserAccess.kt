package tv.airplay.browser

data class BrowserProfile<Platform>(
    val id: String,
    val cookie: String,
    val setCookie: String,
    val name: String,
    val platform: Platform,
)

data class PairingRequest(val id: String, val peer: String, val pin: String, val expires: Long)

enum class PairingFailure { INVALID_ID, CANCELLED, EXPIRED, WRONG_PIN, BUSY, RATE_LIMITED }

class BrowserPairingRejected(val reason: PairingFailure) : RuntimeException(reason.name)

interface BrowserPairing {
    fun pending(): PairingRequest?
    fun checkPending(id: String, peer: String): PairingRequest
    fun address(origin: String, requirePin: Boolean): String
    fun authorize(
        id: String,
        peer: String,
        code: String?,
        required: Boolean,
        invite: String? = null,
        trusted: Boolean = false,
    ): Boolean
    fun cancel(id: String)
    fun clear()
}

interface BrowserTrust {
    val cookieName: String
    fun recognizes(deviceId: String, proof: String?): Boolean
    fun remember(deviceId: String): String
    fun forget(deviceId: String)
}

interface BrowserAccess<Platform> {
    val profileCookieName: String
    fun identify(cookie: String?, userAgent: String?, clientLabel: String, desktopIPad: Boolean): BrowserProfile<Platform>
    fun pairing(now: () -> Long, newPin: () -> String): BrowserPairing
    fun trust(cookieName: String, read: (String) -> String?, write: (String, String?) -> Unit): BrowserTrust
}
