package tv.airplay.presentation

import tv.airplay.player.PlayerState
import tv.airplay.player.PlayerCommand
import tv.airplay.player.PlayerFeedback
import tv.airplay.player.SEEK_STEP_MS


sealed interface TransportEffect {
    val item: Long
    data class Transport(override val item: Long, val feedback: PlayerFeedback) : TransportEffect
    data class SeekPreview(override val item: Long, val id: Long, val deltaMs: Int, val step: Boolean) : TransportEffect
    data class SeekResult(override val item: Long, val id: Long, val feedback: PlayerFeedback?) : TransportEffect
}

/** Correlates immediate seek previews with asynchronously acknowledged transport commands. */
class TransportFeedback(
    private val execute: (item: Long, command: PlayerCommand, completed: (PlayerFeedback?) -> Unit) -> Unit,
    private val previewSeek: Boolean,
) {
    constructor(execute: (Long, PlayerCommand, (PlayerFeedback?) -> Unit) -> Unit) : this(execute, true)

    private var sequence = 0L

    fun submit(
        state: PlayerState, event: PlayerCommand, showControls: () -> Unit,
        preview: (TransportEffect) -> Unit, completed: (TransportEffect) -> Unit,
    ) {
        if (!state.supports(event)) return
        val delta = when (event) {
            is PlayerCommand.Step -> if (event.forward) SEEK_STEP_MS else -SEEK_STEP_MS
            is PlayerCommand.Seek -> state.timeline.positionMs?.let { event.positionMs - it }?.takeIf { it != 0 }
            else -> null
        }
        val previewId = delta?.takeIf { previewSeek }?.let {
            val id = ++sequence
            showControls()
            preview(TransportEffect.SeekPreview(state.item, id, it, event is PlayerCommand.Step))
            id
        }
        execute(state.item, event) { feedback ->
            if (previewId != null) completed(TransportEffect.SeekResult(state.item, previewId, feedback))
            else if (feedback != null && (!previewSeek || event !is PlayerCommand.Step && event !is PlayerCommand.Seek)) {
                completed(TransportEffect.Transport(state.item, feedback))
            }
        }
    }
}

