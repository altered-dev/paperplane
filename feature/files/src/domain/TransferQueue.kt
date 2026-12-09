package tv.airplay.transfer

import java.util.UUID
import tv.airplay.transfer.FileState.*

data class SourceFile(val clientFileId: String, val name: String, val size: Long, val mime: String)

enum class FileState(val live: Boolean = false) {
    OFFERED, QUEUED(true), READY(true), WRITING(true), COMMITTING(true), SAVED, FAILED, CANCELLED, DENIED, EXPIRED;

    val visible get() = live || this == SAVED || this == FAILED
    internal val closed get() = this == CANCELLED || this == DENIED || this == EXPIRED
}

internal enum class OfferState { PENDING, ACCEPTED, DENIED, CANCELLED, EXPIRED, FINISHED }

internal enum class QueueFailure {
    CONFLICTING_REQUEST, INVALID_MANIFEST, FULL, NO_SPACE, FILE_NOT_FOUND, CLOSED,
    NOT_READY, CANCELLED, INVALID_LENGTH, INVALID_REQUEST, NOT_FAILED, OFFER_NOT_FOUND,
}

internal class QueueRejected(val reason: QueueFailure) : RuntimeException(reason.name)

internal fun requireQueue(condition: Boolean, reason: QueueFailure) {
    if (!condition) throw QueueRejected(reason)
}

internal enum class UploadFailure { NO_SPACE, TIMEOUT, INTERRUPTED, INVALID_LENGTH, UNAUTHORIZED, CANCELLED }

internal class TransferFile(val source: SourceFile, val offerId: String, val owner: String) {
    val id = UUID.randomUUID().toString()
    var state = OFFERED
    var attempt = 0
    var written = 0L
    var updated = 0L
    var firstReadyAt: Long? = null
    var failure: UploadFailure? = null
    var storedName: String? = null
    var uri: String? = null
    var clientHidden = false
    var tvHidden = false
    var finishedRevision = 0L
    var thumbnail: ByteArray? = null
        internal set
    val live get() = state.live
    val visible get() = state.visible
}
internal class Offer(val owner: String, val label: String, val requestId: String, val created: Long, val manifest: List<SourceFile>) {
    val id = UUID.randomUUID().toString()
    var state = OfferState.PENDING
    var failure: QueueFailure? = null
    val files = manifest.map { TransferFile(it, id, owner) }
}

/** Access under the runtime lock. No storage or socket operations belong inside the queue. */
internal class TransferQueue(private val now: () -> Long) {
    val offers = linkedMapOf<String, Offer>()
    private val retries = mutableMapOf<Pair<String,String>,Int>()
    var revision = 0L
        private set
    private var lastClient = ""
    private val files get() = offers.values.flatMap { it.files }
    val active get() = offers.values.any { offer -> offer.files.any { it.live } }
    val reserve get() = files.filter { it.live }.sumOf { it.source.size - it.written }
    fun changed() { revision++ }
    fun offer(owner: String, label: String, request: String, input: List<SourceFile>): Offer {
        offers.values.find { it.owner == owner && it.requestId == request }?.let {
            requireQueue(it.manifest == input, QueueFailure.CONFLICTING_REQUEST)
            return it
        }
        requireQueue(request.length in 1..128 && input.size in 1..100, QueueFailure.INVALID_MANIFEST)
        requireQueue(input.all { it.size in 0..9007199254740991L && it.name.length in 1..1024 &&
            it.clientFileId.length in 1..128 } && input.distinctBy { it.clientFileId }.size == input.size, QueueFailure.INVALID_MANIFEST)
        requireQueue(offers.values.count { it.state == OfferState.PENDING } < 8 &&
            files.count { !it.tvHidden && (it.visible || it.state == OFFERED) } + input.size <= 200 &&
            files.size + input.size <= 2000, QueueFailure.FULL)
        return Offer(owner, label, request, now(), input).also { offers[it.id] = it; changed() }
    }
    fun decide(id: String, yes: Boolean, free: Long) {
        val offer = offers[id] ?: return
        if (offer.state != OfferState.PENDING) return
        if (yes && offer.files.sumOf { it.source.size } > free - reserve - DISK_MARGIN) {
            offer.failure = QueueFailure.NO_SPACE
            offer.state = OfferState.DENIED
            offer.files.forEach { terminal(it, DENIED) }
            throw QueueRejected(QueueFailure.NO_SPACE)
        }
        offer.state = if (yes) OfferState.ACCEPTED else OfferState.DENIED
        offer.files.forEach {
            it.updated = now()
            if (yes) it.state = QUEUED else terminal(it, DENIED)
        }
        changed(); schedule()
    }
    fun schedule() {
        val occupied = files.filter { it.live && it.state != QUEUED }.map { it.owner }.toMutableSet()
        while (occupied.size < 2) {
            val candidates = files.filter { it.state == QUEUED && it.owner !in occupied }
            val owners = offers.values.map { it.owner }.distinct()
            val pivot = owners.indexOf(lastClient) + 1
            val next = (owners.drop(pivot)+owners.take(pivot)).firstNotNullOfOrNull { owner ->
                candidates.firstOrNull { it.owner == owner }
            } ?: break
            next.state = READY
            next.attempt++
            next.updated = now()
            if(next.firstReadyAt==null) next.firstReadyAt=next.updated
            occupied.add(next.owner); lastClient=next.owner; changed()
        }
    }
    fun file(owner: String?, id: String) = files.find { it.id == id && (owner == null || it.owner == owner) }
        ?: throw QueueRejected(QueueFailure.FILE_NOT_FOUND)
    fun thumbnailTarget(owner: String, id: String): TransferFile {
        val file = file(owner, id)
        requireQueue(!file.tvHidden && !file.state.closed, QueueFailure.CLOSED)
        requireQueue(file.live || file.state == SAVED, QueueFailure.NOT_READY)
        return file
    }
    fun attachThumbnail(owner: String, id: String, jpeg: ByteArray) {
        val file = thumbnailTarget(owner, id)
        if (file.thumbnail == null) {
            file.thumbnail = jpeg
            changed()
        }
    }
    fun begin(f: TransferFile, attempt: Int) {
        requireQueue(!f.state.closed, QueueFailure.CLOSED)
        requireQueue(f.state == READY && f.attempt == attempt, QueueFailure.NOT_READY)
        f.state = WRITING
        f.updated = now()
        changed()
    }
    fun written(f: TransferFile, attempt: Int, bytes: Long) {
        requireQueue(f.state == WRITING && attempt == f.attempt, QueueFailure.CANCELLED)
        requireQueue(bytes in f.written..f.source.size, QueueFailure.INVALID_LENGTH)
        f.written=bytes; f.updated=now(); changed()
    }
    fun commit(f: TransferFile, attempt: Int) {
        written(f,attempt,f.written)
        requireQueue(f.written == f.source.size, QueueFailure.INVALID_LENGTH)
        f.state = COMMITTING
        changed()
    }
    fun saved(f: TransferFile, name: String) { f.storedName = name; terminal(f, SAVED); schedule() }
    fun fail(f: TransferFile, attempt: Int, failure: UploadFailure) {
        if (f.attempt == attempt && f.live && f.state != QUEUED) {
            f.failure = failure
            terminal(f, FAILED)
            schedule()
        }
    }
    fun retry(f: TransferFile, key: String, free: Long) {
        requireQueue(key.length in 1..128, QueueFailure.INVALID_REQUEST)
        if (retries.contains(f.id to key)) return
        requireQueue(f.state == FAILED, QueueFailure.NOT_FAILED)
        requireQueue(f.source.size <= free - reserve - DISK_MARGIN, QueueFailure.NO_SPACE)
        requireQueue(retries.size < 5000, QueueFailure.FULL)
        retries[f.id to key]=f.attempt
        f.failure = null
        f.state = QUEUED
        f.firstReadyAt = null
        f.updated = now()
        offers[f.offerId]?.state = OfferState.ACCEPTED
        changed()
        schedule()
    }
    fun cancel(f: TransferFile) {
        if (f.state == SAVED || f.state == COMMITTING || f.state.closed) return
        terminal(f, CANCELLED)
        schedule()
    }
    fun cancelOffer(o: Offer) {
        if (o.state == OfferState.PENDING) o.state = OfferState.CANCELLED
        o.files.forEach(::cancel)
    }
    fun dismiss(owner: String?, through: Long) {
        files.filter { (owner==null || owner==it.owner) && !it.live && it.finishedRevision in 1..through }
            .forEach {
                if (owner == null) {
                    it.tvHidden = true
                    it.thumbnail = null
                } else it.clientHidden = true
            }; changed()
    }
    fun tick() {
        val t=now()
        offers.values.filter { it.state == OfferState.PENDING && t - it.created >= 120_000 }.forEach { o ->
            o.state = OfferState.EXPIRED
            o.files.forEach { terminal(it, EXPIRED) }
        }
        files.filter { it.state == READY && t - it.updated >= 15_000 }.forEach {
            if (t - (it.firstReadyAt ?: t) >= 120_000) terminal(it, EXPIRED)
            else { it.state = QUEUED; changed() }
        }
        schedule()
    }
    fun forget(owner: String) {
        val ids=files.filter { it.owner==owner }.map { it.id }.toSet()
        retries.keys.removeAll { it.first in ids }; offers.values.removeAll { it.owner==owner }; changed()
    }
    fun visibleFiles(): List<TransferFile> = files.filter { it.visible && !it.tvHidden }

    private fun terminal(f: TransferFile, state: FileState) {
        f.state = state
        if (state != SAVED) f.written = 0
        if (state != SAVED && state != FAILED) f.thumbnail = null
        changed(); f.finishedRevision=revision
        offers[f.offerId]?.let { o ->
            if (o.state == OfferState.ACCEPTED && o.files.none { it.live || it.state == OFFERED }) o.state = OfferState.FINISHED
        }
    }
}

internal const val DISK_MARGIN = 128L * 1024 * 1024
