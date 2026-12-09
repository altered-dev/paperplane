package tv.airplay.airplay.session

internal class SeekBurst<Key, Result>(
    private val reschedule: (Runnable) -> Unit,
    private val commit: (Key, Int, (Result?) -> Unit) -> Unit,
) {
    private class Pending<Key, Result>(val key: Key) {
        var steps = 0
        var reply: ((Result?) -> Unit)? = null
    }

    private var pending: Pending<Key, Result>? = null
    private val dispatch = Runnable {
        val batch = pending ?: return@Runnable
        pending = null
        val reply: (Result?) -> Unit = batch.reply ?: {}
        if (batch.steps != 0) commit(batch.key, batch.steps, reply) else reply(null)
    }

    fun add(key: Key, forward: Boolean, reply: ((Result?) -> Unit)?) {
        val batch = pending?.takeIf { it.key == key } ?: Pending<Key, Result>(key).also {
            pending?.reply?.invoke(null)
            pending = it
        }
        batch.steps += if (forward) 1 else -1
        if (reply != null) batch.reply = reply
        reschedule(dispatch)
    }
}
