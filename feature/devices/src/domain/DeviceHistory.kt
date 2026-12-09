package tv.airplay.devices.domain

import tv.airplay.device.DeviceMethod
import tv.airplay.device.DevicePlatform
import tv.airplay.device.SavedDevice

/** Persistent presentation information only. Live sessions and peer addresses stay in memory. */
internal data class DeviceRecord(val device: SavedDevice, val identities: Set<String>)

internal class DeviceHistory(initial: List<DeviceRecord>, private val now: () -> Long) {
    private val saved = initial.associateByTo(linkedMapOf()) { it.device.id }
    private data class Session(val method: DeviceMethod, val id: String)
    private data class Presence(val identity: String, val peer: String)
    private val sessions = mutableMapOf<Session, Presence>()

    fun records(): List<DeviceRecord> = saved.values.toList()

    fun snapshot(): List<SavedDevice> = saved.values.map { record ->
        val active = sessions.filterValues { it.identity in record.identities }.keys.mapTo(mutableSetOf()) { it.method }
        record.device.copy(active = active)
    }.sortedWith(compareByDescending<SavedDevice> { it.active.isNotEmpty() }.thenByDescending { it.lastSeen }.thenBy { it.id })

    fun connect(method: DeviceMethod, session: String, identity: String, peer: String, name: String, platform: DevicePlatform) {
        val key = Session(method, session)
        val previous = sessions.put(key, Presence(identity, peer))
        val known = record(identity)
        // A web cookie identifies a browser profile. A verified AirPlay key identifies
        // a sender. Associate the two only during an unambiguous simultaneous LAN session.
        val other = if (platform in setOf(DevicePlatform.IOS, DevicePlatform.MACOS) && peer.isNotEmpty()) {
            val nearby = sessions.values.filter { it.peer == peer }.mapNotNull { record(it.identity) }.distinctBy { it.device.id }
            val opposite = nearby.filter { r -> r.device.platform == platform &&
                r.identities.none { sameProtocol(it, identity) } }
            opposite.singleOrNull()?.takeIf { candidate ->
                nearby.none { it != known && it != candidate && it.device.platform == platform } &&
                    (known == null || known.identities.none { own -> candidate.identities.any { sameProtocol(own, it) } })
            }
        } else null
        val base = known ?: other
        val identities = base?.identities.orEmpty() + other?.identities.orEmpty() + identity
        if (other != null && known != null) saved.remove(other.device.id)
        val id = base?.device?.id ?: identity
        val prior = base?.device
        val airName = listOfNotNull(known, other).firstOrNull { r -> r.identities.any { it.startsWith("air:") } }?.device?.name
        val display = when {
            method == DeviceMethod.AIRPLAY && name.isNotBlank() && name != "AirPlay" -> name
            !airName.isNullOrBlank() && airName != "AirPlay" -> airName
            name.isNotBlank() && name != "AirPlay" -> name
            else -> prior?.name ?: "AirPlay"
        }
        val continuing = prior?.takeIf { previous?.identity == identity }
        val current = SavedDevice(id, display, platform.takeUnless { it == DevicePlatform.OTHER } ?: prior?.platform ?: platform,
            continuing?.lastSeen ?: now(), emptySet(), continuing?.lastMethod ?: method)
        saved[id] = DeviceRecord(current, identities)
    }

    fun disconnect(method: DeviceMethod, session: String) {
        val identity = sessions.remove(Session(method, session))?.identity ?: return
        val old = record(identity) ?: return
        saved[old.device.id] = old.copy(device = old.device.copy(lastSeen = now(), lastMethod = method))
    }

    fun identities(id: String): Set<String> = saved[id]?.identities.orEmpty()

    fun forgetIfIdle(id: String) {
        val identities = identities(id)
        if (sessions.values.none { it.identity in identities }) saved.remove(id)
    }

    private fun record(identity: String) = saved.values.firstOrNull { identity in it.identities }

    private fun sameProtocol(first: String, second: String) = first.substringBefore(':') == second.substringBefore(':')
}
