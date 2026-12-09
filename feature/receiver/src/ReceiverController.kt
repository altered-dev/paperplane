package tv.airplay.receiver

import tv.airplay.domain.*

/** State and UI subscriptions are confined to the application's main thread. */
internal class ReceiverController(private val store: SettingsStore) {
    var state: ReceiverState = ReceiverState.Disabled
        private set
    var settings = store.load()
        private set
    private val observers = mutableSetOf<(ReceiverState) -> Unit>()
    private var generation = 0
    private var verified = false
    val hasActiveConnection get() = verified || state is ReceiverState.Active || state is ReceiverState.Pairing
    private var sender = ""
    private val waiting get() = if (verified) ReceiverState.Connected(sender) else ReceiverState.Ready

    fun subscribe(observer: (ReceiverState) -> Unit): () -> Unit {
        observers.add(observer)
        observer(state)
        return { observers.remove(observer) }
    }

    fun configure(next: Settings) {
        require(next.name.isNotBlank())
        store.save(next)
        settings = next
        observers.toList().forEach { it(state) }
    }

    fun starting(): Int {
        val attempt = ++generation
        sender = ""
        verified = false
        publish(ReceiverState.Starting)
        return attempt
    }

    fun deviceNameChanged() {
        if (!settings.usesDeviceName) return
        val next = store.load()
        if (next == settings) return
        settings = next
        observers.toList().forEach { it(state) }
    }

    fun accepts(generation: Int) = this.generation == generation

    fun disabled() {
        sender = ""
        verified = false
        ++generation
        publish(ReceiverState.Disabled)
    }

    fun ready() {
        if (state is ReceiverState.Starting) publish(waiting)
    }

    fun connection(connected: Boolean) {
        verified = connected
        if (!connected && state !is ReceiverState.Active) sender = ""
        if (state == ReceiverState.Ready || state is ReceiverState.Connected ||
            connected && state is ReceiverState.Pairing) publish(waiting)
    }

    fun senderName(name: String) {
        val clean = name.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }.trim().take(96)
        if (clean.isNotEmpty()) updateSender(clean)
    }

    fun clearSender() = updateSender("")

    private fun updateSender(next: String) {
        if (next == sender) return
        sender = next
        when (val current = state) {
            is ReceiverState.Connected -> publish(current.copy(senderName = next))
            is ReceiverState.Pairing -> publish(current.copy(senderName = next))
            is ReceiverState.Active -> publish(current.copy(senderName = next))
            else -> Unit
        }
    }

    fun pairing(code: String) {
        if (state !is ReceiverState.Active) {
            publish(ReceiverState.Pairing(code, sender))
        }
    }

    fun active(mode: Mode, frameSize: FrameSize? = null) {
        val current = state as? ReceiverState.Active
        if (current?.mode != mode) publish(ReceiverState.Active(mode, frameSize = frameSize, senderName = sender))
        else if (frameSize != null) publish(current.copy(frameSize = frameSize))
    }

    fun track(transform: (Track) -> Track) {
        val current = state as? ReceiverState.Active ?: return
        if (current.mode == Mode.MUSIC) publish(current.copy(track = transform(current.track)))
    }

    fun musicControls(available: Boolean) {
        val current = state as? ReceiverState.Active ?: return
        if (current.mode == Mode.MUSIC) publish(current.copy(musicControls = available))
    }

    fun ended(mode: Mode? = null) {
        val current = state
        if (current is ReceiverState.Active && (mode == null || current.mode == mode) ||
            current is ReceiverState.Pairing && mode == null
        ) {
            if (!verified) sender = ""
            publish(waiting)
        }
    }

    fun fail(message: String, listening: Boolean = false) = publish(ReceiverState.Error(message, listening))

    fun dismissPlaybackError() {
        if ((state as? ReceiverState.Error)?.listening == true) publish(waiting)
    }

    private fun publish(next: ReceiverState) {
        if (state == next) return
        state = next
        observers.toList().forEach { it(next) }
    }
}
