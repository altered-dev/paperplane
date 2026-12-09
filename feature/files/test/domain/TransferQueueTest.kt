package tv.airplay.transfer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TransferQueueTest {
    private var clock=1L
    private val q=TransferQueue {clock}
    private val room=1024L*1024*1024
    private fun offer(owner:String, size:Long=7, key:String="key") =
        q.offer(owner,owner,key,listOf(SourceFile("one","один.txt",size,"text/plain")))

    @Test fun consentIsBoundToOwnerAndMetadata() {
        val a=offer("a")
        assertEquals(a.id,offer("a").id)
        assertEquals(QueueFailure.CONFLICTING_REQUEST, assertFailsWith<QueueRejected> { offer("a", 8) }.reason)
        val file=a.files.single()
        assertEquals(QueueFailure.FILE_NOT_FOUND, assertFailsWith<QueueRejected> { q.file("b", file.id) }.reason)
        assertEquals(QueueFailure.NOT_READY, assertFailsWith<QueueRejected> { q.begin(file, 0) }.reason)
        q.decide(a.id,true,room)
        assertEquals(FileState.READY, file.state)
        q.begin(file,file.attempt)
        q.written(file,file.attempt,3)
        assertEquals(4,q.reserve)
        assertEquals(QueueFailure.INVALID_LENGTH, assertFailsWith<QueueRejected> { q.commit(file, file.attempt) }.reason)
    }
    @Test fun cancelAndCommitHaveOneWinner() {
        val a=offer("a")
        val b=offer("b",0)
        q.decide(a.id,true,room);q.decide(b.id,true,room)
        val first=a.files.single(); val second=b.files.single()
        q.begin(first,first.attempt);q.begin(second,second.attempt)
        q.commit(second,second.attempt); q.cancelOffer(b)
        assertEquals(FileState.COMMITTING, second.state)
        q.saved(second,"empty")
        q.cancel(first)
        assertEquals(QueueFailure.CANCELLED, assertFailsWith<QueueRejected> { q.written(first, first.attempt, 1) }.reason)
        assertEquals(0L,q.reserve)
        q.dismiss("b",q.revision)
        assertTrue(second.clientHidden)
        assertEquals(1, q.visibleFiles().size)
        q.dismiss(null,q.revision)
        assertTrue(q.visibleFiles().isEmpty())
    }
    @Test fun failedAttemptCannotMutateNewWriter() {
        val o=offer("a");q.decide(o.id,true,room)
        val f=o.files.single();val old=f.attempt
        q.begin(f, old); q.written(f, old, 2); q.fail(f, old, UploadFailure.INTERRUPTED)
        q.retry(f,"retry",room);q.retry(f,"retry",room);q.begin(f,f.attempt)
        assertEquals(old+1,f.attempt)
        q.fail(f, old, UploadFailure.INTERRUPTED); assertEquals(FileState.WRITING, f.state)
        assertFailsWith<QueueRejected> { q.written(f, old, 4) }
        q.written(f,f.attempt,7);q.commit(f,f.attempt);q.saved(f,"один.txt")
        assertEquals(OfferState.FINISHED, o.state)
    }
    @Test fun offersExpireAndReservationIncludesOtherClients() {
        val a=offer("a",1000);val b=offer("b",1000);val c=offer("c",1000)
        q.decide(a.id,true,room)
        assertEquals(QueueFailure.NO_SPACE, assertFailsWith<QueueRejected> { q.decide(b.id, true, DISK_MARGIN + 1500) }.reason)
        clock+=120001;q.tick()
        assertEquals(OfferState.EXPIRED, c.state)
        assertEquals(0L,q.reserve)
    }
    @Test fun unclaimedSlotRotatesBetweenClients() {
        val group=listOf(offer("a"),offer("b"),offer("c"))
        group.forEach {q.decide(it.id,true,room)}
        assertEquals(listOf(FileState.READY, FileState.READY, FileState.QUEUED), group.map { it.files.single().state })
        clock+=15001;q.tick()
        assertEquals(FileState.READY, group.last().files.single().state)
    }

    @Test fun thumbnailFollowsConsentAndReceiptWithoutChangingTransferProgress() {
        val offer = offer("sender")
        val file = offer.files.single()
        val image = byteArrayOf(1, 2, 3)
        assertEquals(QueueFailure.FILE_NOT_FOUND, assertFailsWith<QueueRejected> { q.thumbnailTarget("other", file.id) }.reason)
        assertEquals(QueueFailure.NOT_READY, assertFailsWith<QueueRejected> { q.thumbnailTarget("sender", file.id) }.reason)
        q.decide(offer.id, true, room)
        q.attachThumbnail("sender", file.id, image)
        q.attachThumbnail("sender", file.id, byteArrayOf(4))
        assertTrue(file.thumbnail === image)
        assertEquals(0L, file.written)
        q.begin(file, file.attempt)
        q.written(file, file.attempt, file.source.size)
        q.commit(file, file.attempt)
        q.saved(file, file.source.name)
        q.dismiss("sender", q.revision)
        assertTrue(q.visibleFiles().single().thumbnail === image)
        q.dismiss(null, q.revision)
        assertEquals(null, file.thumbnail)
        assertEquals(QueueFailure.CLOSED, assertFailsWith<QueueRejected> { q.attachThumbnail("sender", file.id, image) }.reason)
    }

    @Test fun cancellingFileDiscardsThumbnailAndRejectsAnInFlightPreview() {
        val offer = offer("sender")
        val file = offer.files.single()
        q.decide(offer.id, true, room)
        q.attachThumbnail("sender", file.id, byteArrayOf(1))
        q.cancel(file)
        assertEquals(null, file.thumbnail)
        assertEquals(QueueFailure.CLOSED, assertFailsWith<QueueRejected> {
            q.attachThumbnail("sender", file.id, byteArrayOf(2))
        }.reason)
    }

    @Test fun byteProgressCrossesTwoGiBWithoutOverflow() {
        val size = Int.MAX_VALUE.toLong() + 9
        val batch = offer("desktop", size)
        q.decide(batch.id, true, size + room)
        val file = batch.files.single()
        q.begin(file, file.attempt)
        q.written(file, file.attempt, size - 1)
        assertEquals(1L, q.reserve)
        assertEquals(size - 1, q.visibleFiles().single().written)
        q.written(file, file.attempt, size)
        q.commit(file, file.attempt)
        q.saved(file, "large.bin")
        assertEquals(0L, q.reserve)
        assertEquals(size, q.visibleFiles().single().written)
    }
}
