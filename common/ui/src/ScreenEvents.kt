package tv.airplay.presentation

import androidx.annotation.MainThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed class EffectDelivery<Effect> {
    abstract val effects: Flow<Effect>
    abstract fun offer(effect: Effect)
}

class TransientFeedback<Effect> : EffectDelivery<Effect>() {
    private val pulses = MutableSharedFlow<Effect>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val effects: Flow<Effect> = pulses
    override fun offer(effect: Effect) {
        pulses.tryEmit(effect)
    }
}

/** Each distinct destination stays pending until the active UI finishes handling it. */
class PendingDestinations<Effect : Enum<Effect>> : EffectDelivery<Effect>() {
    private val pending = MutableStateFlow(emptyList<Effect>())
    private val consumer = Mutex()

    override val effects: Flow<Effect> = flow {
        consumer.withLock {
            pending.collect { destinations ->
                val destination = destinations.firstOrNull() ?: return@collect
                emit(destination)
                pending.update { it - destination }
            }
        }
    }

    override fun offer(effect: Effect) {
        pending.update { if (effect in it) it else it + effect }
    }
}

/** Main-thread queue. A command separates the snapshots before it from the snapshots after it. */
class ScreenEvents(scope: CoroutineScope) : AutoCloseable {
    private class Message(val snapshot: Boolean, val apply: () -> Unit)

    private val mailbox = ArrayDeque<Message>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var reducing = false
    private var closed = false

    init {
        scope.launch {
            for (signal in wake) drain()
        }
    }

    @MainThread
    fun post(block: () -> Unit) = submit(Message(snapshot = false, apply = block))

    @MainThread
    fun latest(block: () -> Unit) = submit(Message(snapshot = true, apply = block))

    private fun submit(message: Message) {
        if (closed) return
        if (message.snapshot && mailbox.lastOrNull()?.snapshot == true) mailbox.removeLast()
        mailbox.addLast(message)
        if (reducing) return
        // The producer is the UI thread. At the high-water mark it helps the same actor drain
        // its FIFO before accepting more input. Synchronous replies join the tail.
        if (mailbox.size >= DRAIN_THRESHOLD) drain() else wake.trySend(Unit)
    }

    private fun drain() {
        if (reducing) return
        reducing = true
        try {
            while (mailbox.isNotEmpty()) mailbox.removeFirst().apply()
        } finally {
            reducing = false
        }
    }

    override fun close() {
        closed = true
        wake.cancel()
        mailbox.clear()
    }

    private companion object {
        const val DRAIN_THRESHOLD = 64
    }
}
