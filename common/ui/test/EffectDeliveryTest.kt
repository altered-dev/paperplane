package tv.airplay.presentation

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EffectDeliveryTest {
    private enum class Destination { OVERLAY, NETWORK }

    @Test
    fun navigationSurvivesPausedAndInterruptedCollectors() = runTest {
        val delivery = PendingDestinations<Destination>()
        repeat(100) { delivery.offer(Destination.OVERLAY) }
        delivery.offer(Destination.NETWORK)

        val interrupted = backgroundScope.launch { delivery.effects.collect { awaitCancellation() } }
        runCurrent()
        interrupted.cancelAndJoin()

        val handled = mutableListOf<Destination>()
        val resumed = backgroundScope.launch { delivery.effects.collect { handled.add(it) } }
        runCurrent()
        assertEquals(listOf(Destination.OVERLAY, Destination.NETWORK), handled)
        resumed.cancelAndJoin()

        delivery.offer(Destination.NETWORK)
        backgroundScope.launch { delivery.effects.collect { handled.add(it) } }
        runCurrent()
        assertEquals(listOf(Destination.OVERLAY, Destination.NETWORK, Destination.NETWORK), handled)
    }

    @Test
    fun feedbackDropsOldPulsesAndDoesNotReplayOnResume() = runTest {
        val delivery = TransientFeedback<Int>()
        delivery.offer(-1)
        val handled = mutableListOf<Int>()
        backgroundScope.launch { delivery.effects.collect { handled.add(it) } }
        runCurrent()
        repeat(100, delivery::offer)
        runCurrent()
        assertEquals((68..99).toList(), handled)
    }
}
