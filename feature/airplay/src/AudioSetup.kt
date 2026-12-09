package tv.airplay.protocol

internal enum class AudioProfile(val cushionMs: Int, val outputFrames: Int, val lowLatency: Boolean) {
    SCREEN(40, 0, true),
    MUSIC(700, 4096, false);

    companion object {
        fun forStream(screen: Boolean) = if (screen) SCREEN else MUSIC
    }
}

/** One instance per native server. Teardown drains SETUP without holding a lock needed by an RTP thread. */
internal class AudioSetup(private val configure: (AudioProfile) -> Boolean) {
    enum class Announcement { READY, FAILED, CLOSED }
    @Volatile var profile: AudioProfile? = null
        private set
    private var closed = false

    /** UxPlay invokes this synchronously before creating the first RTP audio thread. */
    @Synchronized fun announce(initial: AudioProfile, setFormat: () -> Unit): Announcement {
        if (closed) return Announcement.CLOSED
        if (profile != null) return Announcement.READY
        if (!apply(initial)) {
            closed = true
            return Announcement.FAILED
        }
        setFormat()
        return Announcement.READY
    }

    @Synchronized fun prepareOutput(wanted: AudioProfile): Boolean =
        !closed && profile != null && apply(wanted)

    @Synchronized fun close() { closed = true }

    private fun apply(wanted: AudioProfile): Boolean {
        if (wanted == profile) return true
        if (!configure(wanted)) return false
        profile = wanted
        return true
    }
}
