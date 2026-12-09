package tv.airplay.receiver

import tv.airplay.domain.Mode
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.Settings

/** Main-thread policy for one listening receiver, independent of the activity and native engine. */
internal class ReceptionLifecycle(private val newSessionId: () -> Long) {
    var sessionId = 0L
        private set
    var itemId = 0L
        private set
    var connections = 0
        private set
    private var presented = false
    private var advertised = Settings()
    private var settingsDueAt = 0L

    fun restarted(settings: Settings) {
        advertised = settings
        connections = 0
        leaveSender()
    }

    fun settingsChanged(now: Long) {
        settingsDueAt = now + 600
    }

    fun needsRestart(state: ReceiverState, settings: Settings, now: Long): Boolean =
        state == ReceiverState.Ready && connections == 0 && now >= settingsDueAt &&
            (settings.name != advertised.name || settings.pin != advertised.pin)

    fun connectionOpened() { connections++ }
    fun connectionClosed() { connections = (connections - 1).coerceAtLeast(0) }
    fun activate() { if (sessionId == 0L) sessionId = newSessionId() }
    fun nextItem(): Long = ++itemId

    fun leaveSender() {
        sessionId = 0L
        presented = false
    }

    fun ended(verified: Boolean) {
        presented = false
        if (!verified) leaveSender()
    }

    fun presentIfHidden(visible: Boolean): Boolean {
        if (visible || presented) return false
        presented = true
        return true
    }

    fun keepInBackground() { presented = true }
}
