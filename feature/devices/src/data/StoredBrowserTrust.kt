package tv.airplay.devices.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import tv.airplay.browser.BrowserTrust

/** Persistent, service-specific proof for opening a new browser session. */
internal class StoredBrowserTrust(
    override val cookieName: String,
    private val read: (String) -> String?,
    private val now: () -> Long = System::currentTimeMillis,
    private val write: (String, String?) -> Unit,
) : BrowserTrust {
    private val random = SecureRandom()
    private val base64 = Base64.getUrlEncoder().withoutPadding()

    override fun recognizes(deviceId: String, proof: String?): Boolean {
        if (proof == null || !PROOF.matches(proof)) return false
        val saved = read(deviceId) ?: return false
        val issued = saved.substringBefore(':').toLongOrNull() ?: return false
        val time = now()
        if (time < issued || time - issued >= TRUST_MILLIS) return false
        val hash = saved.substringAfter(':')
        return MessageDigest.isEqual(hash.toByteArray(Charsets.US_ASCII), digest(proof).toByteArray(Charsets.US_ASCII))
    }

    override fun remember(deviceId: String): String {
        val proof = base64.encodeToString(ByteArray(32).also(random::nextBytes))
        write(deviceId, "${now()}:${digest(proof)}")
        return "$cookieName=$proof; Path=/; Max-Age=$TRUST_SECONDS; HttpOnly; SameSite=Strict"
    }

    override fun forget(deviceId: String) = write(deviceId, null)

    private fun digest(proof: String): String =
        base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(proof.toByteArray(Charsets.US_ASCII)))

    private companion object {
        const val TRUST_SECONDS = 31_536_000L
        const val TRUST_MILLIS = TRUST_SECONDS * 1000
        val PROOF = Regex("[A-Za-z0-9_-]{43}")
    }
}
