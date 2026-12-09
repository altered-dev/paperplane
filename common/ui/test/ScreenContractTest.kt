package tv.airplay.presentation

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import tv.airplay.player.PlayerButtons
import tv.airplay.player.PlayerCommand
import tv.airplay.player.PlayerFeedback
import tv.airplay.player.PlayerState
import tv.airplay.player.PlayerTimeline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScreenContractTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun actorKeepsPublicStateStableAndReducesInOrder() = runTest {
        ScreenEvents(backgroundScope).use { events ->
            val state = mutableStateOf(emptyList<Int>())
            val burst = (1..257).toList()
            burst.forEach { event -> events.post { state.value += event } }
            runCurrent()
            assertEquals(burst, state.value)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aSynchronousReplyWaitsItsTurnAndCommandsSeparateSnapshotBursts() = runTest {
        ScreenEvents(backgroundScope).use { events ->
            val trace = mutableListOf<String>()
            fun snapshot(value: Int) = events.latest { trace.add("snapshot $value") }
            fun command(event: String) = events.post {
                trace.add("start $event")
                events.post { trace.add("reply $event") }
                trace.add("end $event")
            }
            repeat(200, ::snapshot)
            command("first")
            snapshot(200)
            command("second")
            repeat(201, ::snapshot)
            runCurrent()
            assertEquals(
                listOf("snapshot 199", "start first", "end first", "snapshot 200",
                    "start second", "end second", "snapshot 200", "reply first", "reply second"),
                trace,
            )
        }
    }

    @Test
    fun seekPreviewsBeforeRepositoryResponseAndCancelsOnFailure() {
        var complete: ((PlayerFeedback?) -> Unit)? = null
        val feedback = TransportFeedback { item, event, callback ->
            assertEquals(3L, item)
            assertEquals(PlayerCommand.Step(true), event)
            complete = callback
        }
        val effects = mutableListOf<TransportEffect>()
        val state = PlayerState(3, true, PlayerTimeline(null, null, false), PlayerButtons(forward = true))
        feedback.submit(state, PlayerCommand.Step(true), {}, effects::add, effects::add)
        val preview = effects.single() as TransportEffect.SeekPreview
        assertEquals(10_000, preview.deltaMs)
        assertTrue(preview.step)
        checkNotNull(complete)(null)
        assertEquals(listOf(preview, TransportEffect.SeekResult(3, preview.id, null)), effects)
    }

}
