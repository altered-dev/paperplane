import kotlin.test.Test
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.Settings
import tv.airplay.receiver.ReceptionLifecycle

class ReceptionLifecycleTest {
    @Test fun verifiedHandoffAndBackgroundPresentation() {
        var ids = 0L
        val lifecycle = ReceptionLifecycle { ++ids }
        lifecycle.activate()
        val first = lifecycle.sessionId
        check(!lifecycle.presentIfHidden(visible = true))
        lifecycle.keepInBackground()
        check(!lifecycle.presentIfHidden(visible = false))
        lifecycle.ended(verified = true)
        lifecycle.activate()
        check(lifecycle.sessionId == first)
        check(lifecycle.presentIfHidden(visible = false))
        val firstItem = lifecycle.nextItem()
        lifecycle.ended(verified = false)
        lifecycle.activate()
        check(lifecycle.sessionId != first && lifecycle.nextItem() > firstItem)
    }

    @Test fun restartOnlyWhenIdleAndSettled() {
        val lifecycle = ReceptionLifecycle { 1L }
        val initial = Settings()
        val changed = initial.copy(name = "Second")
        lifecycle.restarted(initial)
        lifecycle.settingsChanged(100)
        check(!lifecycle.needsRestart(ReceiverState.Ready, changed, 699))
        lifecycle.connectionOpened()
        check(!lifecycle.needsRestart(ReceiverState.Ready, changed, 700))
        lifecycle.connectionClosed()
        check(!lifecycle.needsRestart(ReceiverState.Connected("sender"), changed, 700))
        check(lifecycle.needsRestart(ReceiverState.Ready, changed, 700))
        lifecycle.restarted(changed)
        check(!lifecycle.needsRestart(ReceiverState.Ready, changed, 900))
    }
}
