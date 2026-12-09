package tv.airplay.video.data.output

import io.github.jqssun.airplay.renderer.MirrorFrameClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class MirrorStartupTest {
    private val epoch = 1_795_000_000_000_000L
    private fun packet(type: Byte) = MirrorPacket(byteArrayOf(0, 0, 0, 1, type), 0, false)

    @Test fun zeroBeforeSyncAndFirstValidEpochBothDisplayImmediately() {
        val clock = MirrorFrameClock()
        assertEquals(7_000L, clock.releaseAt(0, 7_000))
        assertEquals(11_000L, clock.releaseAt(epoch, 11_000))
        assertEquals(33_011_000L, clock.releaseAt(epoch + 33_000, 30_011_000))
        assertEquals(40_000_000L, clock.releaseAt(0, 40_000_000))
        assertEquals(41_000_000L, clock.releaseAt(epoch + 33_001, 41_000_000))
    }

    @Test fun backwardOrUnrealisticForwardNtpJumpReanchorsWithoutOverflow() {
        val clock = MirrorFrameClock()
        clock.releaseAt(epoch, 5_000)
        assertEquals(10_000L, clock.releaseAt(epoch - 100, 10_000))
        assertEquals(20_000L, clock.releaseAt(Long.MAX_VALUE - 1_000, 20_000))
        assertEquals(420_000L, clock.releaseAt(Long.MAX_VALUE - 600, 400_000))
    }

    @Test fun normalProgressSurvivesARealPauseAndFrozenSenderTimeResumesImmediately() {
        val clock = MirrorFrameClock()
        clock.releaseAt(epoch, 1_000)
        assertEquals(5_000_001_000L, clock.releaseAt(epoch + 5_000_000L, 4_999_001_000))
        assertEquals(9_000_001_000L, clock.releaseAt(epoch + 5_033_000L, 9_000_001_000))
    }

    @Test fun oneStaticKeyframeWaitsForDimensionsWithoutASecondPacket() {
        val pending = MirrorPackets(2, 10)
        val static = packet(5)
        pending.offer(static)
        assertNull(pending.next())
        pending.sizeAnnounced()
        assertSame(static, pending.next())
        assertNull(pending.next())
        pending.clear(endSession = true)
        pending.offer(packet(5))
        assertNull(pending.next())
    }

    @Test fun unsizedOverflowRetainsContinuousPrefixUntilAnotherRandomAccessPicture() {
        val pending = MirrorPackets(2, 10)
        val key = packet(5)
        val predicted = packet(1)
        pending.offer(key)
        pending.offer(predicted)
        assertEquals(MirrorPackets.Offer.GAP, pending.offer(packet(1)))
        pending.sizeAnnounced()
        assertSame(key, pending.next())
        assertSame(predicted, pending.next())
        assertEquals(MirrorPackets.Offer.WAITING, pending.offer(packet(1)))
        val replacement = packet(5)
        assertEquals(MirrorPackets.Offer.RESYNC, pending.offer(replacement))
        assertSame(replacement, pending.next())
    }

    @Test fun oneKeyAndNinetyDependentPicturesSurviveAStalledAndRunningDecoder() {
        for (steady in listOf(false, true)) {
            val queue = MirrorPackets(8, 1024, 60)
            queue.sizeAnnounced()
            if (steady) queue.inputAccepted()
            val capacity = if (steady) 8 else 60
            val frames = List(91) { packet(if (it == 0) 5 else 1) }
            val accepted = Array(frames.size) { CountDownLatch(1) }
            val full = CountDownLatch(1)
            val producer = Executors.newSingleThreadExecutor()
            try {
                val finished = producer.submit {
                    frames.forEachIndexed { index, frame ->
                        assertEquals(MirrorPackets.Offer.QUEUED, queue.offerWhenReady(frame) {
                            if (index == capacity) full.countDown()
                            true
                        })
                        accepted[index].countDown()
                    }
                }
                assertTrue(full.await(2, TimeUnit.SECONDS))
                assertFalse(finished.isDone)
                frames.forEachIndexed { index, expected ->
                    assertTrue(accepted[index].await(2, TimeUnit.SECONDS))
                    assertSame(expected, queue.next())
                    synchronized(queue.lock) { queue.inputAccepted() }
                }
                finished.get(2, TimeUnit.SECONDS)
            } finally {
                producer.shutdownNow()
            }
        }
    }

    @Test fun closingGenerationWhileWaitingForByteCapacityCannotEnqueueIntoNextStream() {
        val queue = MirrorPackets(8, 5, 60)
        queue.sizeAnnounced()
        val open = AtomicBoolean(true)
        val full = CountDownLatch(1)
        val producer = Executors.newSingleThreadExecutor()
        try {
            queue.offer(packet(5))
            val blocked = producer.submit<MirrorPackets.Offer> {
                queue.offerWhenReady(packet(1)) { full.countDown(); open.get() }
            }
            assertTrue(full.await(2, TimeUnit.SECONDS))
            synchronized(queue.lock) {
                open.set(false)
                queue.clear(endSession = true)
                queue.sizeAnnounced()
            }
            assertEquals(MirrorPackets.Offer.CLOSED, blocked.get(2, TimeUnit.SECONDS))
            assertNull(queue.next())
        } finally {
            producer.shutdownNow()
        }
    }
}
