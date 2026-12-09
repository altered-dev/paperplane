package tv.airplay.airplay.data

import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import tv.airplay.protocol.numericPeerAddress
import tv.airplay.device.DeviceConnections
import tv.airplay.device.DeviceMethod
import tv.airplay.device.DevicePlatform

/** Sender metadata belongs to the verified peer of this listening generation. */
class AirPlayDevice(private val devices: DeviceConnections) {
    private val forgotten = ConcurrentHashMap.newKeySet<String>()
    private var session = ""
    private var identity = ""
    private var address = ""
    private var platform = DevicePlatform.OTHER
    private var name = ""

    fun select(peer: String) {
        if (peer != address) {
            end()
            address = peer
        }
    }

    fun verified(message: String) {
        val parts = message.split('|', limit = 3)
        if (parts.size != 3 || parts[0] != address || parts[1].length !in 42..44) return
        val id = fingerprint(parts[1])
        if (id != identity) {
            if (session.isNotEmpty()) {
                devices.disconnected(DeviceMethod.AIRPLAY, session)
                name = ""
            }
            identity = id
            platform = DevicePlatform.OTHER
            session = UUID.randomUUID().toString()
        }
        when (parts[2]) {
            "Mac" -> platform = DevicePlatform.MACOS
            "iPhone", "iPad", "iPod" -> platform = DevicePlatform.IOS
        }
        report()
    }

    fun named(value: String) {
        val clean = value.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }.trim().take(96)
        if (clean.isBlank() || clean == name) return
        name = clean
        report()
    }

    private fun report() {
        if (identity.isEmpty()) return
        val peer = numericPeerAddress(address)?.hostAddress ?: return
        devices.connected(DeviceMethod.AIRPLAY, session, identity, peer, name.ifEmpty { "AirPlay" }, platform)
    }

    fun end() {
        if (session.isNotEmpty()) devices.disconnected(DeviceMethod.AIRPLAY, session)
        session = ""
        identity = ""
        address = ""
        name = ""
        platform = DevicePlatform.OTHER
    }

    fun forget(id: String): Boolean {
        forgotten.add(id)
        return id == identity
    }

    // Both JNI calls can arrive on the RAOP worker. No receiver callbacks or I/O on that thread.
    fun paired(key: String) { forgotten.remove(fingerprint(key)) }
    fun allows(key: String) = fingerprint(key) !in forgotten

    private fun fingerprint(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.US_ASCII))
        return "air:" + android.util.Base64.encodeToString(digest, android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE)
    }
}
