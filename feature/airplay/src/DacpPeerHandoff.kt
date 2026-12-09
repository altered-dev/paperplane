package tv.airplay.protocol

/** Keeps control credentials in memory until the receiver knows the authenticated peer. */
class DacpPeerHandoff(private val now: () -> Long) {
    class Credentials(val id: String, val token: String)

    private class Offer(val credentials: Credentials, val receivedAt: Long)
    private val pending = LinkedHashMap<String, Offer>()
    private var verifiedPeer: String? = null
    private var bound: Credentials? = null

    data class Route(val authenticated: Boolean, val hasOffer: Boolean, val identityMatches: Boolean,
                     val addressMatches: Boolean) {
        val allowed get() = authenticated && if (hasOffer) identityMatches else addressMatches
    }

    fun route(addressMatches: Boolean, matches: (Credentials) -> Boolean) =
        Route(verifiedPeer != null, bound != null, bound?.let(matches) == true, addressMatches)

    /** A later anonymous RTP callback must not replace credentials supplied by the verified peer. */
    fun acceptsUnscoped(id: String, token: String): Boolean =
        bound?.let { it.id.equals(id, ignoreCase = true) && it.token == token } ?: true

    fun selectVerified(peer: String, early: Credentials?) {
        if (verifiedPeer != peer) bound = null
        verifiedPeer = peer
        if (early != null) bound = early
    }

    fun forget() {
        verifiedPeer = null
        bound = null
        pending.clear()
    }

    fun offer(peer: String, id: String, token: String): Credentials? {
        val credentials = Credentials(id, token)
        if (peer == verifiedPeer) {
            bound = credentials
            return credentials
        }
        pending.remove(peer)
        if (pending.size == 3) pending.remove(pending.keys.first())
        pending[peer] = Offer(credentials, now())
        return null
    }

    fun take(peer: String): Credentials? {
        val time = now()
        pending.entries.removeAll { time - it.value.receivedAt >= 90_000 }
        return pending.remove(peer)?.credentials
    }
}
