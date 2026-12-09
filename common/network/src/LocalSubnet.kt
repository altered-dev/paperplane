package tv.airplay.network

import java.net.Inet4Address

/** Prefix of the directly connected IPv4 interface used by the listener. */
class LocalSubnet(address: Inet4Address, prefixLength: Int) {
    init { require(prefixLength in 1..32) }
    private val mask = -1 shl (32 - prefixLength)
    private val network = address.address.fold(0) { acc, byte -> (acc shl 8) or (byte.toInt() and 255) } and mask

    fun contains(peer: String): Boolean {
        val parts = peer.split('.')
        if (parts.size != 4) return false
        var value = 0
        for (part in parts) {
            if (part.length !in 1..3 || part.any { it !in '0'..'9' }) return false
            val octet = part.toInt()
            if (octet > 255) return false
            value = (value shl 8) or octet
        }
        return (value and mask) == network
    }
}
