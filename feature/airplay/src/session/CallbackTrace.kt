package tv.airplay.airplay.session

import tv.airplay.diagnostics.PlaybackTrace

import java.util.concurrent.atomic.AtomicLong
import tv.airplay.receiver.ReceiverDispatch

/** One instance per native listener. The listener can outlive its open dispatch gate. */
internal class CallbackTrace(private val gate: ReceiverDispatch) {
    private val listener = nextListener.incrementAndGet()
    private val sequence = AtomicLong()
    val open get() = gate.open

    init {
        PlaybackTrace.event("RX · listener") { "listener=$listener attached" }
    }

    fun received(name: String, detail: () -> String = { "" }): Long {
        if (!PlaybackTrace.enabled) return 0
        val id = sequence.incrementAndGet()
        PlaybackTrace.event("RX · $name") {
            "listener=$listener cb=$id gate=${if (open) "open" else "closed"} ${detail()}"
        }
        return id
    }

    fun dispatch(name: String, id: Long, result: String) {
        PlaybackTrace.event("DISPATCH · $name") { "listener=$listener cb=$id $result" }
    }

    fun post(name: String, detail: () -> String = { "" }, action: () -> Unit) {
        postReceived(name, received(name, detail), action)
    }

    fun postReceived(name: String, id: Long, action: () -> Unit) {
        if (id == 0L) {
            gate.post(action = action)
            return
        }
        gate.postChecked(onClosed = { queued ->
            dispatch(name, id, if (queued) "dropped: listener closed while queued" else "dropped: stale at submission")
        }) {
            dispatch(name, id, "main entered")
            action()
        }
    }

    fun whileOpen(name: String, detail: () -> String, action: (Long) -> Unit) {
        val id = received(name, detail)
        var entered = false
        gate.whileOpen {
            entered = true
            dispatch(name, id, "receiver entered")
            action(id)
        }
        if (!entered) dispatch(name, id, "dropped: stale listener")
    }

    fun whileOpen(action: () -> Unit) = gate.whileOpen(action)

    fun engine(name: String, detail: String) {
        PlaybackTrace.event("ENGINE · $name") { "listener=$listener gate=${if (open) "open" else "closed"} $detail" }
    }

    companion object {
        private val nextListener = AtomicLong()
    }
}
