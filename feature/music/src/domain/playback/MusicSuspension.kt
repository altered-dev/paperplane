package tv.airplay.music.domain.playback

import tv.airplay.domain.SenderPlayback

/** Type-96 TEARDOWN stops the RTP stream on iOS pause. Keep its item while the route is alive. */
class MusicSuspension(private val now: () -> Long) {
    private var suspendedAt: Long? = null
    private var lostPeerAt: Long? = null
    private var noAudioSince: Long? = null
    private var lastNonPause: Long? = null
    private var lastPauseEvidence: Long? = null
    val suspended get() = suspendedAt != null

    fun streamStarted() {
        suspendedAt = null
        lostPeerAt = null
        noAudioSince = null
        lastNonPause = null
        lastPauseEvidence = null
    }

    fun streamStopped() {
        if (!suspended) suspendedAt = now()
    }

    fun reported(state: SenderPlayback) {
        if (state == SenderPlayback.PAUSED) {
            lastPauseEvidence = now()
            noAudioSince = null
            lastNonPause = null
        } else if (suspended) {
            // A playing or stopped sender that does not reopen RTP has left this receiver.
            if (noAudioSince == null) noAudioSince = now()
            lastNonPause = now()
        }
    }

    fun shouldEnd(verified: Boolean, connections: Int): Boolean {
        val since = suspendedAt ?: return false
        val time = now()
        if (verified || connections > 0) lostPeerAt = null
        else if (lostPeerAt == null) lostPeerAt = time
        return lostPeerAt?.let { time - it >= 6_000 } == true ||
            noAudioSince?.let { (lastNonPause ?: it) - it >= 10_000 } == true ||
            // An auxiliary socket alone cannot keep an abandoned item forever.
            !verified && time - maxOf(since, lastPauseEvidence ?: since) >= 90_000
    }
}
