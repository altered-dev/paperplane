package tv.airplay.receiver

/** One gate per engine start. Closing it also invalidates work already queued on the main thread. */
internal class CallbackGate(private val dispatch: (Long, () -> Unit) -> Unit) : ReceiverDispatch {
    @Volatile override var open = true
        private set

    override fun postChecked(delay: Long, onClosed: (Boolean) -> Unit, action: () -> Unit) {
        if (open) dispatch(delay) { if (open) action() else onClosed(true) }
        else onClosed(false)
    }

    /** Native mirror callbacks can race teardown from the main thread. */
    @Synchronized override fun whileOpen(action: () -> Unit) {
        if (open) action()
    }

    @Synchronized fun close() { open = false }
}
