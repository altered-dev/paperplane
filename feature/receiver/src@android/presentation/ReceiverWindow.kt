package tv.airplay.receiver.presentation

import android.os.Bundle
import tv.airplay.domain.ReceiverStart
import tv.airplay.domain.ReceiverState
import tv.airplay.receiver.session.ReceiverRepository

/** Tracks a window opened by an incoming session so it closes when that session ends. */
class ReceiverWindow(
    private val sessions: ReceiverRepository,
    private val receiver: ReceiverStart,
    private val close: () -> Unit,
    private val background: () -> Unit,
) {
    private var openedForSession = false
    private var sessionWasVisible = false

    fun restore(state: Bundle?, fromSession: Boolean) {
        openedForSession = state?.getBoolean("launchedForSession") ?: fromSession
        sessionWasVisible = state?.getBoolean("sessionWasVisible") ?: false
    }

    fun save(state: Bundle) {
        state.putBoolean("launchedForSession", openedForSession)
        state.putBoolean("sessionWasVisible", sessionWasVisible)
    }

    fun opened(fromSession: Boolean) {
        openedForSession = fromSession
        sessionWasVisible = false
        observe(sessions.receiverState)
    }

    fun started() {
        sessions.screenStarted()
        receiver.requestStart()
    }

    fun stopped(changingConfigurations: Boolean) = sessions.screenStopped(changingConfigurations)

    fun observe(state: ReceiverState) {
        if (!openedForSession) return
        when (state) {
            is ReceiverState.Active, is ReceiverState.Pairing, is ReceiverState.Connected -> sessionWasVisible = true
            else -> if (sessionWasVisible) close()
        }
    }

    fun leaveMusic(sessionId: Long) {
        if (!sessions.keepMusicInBackground(sessionId)) return
        if (openedForSession) close() else background()
    }
}
