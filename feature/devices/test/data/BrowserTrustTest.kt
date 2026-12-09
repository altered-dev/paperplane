package tv.airplay.devices.data

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BrowserTrustTest {
    @Test fun rememberedTrustExpiresOnTheServerAndOldRecordsRequirePairing() {
        var time = 10_000L
        var entry: String? = null
        val trust = StoredBrowserTrust("files", { entry }, { time }) { _, saved -> entry = saved }
        val proof = trust.remember("device").substringAfter('=').substringBefore(';')
        val issued = entry
        time += 31_536_000_000L - 1
        assertTrue(trust.recognizes("device", proof))
        time++
        assertFalse(trust.recognizes("device", proof))
        time = 10_000L
        entry = issued?.substringAfter(':')
        assertFalse(trust.recognizes("device", proof))
    }

    @Test fun onlyPersistedProofForThisDeviceAndServiceCanResumeUntilRevoked() {
        val entries = mutableMapOf<String, String>()
        fun trust(service: String) = StoredBrowserTrust(service, { entries["$service:$it"] }) { id, digest ->
            val key = "$service:$id"
            if (digest == null) entries.remove(key) else entries[key] = digest
        }
        val files = trust("files")
        val browser = BrowserDevice.identify(null, "iPhone", "", false)
        val other = BrowserDevice.identify(null, "iPhone", "", false)
        assertFalse(files.recognizes(browser.id, browser.cookie))
        val cookie = files.remember(browser.id)
        val proof = cookie.substringAfter('=').substringBefore(';')
        assertTrue("HttpOnly" in cookie && "SameSite=Strict" in cookie)
        assertNotEquals(proof, entries["files:${browser.id}"])
        assertTrue(trust("files").recognizes(browser.id, proof))
        assertFalse(files.recognizes(other.id, proof))
        assertFalse(trust("keyboard").recognizes(browser.id, proof))
        files.forget(browser.id)
        assertFalse(trust("files").recognizes(browser.id, proof))
    }
}
